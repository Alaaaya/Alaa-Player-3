package com.streamvault.feature.provider.panel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PanelSyncManagerTest {
    private val id = PanelIdentity.fromAndroidId("1234567890abcdef")!!
    private fun playlist(key: String = "p", url: String? = "https://example.invalid/list") =
        PanelPlaylist(key, "Source $key", PanelPlaylistType.M3U, url, "https://example.invalid/epg", null, null, null)
    private fun config(status: PanelStatus, code: String? = id.code, app: String? = PanelClient.APP_TYPE,
                       expiry: String? = null, lists: List<PanelPlaylist> = emptyList()) =
        PanelConfig(status, code, expiry, null, lists, app)

    private class RecordingStore(initial: PanelState = PanelIdentity.fromAndroidId("1234567890abcdef")!!.let { PanelState(code = it.code, token = it.token) }) : PanelStore {
        var state = initial
        val writes = mutableListOf<PanelState>()
        var failNext = false
        override fun read() = state
        override fun write(state: PanelState) {
            if (failNext) { failNext = false; throw java.io.IOException("storage") }
            this.state = state
            writes += state
        }
    }
    private class Gateway : PanelProviderGateway {
        val owners = mutableMapOf<Pair<String, String>, Long>()
        val ids = mutableSetOf<Long>(999) // This manually created provider must NEVER be touched.
        val upserts = mutableListOf<Pair<PanelPlaylist, Long?>>()
        val deletions = mutableListOf<Long>()
        val epgs = mutableListOf<Pair<Long, String>>()
        val policies = mutableListOf<Pair<Long, com.streamvault.domain.model.PanelCategoryPolicy?>>()
        override suspend fun updateCategoryPolicy(id: Long, policy: com.streamvault.domain.model.PanelCategoryPolicy?) {
            policies += id to policy
        }
        var sequence = 10L
        var failImportKey: String? = null
        var importCancel = false
        var failDelete = false
        var failEpg = false
        var afterImport: (() -> Unit)? = null
        override suspend fun existingIds() = ids.toSet()
        override suspend fun ownedProviders(deviceCode: String) =
            owners.filterKeys { it.first == deviceCode }.mapKeys { it.key.second }.filterValues { it in ids }
        override suspend fun upsert(deviceCode: String, playlist: PanelPlaylist, existingId: Long?): Long? {
            upserts += playlist to existingId
            val id = existingId ?: owners[deviceCode to playlist.id]?.takeIf { it in ids } ?: sequence++
            ids += id
            owners[deviceCode to playlist.id] = id // Atomic row + marker precedes network/import.
            if (importCancel) throw CancellationException()
            if (playlist.id == failImportKey) throw java.io.IOException("import")
            afterImport?.invoke()
            return id
        }
        override suspend fun delete(id: Long): Boolean {
            deletions += id
            if (failDelete) return false
            ids -= id
            return true
        }
        override suspend fun updateEpg(id: Long, epgUrl: String): Boolean {
            epgs += id to epgUrl
            return !failEpg
        }
    }
    private fun manager(store: PanelStore = RecordingStore(), gateway: Gateway = Gateway(),
                        transport: PanelTransport = object : PanelTransport {
                            override fun call(function: String, body: String) = PanelHttpReply(500, "")
                        }, delay: suspend (Long) -> Unit = {}, now: () -> Long = { 1000L },
                        scope: CoroutineScope = CoroutineScope(SupervisorJob())) =
        PanelSyncManager(store, PanelClient(transport, "Alaa Player 3 / Test"), { "1234567890abcdef" },
            gateway, delay, now, scope)

    @Test fun reconciliationAddsUpdatesAndRemovesOnlyManagedProviders() = runTest {
        val store = RecordingStore()
        val gateway = Gateway()
        val manager = manager(store, gateway)
        val first = playlist()
        assertEquals(1, manager.apply(listOf(first)))
        assertEquals(10L, store.state.mappings.single().localProviderId)
        assertEquals(listOf(10L to first.epgUrl!!), gateway.epgs)
        assertEquals(2, store.writes.size) // ID journal first, complete fingerprint second.
        assertEquals("", store.writes[0].mappings.single().fingerprint)
        assertEquals(first.fingerprint(), store.writes[1].mappings.single().fingerprint)
        manager.apply(listOf(first))
        assertEquals(1, gateway.upserts.size) // idempotent unchanged config
        val update = first.copy(name = "Changed", epgUrl = "https://example.invalid/epg2")
        manager.apply(listOf(update))
        assertEquals(10L, gateway.upserts.last().second)
        assertEquals(10L, store.state.mappings.single().localProviderId)
        assertEquals(update.epgUrl, gateway.epgs.last().second)
        manager.apply(emptyList())
        assertTrue(store.state.mappings.isEmpty())
        assertEquals(listOf(10L), gateway.deletions)
        assertEquals(setOf(999L), gateway.ids)
    }

    @Test fun assignedButUnusablePlaylistRetainsPreviousProvider() = runTest {
        val store = RecordingStore()
        val gateway = Gateway()
        val manager = manager(store, gateway)
        manager.apply(listOf(playlist()))
        manager.apply(listOf(playlist(url = "file:///secret")))
        manager.apply(emptyList(), setOf("p")) // Unknown type, still an assigned ID.
        assertEquals(1, store.state.mappings.size)
        assertEquals(1, gateway.upserts.size)
        assertTrue(gateway.deletions.isEmpty())
    }

    @Test fun deletedLocalProviderIsRecreatedButDroppedMissingMappingIsCleaned() = runTest {
        val store = RecordingStore()
        val gateway = Gateway()
        val manager = manager(store, gateway)
        manager.apply(listOf(playlist()))
        gateway.ids -= 10L
        manager.apply(listOf(playlist()))
        assertNull(gateway.upserts.last().second)
        assertEquals(11L, store.state.mappings.single().localProviderId)
        gateway.ids -= 11L
        manager.apply(emptyList())
        assertTrue(store.state.mappings.isEmpty())
        assertTrue(gateway.deletions.isEmpty())
    }

    @Test fun importerExceptionDoesNotStopOtherAssignmentsOrFutureRetries() = runTest {
        val store = RecordingStore()
        val gateway = Gateway().apply { failImportKey = "bad" }
        val manager = manager(store, gateway)
        manager.apply(listOf(playlist("bad"), playlist("good")))
        assertEquals("good", store.state.mappings.single().panelId)
        gateway.failImportKey = null
        manager.apply(listOf(playlist("bad"), playlist("good")))
        assertEquals(setOf("bad", "good"), store.state.mappings.map { it.panelId }.toSet())
        assertTrue(999L in gateway.ids)
    }

    @Test fun successfulActionsPersistBeforeNextImporterStarts() = runTest {
        val store = RecordingStore()
        val gateway = Gateway()
        val manager = manager(store, gateway)
        var imports = 0
        gateway.afterImport = {
            if (++imports == 2) assertEquals("one", store.state.mappings.single().panelId)
        }
        manager.apply(listOf(playlist("one"), playlist("two")))
        assertEquals(4, store.writes.size)
    }

    @Test fun writeFailureKeepsDurableOwnershipAndDoesNotContinueBatch() = runTest {
        val store = RecordingStore().apply { failNext = true }
        val gateway = Gateway()
        try { manager(store, gateway).apply(listOf(playlist("one"), playlist("two"))); fail() }
        catch (_: java.io.IOException) { }
        assertEquals(1, gateway.upserts.size)
        assertTrue(gateway.deletions.isEmpty())
        assertEquals(setOf(999L, 10L), gateway.ids)
        assertEquals(mapOf("one" to 10L), gateway.ownedProviders(id.code))
        assertTrue(store.state.mappings.isEmpty())
        manager(store, gateway).apply(emptyList()) // A fresh process still revokes the orphan.
        assertEquals(setOf(999L), gateway.ids)
    }

    @Test fun cancellationIsNotConvertedToAnImportFailure() = runTest {
        val gateway = Gateway().apply { importCancel = true }
        try { manager(gateway = gateway).apply(listOf(playlist())); fail() }
        catch (_: CancellationException) { }
    }

    @Test fun onlyMatchingActiveConfigurationCanImport() = runTest {
        for ((code, app) in listOf(null to "alaa_player", id.code to null,
                "WRONG" to "alaa_player", id.code to "universe")) {
            val gateway = Gateway()
            manager(gateway = gateway).handle(id, config(PanelStatus.ACTIVE, code, app, lists = listOf(playlist())))
            assertTrue(gateway.upserts.isEmpty())
        }
        val store = RecordingStore()
        val gateway = Gateway()
        manager(store, gateway).handle(id, config(PanelStatus.ACTIVE, lists = listOf(playlist())))
        assertEquals(1, gateway.upserts.size)
        assertTrue(store.state.everActive)
    }

    @Test fun inactiveExpiredUnauthorizedAndRegistrationExpiredRevokeWithoutRotating() = runTest {
        for (status in listOf(PanelStatus.INACTIVE, PanelStatus.EXPIRED, PanelStatus.UNAUTHORIZED,
                PanelStatus.REGISTRATION_EXPIRED, PanelStatus.PENDING)) {
            val store = RecordingStore(PanelState(code = id.code, token = id.token))
            val gateway = Gateway()
            val manager = manager(store, gateway)
            manager.apply(listOf(playlist()))
            val step = manager.handle(id, config(status))
            assertSame(id, step.identity)
            assertEquals(id.code, store.state.code)
            assertEquals(id.token, store.state.token)
            assertTrue(store.state.mappings.isEmpty())
            assertEquals(setOf(999L), gateway.ids)
            assertEquals(status in setOf(PanelStatus.UNAUTHORIZED, PanelStatus.REGISTRATION_EXPIRED), step.reRegister)
        }
    }

    @Test fun activePastExpiryOrInvalidExpiryRevokesRatherThanImports() = runTest {
        for (expiry in listOf("1970-01-01T00:00:00Z", "malformed")) {
            val store = RecordingStore()
            val gateway = Gateway()
            val manager = manager(store, gateway)
            manager.apply(listOf(playlist()))
            manager.handle(id, config(PanelStatus.ACTIVE, expiry = expiry, lists = listOf(playlist("new"))))
            assertEquals(1, gateway.upserts.size)
            assertTrue(store.state.mappings.isEmpty())
            assertEquals(PanelUiStatus.STOPPED, manager.state.value.status)
        }
    }

    @Test fun rateLimitAndUnknownStatusesDoNotMutateProvidersOrStore() = runTest {
        val store = RecordingStore()
        val gateway = Gateway()
        val manager = manager(store, gateway)
        manager.apply(listOf(playlist()))
        val before = store.state
        val writes = store.writes.size
        for (status in listOf(PanelStatus.RATE_LIMITED, PanelStatus.UNKNOWN, PanelStatus.REGISTERED)) {
            manager.handle(id, config(status))
        }
        assertEquals(before, store.state)
        assertEquals(writes, store.writes.size)
        assertTrue(gateway.deletions.isEmpty())
    }

    @Test fun failedDeletionKeepsMappingForRetry() = runTest {
        val store = RecordingStore()
        val gateway = Gateway()
        val manager = manager(store, gateway)
        manager.apply(listOf(playlist()))
        gateway.failDelete = true
        try { manager.handle(id, config(PanelStatus.UNAUTHORIZED)); fail() }
        catch (_: IllegalStateException) { }
        assertEquals(1, store.state.mappings.size)
        gateway.failDelete = false
        assertTrue(manager.handle(id, config(PanelStatus.UNAUTHORIZED)).reRegister)
        assertTrue(store.state.mappings.isEmpty())
    }

    @Test fun killedImporterIsResumedByOwnedMarkerWithoutAdoptingManualProvider() = runTest {
        val store = RecordingStore()
        val gateway = Gateway().apply { importCancel = true }
        try { manager(store, gateway).apply(listOf(playlist())); fail() }
        catch (_: CancellationException) { }
        assertTrue(store.state.mappings.isEmpty())
        assertEquals(mapOf("p" to 10L), gateway.ownedProviders(id.code))
        gateway.importCancel = false
        manager(store, gateway).apply(listOf(playlist()))
        assertEquals(10L, gateway.upserts.last().second)
        assertEquals(10L, store.state.mappings.single().localProviderId)
        assertEquals(setOf(999L, 10L), gateway.ids)
    }

    @Test fun killedImporterWithoutCacheIsRevokedAfterRestartForEveryDenial() = runTest {
        for (status in listOf(PanelStatus.INACTIVE, PanelStatus.EXPIRED, PanelStatus.UNAUTHORIZED,
                PanelStatus.REGISTRATION_EXPIRED, PanelStatus.PENDING)) {
            val store = RecordingStore()
            val gateway = Gateway().apply { importCancel = true }
            try { manager(store, gateway).apply(listOf(playlist())); fail() }
            catch (_: CancellationException) { }
            gateway.importCancel = false
            manager(store, gateway).handle(id, config(status))
            assertEquals(listOf(10L), gateway.deletions)
            assertEquals(setOf(999L), gateway.ids)
        }
    }

    @Test fun cachedOwnershipCannotAdoptManualOrOtherDeviceProviders() = runTest {
        val store = RecordingStore().apply {
            state = state.copy(mappings = listOf(StoredMapping("p", 999L, "")))
        }
        val gateway = Gateway().apply {
            ids += 777L
            owners["OTHER" to "foreign"] = 777L
        }
        manager(store, gateway).apply(emptyList())
        assertTrue(gateway.deletions.isEmpty())
        assertEquals(setOf(999L, 777L), gateway.ids)
    }

    @Test fun registrationMustBeExactBeforeAnyConfigFetch() = runTest {
        for (registration in listOf(
            """{"status":"registered"}""",
            """{"status":"registered","device_code":"${id.code}","app_type":"universe"}""",
            """{"status":"active","device_code":"${id.code}","app_type":"alaa_player","playlists":[]}""",
            """{"status":"unauthorized"}""")) {
            val calls = mutableListOf<String>()
            val transport = object : PanelTransport {
                override fun call(function: String, body: String): PanelHttpReply {
                    calls += function
                    return PanelHttpReply(200, registration)
                }
            }
            val manager = manager(transport = transport, delay = { throw CancellationException() })
            try { manager.runLoop(); fail() } catch (_: CancellationException) { }
            assertEquals(listOf("register_device_v2"), calls)
        }
    }

    @Test fun serverDeletionReRegistersSameIdentityAndBackoffIsBounded() = runTest {
        val store = RecordingStore()
        val gateway = Gateway()
        val requests = mutableListOf<Pair<String, String>>()
        val waits = mutableListOf<Long>()
        val transport = object : PanelTransport {
            override fun call(function: String, body: String): PanelHttpReply {
                requests += function to body
                return if (function == "register_device_v2") PanelHttpReply(200,
                    """{"status":"registered","device_code":"${id.code}","app_type":"alaa_player"}""")
                else PanelHttpReply(200, """{"status":"unauthorized"}""")
            }
        }
        val manager = manager(store, gateway, transport, delay = {
            waits += it
            if (waits.size == 3) throw CancellationException()
        })
        manager.apply(listOf(playlist()))
        try { manager.runLoop(); fail() } catch (_: CancellationException) { }
        val registrations = requests.filter { it.first == "register_device_v2" }
        assertEquals(3, registrations.size)
        assertEquals(1, registrations.map { it.second }.distinct().size)
        assertEquals(id.code, store.state.code)
        assertEquals(id.token, store.state.token)
        assertTrue(waits.zipWithNext().all { (a, b) -> b > a })
        assertTrue(store.state.mappings.isEmpty())
        for (seconds in listOf(Long.MAX_VALUE, Long.MIN_VALUE, -1, 0, 1, 300, 1000)) {
            assertTrue(manager.jitter(seconds) in 1000L..86400999L)
        }
    }

    @Test fun hourlyServerCooldownIsHonoredAndHugeValuesCannotOverflow() = runTest {
        for (hint in listOf(3600L, Long.MAX_VALUE)) {
            val waits = mutableListOf<Long>()
            val transport = object : PanelTransport {
                override fun call(function: String, body: String) = PanelHttpReply(429, "", hint)
            }
            val manager = manager(transport = transport, delay = {
                waits += it
                throw CancellationException()
            })
            try { manager.runLoop(); fail() } catch (_: CancellationException) { }
            val wait = waits.single()
            if (hint == 3600L) assertTrue(wait in 3600000L..3600999L)
            else assertTrue(wait in 86400000L..86400999L)
        }
    }

    @Test fun loopRetriesStoreFailureAndPropagatesCancellation() = runTest {
        val store = RecordingStore(PanelState()).apply { failNext = true }
        var requests = 0
        var waits = 0
        val transport = object : PanelTransport {
            override fun call(function: String, body: String): PanelHttpReply {
                requests++
                return PanelHttpReply(500, "")
            }
        }
        val manager = manager(store = store, transport = transport, delay = {
            if (++waits == 2) throw CancellationException()
        })
        try { manager.runLoop(); fail() } catch (_: CancellationException) { }
        assertEquals(2, waits)
        assertEquals(1, requests)
        assertEquals(id.code, store.state.code)
    }

    @Test fun enrollmentSurvivesScreenCancellationAndStartupDoesNotAutoEnroll() = runTest {
        val appScope = backgroundScope
        val screenScope = CoroutineScope(SupervisorJob())
        val store = RecordingStore(PanelState())
        var calls = 0
        val transport = object : PanelTransport {
            override fun call(function: String, body: String): PanelHttpReply {
                assertEquals(id.code, store.state.code) // Saved before any RPC.
                calls++
                return PanelHttpReply(500, "")
            }
        }
        val manager = manager(store = store, transport = transport, delay = { kotlinx.coroutines.delay(it) }, scope = appScope)
        manager.startIfEnrolled()
        runCurrent()
        assertTrue(store.writes.isEmpty())
        assertEquals(0, calls)
        manager.start(screenScope)
        manager.enroll() // idempotent
        runCurrent()
        assertTrue(store.state.stableIdentity)
        assertEquals(1, calls)
        screenScope.cancel()
        advanceTimeBy(12000)
        runCurrent()
        assertEquals(2, calls)
    }
    @Test fun categoryOnlyRefreshNeverImportsAndFailedSourceUpdateCannotApplyNewSettings() = runTest {
        val gateway = Gateway()
        val manager = manager(gateway = gateway)
        val old = playlist()
        manager.apply(listOf(old))
        val policy = com.streamvault.domain.model.PanelCategoryPolicy(
            "11111111-1111-1111-1111-111111111111", "hc1_" + "a".repeat(64),
            mapOf("live" to setOf("7")), emptyMap())
        val reordered = old.copy(categoryPolicy = policy)
        manager.apply(listOf(reordered))
        assertEquals(1, gateway.upserts.size)
        assertEquals(policy, gateway.policies.last().second)
        val writes = gateway.policies.size
        gateway.failImportKey = old.id
        manager.apply(listOf(reordered.copy(url = "https://example.invalid/new",
            categoryPolicy = policy.copy(providerGeneration = "22222222-2222-2222-2222-222222222222"))))
        assertEquals(writes, gateway.policies.size)
        gateway.failImportKey = null
        manager.apply(listOf(old))
        assertNull(gateway.policies.last().second)
    }

    @Test fun committedSourceReplacesSettingsGenerationEvenIfEpgFails() = runTest {
        val gateway = Gateway()
        val manager = manager(gateway = gateway)
        val oldPolicy = com.streamvault.domain.model.PanelCategoryPolicy(
            "11111111-1111-1111-1111-111111111111", "hc1_" + "a".repeat(64),
            mapOf("live" to setOf("7")), emptyMap())
        val old = playlist().copy(categoryPolicy = oldPolicy)
        manager.apply(listOf(old))
        gateway.failEpg = true
        val next = old.copy(url = "https://example.invalid/replacement",
            categoryPolicy = oldPolicy.copy(providerGeneration = "22222222-2222-2222-2222-222222222222",
                hiddenIds = mapOf("live" to emptySet())))
        manager.apply(listOf(next))
        assertEquals(next.categoryPolicy, gateway.policies.last().second)
        assertEquals(10L, gateway.policies.last().first)
        manager.apply(listOf(next.copy(url = "https://example.invalid/third", categoryPolicy = null)))
        assertNull(gateway.policies.last().second)
    }

}
