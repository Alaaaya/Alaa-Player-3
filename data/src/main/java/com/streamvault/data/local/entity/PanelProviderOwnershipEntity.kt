package com.streamvault.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/** Durable proof, committed atomically with the provider and encrypted typed snapshot. */
@Entity(
    tableName = "panel_provider_ownership",
    primaryKeys = ["device_code", "playlist_id"],
    foreignKeys = [ForeignKey(entity = ProviderEntity::class, parentColumns = ["id"],
        childColumns = ["provider_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["provider_id"], unique = true)]
)
data class PanelProviderOwnershipEntity(
    @ColumnInfo(name = "device_code") val deviceCode: String,
    @ColumnInfo(name = "playlist_id") val playlistId: String,
    @ColumnInfo(name = "provider_id") val providerId: Long
)
