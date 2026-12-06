package com.streamvault.feature.provider.panel

import android.content.Context
import android.os.Build
import android.provider.Settings
import java.net.URI
import java.net.URLDecoder
import com.streamvault.domain.model.LegacyProvider
import com.streamvault.domain.model.ProviderType
import com.streamvault.domain.util.ProviderInputSanitizer
import com.streamvault.domain.model.Result
import com.streamvault.domain.repository.ProviderRepository
import com.streamvault.domain.usecase.M3uProviderSetupCommand
import com.streamvault.domain.usecase.ValidateAndAddProvider
import com.streamvault.domain.usecase.ValidateAndAddProviderResult
import com.streamvault.domain.usecase.XtreamProviderSetupCommand
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object PanelDefaults {
    const val BASE_URL = "https://jytjcdlmygwqizgydeyp.supabase.co"

    // Public anon key (row level security protects data). Never put a service key here.
    const val ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9." +
        "eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Imp5dGpjZGxteWd3cWl6Z3lkZXlwIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTEwMzQzODUsImV4cCI6MjEwNjYxMDM4NX0." +
        "zcr_TaxhweaScYeHxuSNzwBtHj0cgkp9JSfbsmkIr4Y"
}

enum class PanelUiStatus { STARTING, WAITING, ACTIVE, STOPPED, OFFLINE, ERROR }

data class PanelUiState(
    val status: PanelUiStatus = PanelUiStatus.STARTING,
    val displayCode: String = "",
    val providerCount: Int = 0
)

/**
 * Keeps this device paired with the Alaa panel and mirrors the playlists the admin assigned
 * into normal providers. Panel-managed providers are tracked by mapping; nothing else is touched.
 */
