package com.streamvault.feature.provider.panel

import java.security.MessageDigest
import java.net.URI
import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

enum class PanelStatus { REGISTERED, ACTIVE, PENDING, INACTIVE, EXPIRED, UNAUTHORIZED, REGISTRATION_EXPIRED, RATE_LIMITED, UNKNOWN }

enum class PanelPlaylistType { M3U, XTREAM }

data class PanelPlaylist(
    val id: String,
    val name: String,
    val type: PanelPlaylistType,
    val url: String?,
    val epgUrl: String?,
    val server: String?,
    val username: String?,
    val password: String?,
    val categoryPolicy: com.streamvault.domain.model.PanelCategoryPolicy? = null
) {
    val isUsable: Boolean
        get() = (epgUrl.isNullOrBlank() || validHttpUrl(epgUrl)) && when (type) {
            PanelPlaylistType.M3U -> validHttpUrl(url)
            PanelPlaylistType.XTREAM -> validHttpUrl(server) && !username.isNullOrBlank() && !password.isNullOrBlank()
        }

    /** Hash of every field that matters locally; a change means update. Never stored in clear. */
    fun fingerprint(): String {
        val raw = listOf(name, type.name, url, epgUrl, server, username, password).joinToString("") {
            if (it == null) "-1:" else "${it.length}:$it"
        }
        return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    override fun toString() = "PanelPlaylist(id=$id, name=$name, type=$type)"
}

data class PanelConfig(
    val status: PanelStatus,
    val deviceCode: String?,
    val expiresAt: String?,
    val retryAfterSeconds: Long?,
    val playlists: List<PanelPlaylist>,
    val appType: String? = null,
    // Includes unsupported/malformed entries with a valid ID, to protect existing assignments.
    val assignedPlaylistIds: Set<String> = playlists.map { it.id }.toSet(),
    val authoritativePlaylistSet: Boolean = true
) {
    fun matches(identity: PanelIdentity): Boolean =
        deviceCode == identity.code && appType == PanelClient.APP_TYPE

    /** A malformed non-null expiry is never an unlimited subscription. */
    fun expired(nowMillis: Long): Boolean {
        return expiresAtMillis()?.let { it <= nowMillis } ?: false
    }

    fun expiresAtMillis(): Long? {
        val text = expiresAt ?: return null
        return runCatching { Instant.parse(text).toEpochMilli() }.getOrElse {
            runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
                ?: Long.MIN_VALUE
        }
    }
}

class PanelParseException(message: String) : Exception(message)

object PanelConfigParser {
    private val json = Json { isLenient = false }

    fun parse(text: String): PanelConfig {
        val root = try {
            json.parseToJsonElement(text).jsonObject
        } catch (e: Exception) {
            throw PanelParseException("Panel response is not a JSON object")
        }
        val status = when (root.str("status")?.lowercase()) {
            "registered" -> PanelStatus.REGISTERED
            "active" -> PanelStatus.ACTIVE
            "pending" -> PanelStatus.PENDING
            "inactive" -> PanelStatus.INACTIVE
            "expired" -> PanelStatus.EXPIRED
            "unauthorized" -> PanelStatus.UNAUTHORIZED
            "registration_expired" -> PanelStatus.REGISTRATION_EXPIRED
            "rate_limited" -> PanelStatus.RATE_LIMITED
            else -> PanelStatus.UNKNOWN
        }
        if (status == PanelStatus.ACTIVE && root["playlists"] !is JsonArray) {
            throw PanelParseException("Active response has no playlist array")
        }
        val entries = (root["playlists"] as? JsonArray).orEmpty()
        val playlists = entries
            .mapNotNull { (it as? JsonObject)?.toPlaylist() }
            .distinctBy { it.id }
        return PanelConfig(
            status = status,
            deviceCode = root.str("device_code"),
            expiresAt = if (root["expires_at"] == null || root["expires_at"] is JsonNull) null
                else root.str("expires_at") ?: "invalid",
            retryAfterSeconds = root.str("retry_after")?.toLongOrNull(),
            playlists = playlists,
            appType = root.str("app_type"),
            assignedPlaylistIds = entries.mapNotNull { (it as? JsonObject)?.str("id") }.toSet(),
            authoritativePlaylistSet = entries.all { it is JsonObject && it.str("id") != null }
        )
    }

    private fun JsonObject.toPlaylist(): PanelPlaylist? {
        val id = str("id") ?: return null
        val type = when (str("type")?.lowercase()) {
            "m3u" -> PanelPlaylistType.M3U
            "xtream" -> PanelPlaylistType.XTREAM
            else -> return null
        }
        return PanelPlaylist(id, str("name") ?: "Playlist", type, str("url"), str("epg_url"), str("server"), str("username"), str("password"), PanelCategoryPolicyParser.parse(this))
    }

    private fun JsonObject.str(name: String): String? {
        val e: JsonElement = get(name) ?: return null
        if (e is JsonNull || e !is JsonPrimitive) return null
        return e.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    }
}

/** Link between a panel playlist and the local provider created for it. */
data class PanelMapping(val panelId: String, val localProviderId: Long, val fingerprint: String)

sealed class PanelSyncAction {
    data class Add(val playlist: PanelPlaylist) : PanelSyncAction()
    data class Update(val playlist: PanelPlaylist, val localProviderId: Long) : PanelSyncAction()
    data class Remove(val panelId: String, val localProviderId: Long) : PanelSyncAction()
}

/** Pure diff between what the panel says and what was created before. Only panel-managed providers are touched. */
fun planPanelSync(
    playlists: List<PanelPlaylist>,
    mappings: List<PanelMapping>,
    existingLocalIds: Set<Long>,
    assignedPlaylistIds: Set<String> = playlists.map { it.id }.toSet()
): List<PanelSyncAction> {
    val usable = playlists.distinctBy { it.id }.filter { it.isUsable }
    val byPanelId = mappings.associateBy { it.panelId }
    val actions = mutableListOf<PanelSyncAction>()
    for (p in usable) {
        val m = byPanelId[p.id]
        when {
            m == null || m.localProviderId !in existingLocalIds -> actions += PanelSyncAction.Add(p)
            m.fingerprint != p.fingerprint() -> actions += PanelSyncAction.Update(p, m.localProviderId)
        }
    }
    val liveIds = assignedPlaylistIds
    for (m in mappings) {
        if (m.panelId !in liveIds) {
            actions += PanelSyncAction.Remove(m.panelId, m.localProviderId)
        }
    }
    return actions
}

/** Only normal web playlist sources, never file/content/javascript schemes. */
private fun validHttpUrl(value: String?): Boolean = try {
    val uri = URI(value.orEmpty())
    uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank()
} catch (_: Exception) { false }
