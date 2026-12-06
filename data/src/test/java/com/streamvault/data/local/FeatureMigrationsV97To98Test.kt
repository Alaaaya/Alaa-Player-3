package com.streamvault.data.local

import androidx.room.withTransaction
import com.google.common.truth.Truth.assertThat
import com.streamvault.data.local.entity.PanelProviderOwnershipEntity
import com.streamvault.data.local.entity.ProviderConfigEntity
import com.streamvault.data.local.entity.ProviderEntity
import com.streamvault.domain.model.GuideSourcePolicy
import com.streamvault.domain.model.ChannelLogoSourcePolicy
import com.streamvault.domain.model.ProviderType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class FeatureMigrationsV97To98Test {
    @Test
    fun `migration preserves manual providers and never infers ownership`() {
        val context = RuntimeEnvironment.getApplication()
        val name = "panel-migration-97-98.db"
        ExportedSchemas.load(97).createDatabaseFile(context, name) { schema ->
            schema.insert(this, "providers", mapOf("id" to 1L, "name" to "Manual source"))
        }
        val room = ExportedSchemas.openWithProductionRegistry(context, name)
        try {
            val db = room.openHelper.writableDatabase
            assertThat(db.version).isEqualTo(STREAM_VAULT_DATABASE_VERSION)
            assertThat(db.longQuery("SELECT COUNT(*) FROM providers")).isEqualTo(1L)
            assertThat(db.longQuery("SELECT COUNT(*) FROM panel_provider_ownership")).isEqualTo(0L)
            assertThat(db.foreignKeyViolations()).isEmpty()
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun `owned row survives restart uses positive auto id and cascades without touching manual provider`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val name = "panel-durable-ownership.db"
        context.deleteDatabase(name)
        var room = ExportedSchemas.openWithProductionRegistry(context, name)
        try {
            val manual = room.providerDao().insertPanelProvider(
                ProviderEntity(name = "Same name", type = ProviderType.M3U, isActive = false))
            val ownedId = room.withTransaction {
                val id = room.providerDao().insertPanelProvider(
                    ProviderEntity(name = "Same name", type = ProviderType.M3U, isActive = false))
                check(room.providerSnapshotDao().commitConfiguration(config(id, "owned-identity")))
                room.providerDao().insertPanelOwnership(PanelProviderOwnershipEntity("DEVICE", "playlist", id))
                id
            }
            assertThat(ownedId).isGreaterThan(0L)
            assertThat(ownedId).isNotEqualTo(manual)
            room.close()
            room = ExportedSchemas.openWithProductionRegistry(context, name)
            assertThat(room.providerDao().panelOwnership("DEVICE"))
                .containsExactly(PanelProviderOwnershipEntity("DEVICE", "playlist", ownedId))
            assertThat(room.providerDao().panelOwnership("OTHER")).isEmpty()
            assertThat(room.providerSnapshotDao().getConfig(ownedId)?.identityKey).isEqualTo("owned-identity")
            room.providerDao().delete(ownedId)
            assertThat(room.providerSnapshotDao().getConfig(ownedId)).isNull()
            assertThat(room.providerDao().panelOwnership("DEVICE")).isEmpty()
            assertThat(room.providerDao().getById(manual)).isNotNull()
            assertThat(room.openHelper.writableDatabase.foreignKeyViolations()).isEmpty()
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun `duplicate ownership abort rolls back inserted provider rather than replacing any row`() = runBlocking<Unit> {
        val context = RuntimeEnvironment.getApplication()
        val name = "panel-ownership-rollback.db"
        context.deleteDatabase(name)
        val room = ExportedSchemas.openWithProductionRegistry(context, name)
        try {
            val first = room.providerDao().insertPanelProvider(
                ProviderEntity(name = "First", type = ProviderType.M3U, isActive = false))
            room.providerDao().insertPanelOwnership(PanelProviderOwnershipEntity("DEVICE", "playlist", first))
            try {
                room.withTransaction {
                    val second = room.providerDao().insertPanelProvider(
                        ProviderEntity(name = "Must roll back", type = ProviderType.M3U, isActive = false))
                    check(room.providerSnapshotDao().commitConfiguration(config(second, "must-rollback")))
                    room.providerDao().insertPanelOwnership(PanelProviderOwnershipEntity("DEVICE", "playlist", second))
                }
                fail("Duplicate ownership must abort")
            } catch (_: android.database.sqlite.SQLiteConstraintException) { }
            assertThat(room.providerDao().getAllSync().map { it.id }).containsExactly(first)
            assertThat(room.providerSnapshotDao().findProviderIdByIdentityKey("must-rollback")).isNull()
            assertThat(room.providerDao().panelOwnership("DEVICE"))
                .containsExactly(PanelProviderOwnershipEntity("DEVICE", "playlist", first))
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }
    private fun config(providerId: Long, identityKey: String) = ProviderConfigEntity(
        providerId = providerId, type = ProviderType.M3U, schemaVersion = 1,
        configurationGeneration = 1, identityKey = identityKey, encryptedConfigJson = "{}",
        guideSourcePolicy = GuideSourcePolicy.AUTO,
        channelLogoSourcePolicy = ChannelLogoSourcePolicy.SUPPLIER_PREFERRED, updatedAt = 1
    )

}