@Singleton
class PanelSyncManager internal constructor(
    private val store: PanelStore,
    private val client: PanelClient,
    private val androidId: () -> String?,
    private val providers: PanelProviderGateway,
    private val dispatcherDelay: suspend (Long) -> Unit = { delay(it) },
    private val clock: () -> Long = System::currentTimeMillis,
    private val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        providerRepository: ProviderRepository,
        validateAndAddProvider: ValidateAndAddProvider,
        preferences: com.streamvault.domain.settings.SettingsPreferences
    ) : this(
        KeystorePanelStore(context),
        PanelClient(HttpsPanelTransport(PanelDefaults.BASE_URL, PanelDefaults.ANON_KEY), "Alaa Player 3 / " + Build.MODEL.orEmpty()),
        { Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) },
        RepositoryPanelProviderGateway(providerRepository, validateAndAddProvider, preferences)
    )

    private val _state = MutableStateFlow(PanelUiState())
    val state: StateFlow<PanelUiState> = _state.asStateFlow()
    private val lock = Mutex()
    private var job: Job? = null

    /** True once the user opened the panel tile on this install. */
    fun isEnrolled(): Boolean = runCatching { store.read().code != null }.getOrDefault(false)

    /** Opening a screen enrolls the device, but closing it must not stop admin refresh. */
    @Suppress("UNUSED_PARAMETER")
    fun start(scope: CoroutineScope) = enroll()

    /** Nonblocking explicit tile enrollment. Identity is durably saved before the first RPC. */
    fun enroll() = start()

    /** Process startup may resume existing enrollment, never creates a new one. */
    fun startIfEnrolled() {
        applicationScope.launch {
            try {
                if (store.read().code != null) start()
            } catch (e: CancellationException) { throw e
            } catch (_: Exception) {
                _state.value = _state.value.copy(status = PanelUiStatus.ERROR)
            }
        }
    }

    @Synchronized
    fun start() {
        if (job?.isActive == true) return
        job = applicationScope.launch { runLoop() }
    }

    internal suspend fun runLoop() {
        var backoff = 10L
        var registered = false
        while (currentCoroutineContextActive()) {
            var waitSeconds = backoff
            try {
                val current = loadOrCreateIdentity()
                _state.value = _state.value.copy(displayCode = current.displayCode())
                val storedExpiry = store.read().activeExpiresAt
                if (storedExpiry != null && PanelConfig(PanelStatus.ACTIVE, current.code,
                        storedExpiry, null, emptyList(), PanelClient.APP_TYPE).expired(clock())) {
                    revoke()
                }
                if (!registered) {
                    when (val r = client.register(current)) {
                        is PanelResult.Unavailable -> {
                            _state.value = _state.value.copy(status = PanelUiStatus.OFFLINE)
                            waitSeconds = r.retryAfterSeconds ?: backoff
                        }
                        is PanelResult.Config -> {
                            registered = r.config.status == PanelStatus.REGISTERED && r.config.matches(current)
                            if (!registered) {
                                if (r.config.status in setOf(PanelStatus.UNAUTHORIZED,
                                        PanelStatus.REGISTRATION_EXPIRED, PanelStatus.INACTIVE, PanelStatus.EXPIRED)) {
                                    handle(current, r.config)
                                }
                                waitSeconds = backoff
                            }
                        }
                    }
                }
                if (registered) {
                    when (val r = client.fetchConfig(current)) {
                        is PanelResult.Unavailable -> {
                            _state.value = _state.value.copy(status = PanelUiStatus.OFFLINE)
                            waitSeconds = r.retryAfterSeconds ?: backoff
                        }
                        is PanelResult.Config -> {
                            val next = handle(current, r.config)
                            if (next.reRegister) registered = false
                            waitSeconds = if (next.reRegister) backoff else next.delaySeconds
                            if (!next.reRegister) backoff = 5L
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Store/import failures are visible and retried, not a dead background job.
                _state.value = _state.value.copy(status = PanelUiStatus.ERROR)
            }
            // An offline/rate-limited retry must never sleep beyond the last known expiry.
            val leaseWait = try {
                val expiry = store.read().activeExpiresAt
                if (expiry == null) Long.MAX_VALUE else {
                    val end = PanelConfig(PanelStatus.ACTIVE, null, expiry, null, emptyList()).expiresAtMillis()
                    if (end == null || end <= clock()) 1L else end - clock()
                }
            } catch (e: CancellationException) { throw e
            } catch (_: Exception) { Long.MAX_VALUE }
            dispatcherDelay(minOf(jitter(waitSeconds), leaseWait))
            backoff = (backoff * 2).coerceAtMost(300)
        }
    }

    private suspend fun currentCoroutineContextActive() = currentCoroutineContext().isActive

    internal data class Step(val identity: PanelIdentity, val delaySeconds: Long, val reRegister: Boolean = false)

    internal suspend fun handle(identity: PanelIdentity, config: PanelConfig): Step {
        // Denial responses can omit identity; a supplied mismatch is never authoritative.
        if ((config.deviceCode != null && config.deviceCode != identity.code) ||
            (config.appType != null && config.appType != PanelClient.APP_TYPE)) return Step(identity, 60)
        return when (config.status) {
            PanelStatus.ACTIVE -> {
                if (!config.matches(identity)) {
                    _state.value = _state.value.copy(status = PanelUiStatus.ERROR)
                    Step(identity, 60)
                } else if (config.expired(clock())) {
                    revoke()
                    Step(identity, 300)
                } else {
                    // Save lease before importing. Restart/offline cannot extend the expiry.
                    val s = store.read()
                    store.write(s.copy(everActive = true, activeExpiresAt = config.expiresAt))
                    val protectedIds = if (config.authoritativePlaylistSet) config.assignedPlaylistIds
                        else config.assignedPlaylistIds + providers.ownedProviders(identity.code).keys
                    val count = apply(config.playlists, protectedIds)
                    _state.value = _state.value.copy(status = PanelUiStatus.ACTIVE, providerCount = count)
                    val expiryDelay = config.expiresAt?.let {
                        runCatching { java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli() }
                            .getOrNull()?.let { end -> ((end - clock()) / 1000).coerceAtLeast(1) }
                    } ?: 120L
                    Step(identity, minOf(120, expiryDelay))
                }
            }
            PanelStatus.PENDING -> {
                // A previously active assignment must not remain usable after it becomes pending.
                revoke()
                _state.value = _state.value.copy(status = PanelUiStatus.WAITING)
                Step(identity, 5)
            }
            PanelStatus.INACTIVE, PanelStatus.EXPIRED -> {
                revoke()
                Step(identity, 300)
            }
            PanelStatus.UNAUTHORIZED, PanelStatus.REGISTRATION_EXPIRED -> {
                revoke()
                Step(identity, 30, reRegister = true) // SAME stable code/token, never rotate.
            }
            else -> Step(identity, config.retryAfterSeconds?.coerceIn(5, 86400) ?: 60)
        }
    }

    private suspend fun revoke() {
        if (apply(emptyList()) != 0) throw IllegalStateException("Panel revocation needs retry")
        val s = store.read()
        if (s.activeExpiresAt != null) store.write(s.copy(activeExpiresAt = null))
        _state.value = _state.value.copy(status = PanelUiStatus.STOPPED, providerCount = 0)
    }

    private fun loadOrCreateIdentity(): PanelIdentity {
        val s = store.read()
        if (s.code != null && s.token != null && PanelIdentity.isValid(s.code, s.token)) return PanelIdentity(s.code, s.token)
        if (s.code != null || s.token != null) throw IllegalStateException("Invalid saved panel identity")
        val stable = PanelIdentity.fromAndroidId(androidId())
        val id = stable ?: PanelIdentity.random()
        // Fallback is installation-local, not a reinstall-persistence guarantee.
        store.write(s.copy(code = id.code, token = id.token, stableIdentity = stable != null))
        return id
    }

    /** Reconcile local providers with the panel list. Returns the number of live panel providers. */
    internal suspend fun apply(
        playlists: List<PanelPlaylist>,
        assignedPlaylistIds: Set<String> = playlists.map { it.id }.toSet()
    ): Int = lock.withLock {
        val code = loadOrCreateIdentity().code
        var saved = store.read()
        val existing = providers.existingIds()
        // The database marker is authoritative. The encrypted store is only a fingerprint cache.
        // A killed importer can leave no cache entry at all; it can never lose DB ownership.
        val cached = saved.mappings.associateBy { it.panelId }
        val mappings = providers.ownedProviders(code).map { (panelId, localId) ->
            val fingerprint = cached[panelId]?.takeIf { it.localProviderId == localId }?.fingerprint.orEmpty()
            PanelMapping(panelId, localId, fingerprint)
        }
        val byId = mappings.associateBy { it.panelId }.toMutableMap()
        fun persist() {
            val next = saved.copy(mappings = byId.values.map {
                StoredMapping(it.panelId, it.localProviderId, it.fingerprint)
            })
            store.write(next)
            saved = next
        }
        for (action in planPanelSync(playlists, mappings, existing, assignedPlaylistIds)) {
            // Catch importer failures individually, but a durability failure aborts this batch.
            val changed = try {
                when (action) {
                    is PanelSyncAction.Add -> providers.upsert(code, action.playlist, null)
                    is PanelSyncAction.Update -> providers.upsert(code, action.playlist, action.localProviderId)
                    is PanelSyncAction.Remove -> {
                        if (action.localProviderId !in existing || providers.delete(action.localProviderId)) {
                            action.localProviderId
                        } else null
                    }
                }
            } catch (e: CancellationException) { throw e
            } catch (_: Exception) { null }
            if (changed == null) continue
            if (action is PanelSyncAction.Remove) {
                byId.remove(action.panelId)
                persist()
                continue
            }
            val playlist = when (action) {
                is PanelSyncAction.Add -> action.playlist
                is PanelSyncAction.Update -> action.playlist
                else -> error("Unexpected sync action")
            }
            // The importer may only return the durable owned ID, never a deduplicated manual ID.
            if (providers.ownedProviders(code)[playlist.id] != changed) continue
            // The catalogue has committed to this source. Replace its entire settings
            // generation now, even if the separate EPG update subsequently fails.
            providers.updateCategoryPolicy(changed, playlist.categoryPolicy)
            byId[playlist.id] = PanelMapping(playlist.id, changed, "")
            // A cache write failure does NOT delete the durable provider; restart resumes it.
            persist()
            val epgSaved = try { providers.updateEpg(changed, playlist.epgUrl.orEmpty())
            } catch (e: CancellationException) { throw e
            } catch (_: Exception) { false }
            if (epgSaved) {
                byId[playlist.id] = PanelMapping(playlist.id, changed, playlist.fingerprint())
                persist()
            }
        }
        if (saved.mappings != byId.values.map { StoredMapping(it.panelId, it.localProviderId, it.fingerprint) }) persist()
        // Settings refresh independently of source fingerprints. Never re-import a source just
        // because an admin reorders or hides categories, and never apply a new generation
        // when the corresponding staged provider update did not finish successfully.
        val owned = providers.ownedProviders(code)
        for (playlist in playlists.filter { it.isUsable }) {
            val mapping = byId[playlist.id] ?: continue
            if (owned[playlist.id] == mapping.localProviderId && mapping.fingerprint == playlist.fingerprint()) {
                providers.updateCategoryPolicy(mapping.localProviderId, playlist.categoryPolicy)
            }
        }
        val currentIds = providers.existingIds()
        providers.ownedProviders(code).values.count { it in currentIds }
    }

    internal fun jitter(seconds: Long): Long = seconds.coerceIn(1, 86400) * 1000L + Random.nextLong(0, 1000)

}

/** Seam between reconciliation and the real provider pipeline. */
internal interface PanelProviderGateway {
    suspend fun existingIds(): Set<Long>
    suspend fun ownedProviders(deviceCode: String): Map<String, Long>
    /** Creates the durable owned row before any network onboarding, or resumes it on retry. */
    suspend fun upsert(deviceCode: String, playlist: PanelPlaylist, existingId: Long?): Long?
    suspend fun delete(id: Long): Boolean
    suspend fun updateEpg(id: Long, epgUrl: String): Boolean = true
    suspend fun updateCategoryPolicy(id: Long, policy: com.streamvault.domain.model.PanelCategoryPolicy?) {}
}

internal class RepositoryPanelProviderGateway(
    private val repository: ProviderRepository,
    private val validate: ValidateAndAddProvider,
    private val preferences: com.streamvault.domain.settings.SettingsPreferences? = null
) : PanelProviderGateway {
    override suspend fun existingIds(): Set<Long> = repository.getProviders().first().map { it.id }.toSet()

    override suspend fun ownedProviders(deviceCode: String): Map<String, Long> =
        repository.getPanelOwnedProviders(deviceCode)

    override suspend fun upsert(deviceCode: String, playlist: PanelPlaylist, existingId: Long?): Long? {
        val owned = repository.getPanelOwnedProviders(deviceCode)[playlist.id]
        if (existingId != null && owned != existingId) return null
        // Never let the normal URL/account deduplication path modify a manual provider.
        if (collidesWithExisting(playlist, owned)) return null
        val localId = owned ?: when (val created = repository.ensurePanelOwnedProvider(
            deviceCode, playlist.id,
            LegacyProvider(
                name = playlist.name.ifBlank { "Playlist" },
                type = if (playlist.type == PanelPlaylistType.M3U) ProviderType.M3U else ProviderType.XTREAM_CODES,
                serverUrl = if (playlist.type == PanelPlaylistType.M3U) playlist.url.orEmpty() else playlist.server.orEmpty(),
                m3uUrl = if (playlist.type == PanelPlaylistType.M3U) playlist.url.orEmpty() else "",
                username = playlist.username.orEmpty(), password = playlist.password.orEmpty(),
                epgUrl = playlist.epgUrl.orEmpty(), isActive = false
            )
        )) {
            is Result.Success -> created.data
            else -> return null
        }
        if (localId <= 0) return null
        val result = when (playlist.type) {
            PanelPlaylistType.M3U -> validate.addM3u(
                M3uProviderSetupCommand(url = playlist.url.orEmpty(), name = playlist.name, existingProviderId = localId)
            )
            // Canonical Add provider pipeline. Panel ownership only supplies the stable ID.
            PanelPlaylistType.XTREAM -> validate.loginXtream(
                XtreamProviderSetupCommand(
                    serverUrl = playlist.server.orEmpty(),
                    username = playlist.username.orEmpty(),
                    password = playlist.password.orEmpty(),
                    name = playlist.name,
                    existingProviderId = localId
                )
            )
        }
        return when (result) {
            is ValidateAndAddProviderResult.Success -> result.provider.id.takeIf { it == localId }
            // A warning can describe a rejected, uncommitted staged edit. Retain DB
            // ownership but do not acknowledge/cache the requested configuration.
            is ValidateAndAddProviderResult.SavedWithWarning -> null
            else -> null
        }
    }

    private suspend fun collidesWithExisting(playlist: PanelPlaylist, ownedId: Long?): Boolean {
        val saved = repository.getProviders().first().filter { it.id != ownedId }
        if (playlist.type == PanelPlaylistType.XTREAM) {
            val origin = sourceOrigin(playlist.server.orEmpty())
            val username = ProviderInputSanitizer.normalizeUsername(playlist.username.orEmpty())
            return saved.any { it.type == ProviderType.XTREAM_CODES &&
                sourceOrigin(it.serverUrl) == origin && it.username.trim() == username }
        }
        val url = ProviderInputSanitizer.normalizeUrl(playlist.url.orEmpty())
        if (saved.any { it.type == ProviderType.M3U &&
                url == ProviderInputSanitizer.normalizeUrl(it.m3uUrl.ifBlank { it.serverUrl }) }) return true
        // addM3u can recognize an exported Xtream/Stalker URL and route it to that importer.
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val path = uri.path.orEmpty().lowercase()
        if (!path.endsWith("/get.php") && !path.endsWith("/play/live.php")) return false
        val query = uri.rawQuery.orEmpty().split('&').mapNotNull { part ->
            if ('=' !in part) null else runCatching {
                URLDecoder.decode(part.substringBefore('='), "UTF-8") to
                    URLDecoder.decode(part.substringAfter('='), "UTF-8")
            }.getOrNull()
        }.toMap()
        val root = sourceOrigin(url, rootOnly = true)
        return saved.any {
            sourceOrigin(it.serverUrl, rootOnly = true) == root && when (it.type) {
                ProviderType.XTREAM_CODES -> it.username.trim() == query["username"]
                ProviderType.STALKER_PORTAL -> true // conservative on alternate exported MAC encodings
                else -> false
            }
        }
    }

    private fun sourceOrigin(value: String, rootOnly: Boolean = false): String = runCatching {
        val uri = URI(ProviderInputSanitizer.normalizeUrl(value))
        val scheme = uri.scheme.orEmpty().lowercase()
        val port = if (uri.port >= 0) uri.port else if (scheme == "https") 443 else 80
        "$scheme://${uri.host.orEmpty().lowercase()}:$port" +
            if (rootOnly) "" else uri.path.orEmpty().trimEnd('/')
    }.getOrElse { value.trim().trimEnd('/') }

    override suspend fun updateEpg(id: Long, epgUrl: String): Boolean {
        val provider = repository.getProvider(id) ?: return false
        if (provider.epgUrl == epgUrl) return true
        return repository.updateProvider(provider.copy(epgUrl = epgUrl)) is Result.Success
    }

    override suspend fun updateCategoryPolicy(id: Long, policy: com.streamvault.domain.model.PanelCategoryPolicy?) {
        preferences?.setPanelCategoryPolicy(id, policy)
    }

    override suspend fun delete(id: Long): Boolean {
        if (repository.deleteProvider(id) !is Result.Success) return false
        preferences?.setPanelCategoryPolicy(id, null)
        return true
    }
}
