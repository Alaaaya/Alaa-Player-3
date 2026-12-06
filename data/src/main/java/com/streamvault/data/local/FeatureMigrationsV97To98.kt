package com.streamvault.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal object FeatureMigrationsV97To98 {
    val MIGRATION_97_98 = object : Migration(97, 98) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `panel_provider_ownership` (`device_code` TEXT NOT NULL, `playlist_id` TEXT NOT NULL, `provider_id` INTEGER NOT NULL, PRIMARY KEY(`device_code`, `playlist_id`), FOREIGN KEY(`provider_id`) REFERENCES `providers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_panel_provider_ownership_provider_id` ON `panel_provider_ownership` (`provider_id`)")
        }
    }
}
