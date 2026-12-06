package com.streamvault.feature.provider.panel

import com.streamvault.domain.model.LegacyProvider
import com.streamvault.domain.model.ProviderType
import com.streamvault.domain.model.Result
import com.streamvault.domain.repository.ProviderRepository
import com.streamvault.domain.usecase.M3uProviderSetupCommand
import com.streamvault.domain.usecase.ValidateAndAddProvider
import com.streamvault.domain.usecase.ValidateAndAddProviderResult
import com.streamvault.domain.usecase.XtreamProviderSetupCommand
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.Before
import org.mockito.kotlin.never
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class RepositoryPanelProviderGatewayTest {
    private val repository: ProviderRepository = mock()
    private val validate: ValidateAndAddProvider = mock()
    private val gateway = RepositoryPanelProviderGateway(repository, validate)
    private val saved = LegacyProvider(id = 42, name = "Source", type = ProviderType.M3U, serverUrl = "https://example.invalid")
    private val m3u = PanelPlaylist("id", "Source", PanelPlaylistType.M3U, "https://example.invalid/list",
        "https://example.invalid/epg", null, null, null)

    @Before fun setup() {
        whenever(repository.getProviders()).thenReturn(flowOf(emptyList()))
        kotlinx.coroutines.runBlocking {
            whenever(repository.getPanelOwnedProviders(any())).thenReturn(emptyMap())
            whenever(repository.ensurePanelOwnedProvider(any(), any(), any())).thenReturn(Result.success(42L))
        }
    }

    @Test fun duplicateManualM3uIsNotImportedOrAdopted() = runTest {
        whenever(repository.getProviders()).thenReturn(flowOf(listOf(saved.copy(m3uUrl = m3u.url!!))))
        assertNull(gateway.upsert("DEVICE", m3u, null))
        verify(validate, never()).addM3u(any(), anyOrNull())
    }

    @Test fun duplicateManualXtreamAndExportedXtreamAreNotImported() = runTest {
        val existing = saved.copy(type = ProviderType.XTREAM_CODES, username = "user")
        whenever(repository.getProviders()).thenReturn(flowOf(listOf(existing)))
        val xtream = m3u.copy(type = PanelPlaylistType.XTREAM, server = "https://EXAMPLE.invalid:443/",
            username = " user ", password = "secret")
        assertNull(gateway.upsert("DEVICE", xtream, null))
        val exported = m3u.copy(url = "https://example.invalid/get.php?username=user&password=secret&type=m3u_plus")
        assertNull(gateway.upsert("DEVICE", exported, null))
        verify(validate, never()).loginXtream(any(), anyOrNull())
        verify(validate, never()).addM3u(any(), anyOrNull())
    }

    @Test fun m3uUsesNormalValidationAndPreservesExistingId() = runTest {
        whenever(validate.addM3u(any(), anyOrNull())).thenReturn(ValidateAndAddProviderResult.Success(saved))
        whenever(repository.getPanelOwnedProviders("DEVICE")).thenReturn(mapOf("id" to 42L))
        assertEquals(42L, gateway.upsert("DEVICE", m3u, 42))
        val command = argumentCaptor<M3uProviderSetupCommand>()
        verify(validate).addM3u(command.capture(), anyOrNull())
        assertEquals(42L, command.firstValue.existingProviderId)
        assertEquals(m3u.url, command.firstValue.url)
        assertEquals(m3u.name, command.firstValue.name)
    }

    @Test fun xtreamUsesNormalValidationAndPreservesCredentialsAndId() = runTest {
        val playlist = m3u.copy(type = PanelPlaylistType.XTREAM, url = null,
            server = "https://example.invalid", username = "user", password = "secret")
        whenever(validate.loginXtream(any(), anyOrNull())).thenReturn(ValidateAndAddProviderResult.SavedWithWarning(saved, "sync"))
        whenever(repository.getPanelOwnedProviders("DEVICE")).thenReturn(mapOf("id" to 42L))
        assertNull(gateway.upsert("DEVICE", playlist, 42))
        val command = argumentCaptor<XtreamProviderSetupCommand>()
        verify(validate).loginXtream(command.capture(), anyOrNull())
        assertEquals(42L, command.firstValue.existingProviderId)
        assertEquals(playlist.server, command.firstValue.serverUrl)
        assertEquals(playlist.username, command.firstValue.username)
        assertEquals(playlist.password, command.firstValue.password)
        assertFalse(playlist.toString().contains("secret"))
    }

    @Test fun panelAndManualXtreamUseIdenticalNativeRepositoryRequest() = runTest {
        val validator: com.streamvault.domain.manager.ProviderSetupInputValidator = mock()
        whenever(validator.validateXtream(any(), any(), any(), any(), any(), any(), any()))
            .thenAnswer { call -> Result.success(
                com.streamvault.domain.manager.ValidatedXtreamProviderInput(
                    call.getArgument(0), call.getArgument(1), call.getArgument(2),
                    call.getArgument(4), call.getArgument(5), call.getArgument(6)
                )) }
        val native = ValidateAndAddProvider(validator, repository)
        val nativeGateway = RepositoryPanelProviderGateway(repository, native)
        val playlist = m3u.copy(type = PanelPlaylistType.XTREAM, url = null,
            server = "https://example.invalid", username = "fixture-user", password = "fixture-password")
        val provider = saved.copy(type = ProviderType.XTREAM_CODES)
        whenever(repository.setupProvider(any(), anyOrNull(), anyOrNull()))
            .thenReturn(Result.success(provider))

        // The normal Add provider command, followed by the panel-supplied command.
        assertTrue(native.loginXtream(XtreamProviderSetupCommand(
            serverUrl = playlist.server!!, username = playlist.username!!,
            password = playlist.password!!, name = playlist.name
        )) is ValidateAndAddProviderResult.Success)
        assertEquals(42L, nativeGateway.upsert("DEVICE", playlist, null))

        val requests = argumentCaptor<com.streamvault.domain.repository.ProviderSetupRequest>()
        verify(repository, org.mockito.kotlin.times(2))
            .setupProvider(requests.capture(), anyOrNull(), anyOrNull())
        val manual = requests.allValues[0] as com.streamvault.domain.repository.ProviderSetupRequest.Configured
        val panel = requests.allValues[1] as com.streamvault.domain.repository.ProviderSetupRequest.Configured
        // Only durable ownership reserves an ID first. There is no panel-specific
        // config, worker, HTTP action, parser or sync-mode switch downstream.
        assertEquals(manual, panel.copy(existingProviderId = manual.existingProviderId))
        assertTrue(panel.configuration is com.streamvault.domain.model.XtreamConfig)
        assertEquals(42L, panel.existingProviderId)
        assertFalse(playlist.toString().contains("fixture-password"))
    }

    @Test fun rejectedStagedEditWarningIsNotCachedAndIdenticalPollRetriesOwnedId() = runTest {
        val identity = PanelIdentity.fromAndroidId("1234567890abcdef")!!
        val old = m3u.copy(name = "Old committed name")
        val store = object : PanelStore {
            var state = PanelState(code = identity.code, token = identity.token,
                mappings = listOf(StoredMapping(m3u.id, 42L, old.fingerprint())))
            override fun read() = state
            override fun write(state: PanelState) { this.state = state }
        }
        whenever(repository.getPanelOwnedProviders(identity.code)).thenReturn(mapOf(m3u.id to 42L))
        whenever(repository.getProvider(42L)).thenReturn(saved.copy(epgUrl = m3u.epgUrl.orEmpty()))
        whenever(repository.getProviders()).thenReturn(flowOf(listOf(saved.copy(m3uUrl = old.url!!))))
        whenever(validate.addM3u(any(), anyOrNull())).thenReturn(
            ValidateAndAddProviderResult.SavedWithWarning(saved.copy(name = old.name), "Rejected staged edit"))
        val manager = PanelSyncManager(store, PanelClient(object : PanelTransport {
            override fun call(function: String, body: String) = PanelHttpReply(500, "")
        }, "Test"), { "1234567890abcdef" }, gateway)
        repeat(2) {
            assertEquals(1, manager.apply(listOf(m3u)))
            assertNotEquals(m3u.fingerprint(), store.state.mappings.single().fingerprint)
            assertEquals(mapOf(m3u.id to 42L), repository.getPanelOwnedProviders(identity.code))
        }
        verify(validate, org.mockito.kotlin.times(2)).addM3u(
            org.mockito.kotlin.argThat { existingProviderId == 42L }, anyOrNull())
        verify(repository, never()).ensurePanelOwnedProvider(any(), any(), any())
        verify(repository, never()).updateProvider(any())
        whenever(validate.addM3u(any(), anyOrNull())).thenReturn(ValidateAndAddProviderResult.Success(saved))
        manager.apply(listOf(m3u))
        assertEquals(m3u.fingerprint(), store.state.mappings.single().fingerprint)
        manager.apply(listOf(m3u))
        verify(validate, org.mockito.kotlin.times(3)).addM3u(any(), anyOrNull())
    }

    @Test fun invalidImporterResultDoesNotInventProviderId() = runTest {
        whenever(validate.addM3u(any(), anyOrNull())).thenReturn(ValidateAndAddProviderResult.ValidationError("Invalid"))
        assertNull(gateway.upsert("DEVICE", m3u, null))
    }

    @Test fun newProviderIsDurablyOwnedBeforeImporterStarts() = runTest {
        whenever(validate.addM3u(any(), anyOrNull())).thenReturn(ValidateAndAddProviderResult.Success(saved))
        assertEquals(42L, gateway.upsert("DEVICE", m3u, null))
        val order = org.mockito.kotlin.inOrder(repository, validate)
        order.verify(repository).ensurePanelOwnedProvider(eq("DEVICE"), eq("id"), any())
        order.verify(validate).addM3u(any(), anyOrNull())
        val command = argumentCaptor<M3uProviderSetupCommand>()
        verify(validate).addM3u(command.capture(), anyOrNull())
        assertEquals(42L, command.firstValue.existingProviderId)
    }

    @Test fun retryAfterProcessDeathUsesOwnedIdWithoutCreatingAnotherProvider() = runTest {
        whenever(repository.getPanelOwnedProviders("DEVICE")).thenReturn(mapOf("id" to 42L))
        whenever(repository.getProviders()).thenReturn(flowOf(listOf(saved.copy(m3uUrl = m3u.url!!))))
        whenever(validate.addM3u(any(), anyOrNull())).thenReturn(ValidateAndAddProviderResult.Success(saved))
        assertEquals(42L, gateway.upsert("DEVICE", m3u, null))
        verify(repository, never()).ensurePanelOwnedProvider(any(), any(), any())
    }

    @Test fun forgedExistingIdAndDeduplicatingImporterCannotTransferOwnership() = runTest {
        assertNull(gateway.upsert("DEVICE", m3u, 999))
        verify(validate, never()).addM3u(any(), anyOrNull())
        whenever(validate.addM3u(any(), anyOrNull()))
            .thenReturn(ValidateAndAddProviderResult.Success(saved.copy(id = 999)))
        assertNull(gateway.upsert("DEVICE", m3u, null))
    }

    @Test fun ownedUpdateStillRefusesManualProviderCollision() = runTest {
        whenever(repository.getPanelOwnedProviders("DEVICE")).thenReturn(mapOf("id" to 10L))
        whenever(repository.getProviders()).thenReturn(flowOf(listOf(saved.copy(m3uUrl = m3u.url!!))))
        assertNull(gateway.upsert("DEVICE", m3u, 10))
        verify(validate, never()).addM3u(any(), anyOrNull())
    }

    @Test fun epgIsPropagatedThroughDomainRepositoryAndCanBeCleared() = runTest {
        whenever(repository.getProvider(42)).thenReturn(saved)
        whenever(repository.updateProvider(any())).thenReturn(Result.Success(Unit))
        assertTrue(gateway.updateEpg(42, m3u.epgUrl!!))
        val update = argumentCaptor<LegacyProvider>()
        verify(repository).updateProvider(update.capture())
        assertEquals(m3u.epgUrl, update.firstValue.epgUrl)
        assertEquals(saved.id, update.firstValue.id)
        whenever(repository.getProvider(42)).thenReturn(saved.copy(epgUrl = m3u.epgUrl.orEmpty()))
        assertTrue(gateway.updateEpg(42, ""))
    }

    @Test fun existingIdsReadFromNormalRepository() = runTest {
        whenever(repository.getProviders()).thenReturn(flowOf(listOf(saved, saved.copy(id = 100))))
        assertEquals(setOf(42L, 100L), gateway.existingIds())
        whenever(repository.getProvider(7)).thenReturn(null)
        assertFalse(gateway.updateEpg(7, "https://example.invalid/epg"))
    }
}
