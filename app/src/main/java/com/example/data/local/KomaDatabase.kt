package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
  entities = [GalleryEntity::class, SearchHistoryEntity::class],
  version = 3,
  exportSchema = false,
)
abstract class KomaDatabase : RoomDatabase() {
  abstract fun galleryDao(): GalleryDao
  abstract fun searchHistoryDao(): SearchHistoryDao

  companion object {
    private val MIGRATION_2_3 = object : Migration(2, 3) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `search_history_new` (
            `entryKey` TEXT NOT NULL,
            `sourceKey` TEXT NOT NULL,
            `query` TEXT NOT NULL,
            `label` TEXT NOT NULL,
            `sortApiValue` TEXT,
            `isSavedPreset` INTEGER NOT NULL,
            `updatedAt` INTEGER NOT NULL,
            PRIMARY KEY(`entryKey`)
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          INSERT OR REPLACE INTO `search_history_new`
            (`entryKey`, `sourceKey`, `query`, `label`, `sortApiValue`, `isSavedPreset`, `updatedAt`)
          SELECT
            'nh|' || `query`,
            'nh',
            `query`,
            `label`,
            `sortApiValue`,
            `isSavedPreset`,
            `updatedAt`
          FROM `search_history`
          """.trimIndent()
        )
        db.execSQL("DROP TABLE `search_history`")
        db.execSQL("ALTER TABLE `search_history_new` RENAME TO `search_history`")
      }
    }

    fun build(context: Context): KomaDatabase =
      Room.databaseBuilder(
        context.applicationContext,
        KomaDatabase::class.java,
        "mhentai_local.db",
      )
        .addMigrations(MIGRATION_2_3)
        .fallbackToDestructiveMigration(dropAllTables = true)
        .build()
  }
}
