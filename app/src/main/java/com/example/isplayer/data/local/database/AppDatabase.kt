package com.example.isplayer.data.local.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.isplayer.data.local.dao.FolderDao
import com.example.isplayer.data.local.dao.VideoDao
import com.example.isplayer.data.local.entity.FolderEntity
import com.example.isplayer.data.local.entity.VideoEntity

@Database(entities = [VideoEntity::class, FolderEntity::class], version = 5, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract val videoDao: VideoDao
    abstract val folderDao: FolderDao

    companion object {
        const val DATABASE_NAME = "cinematic_db"
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE videos ADD COLUMN playbackPosition INTEGER NOT NULL DEFAULT 0")
            }
        }
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_videos_uri ON videos(uri)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_videos_folderId_dateAdded ON videos(folderId, dateAdded)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_videos_lastPlayedAt ON videos(lastPlayedAt)")
            }
        }
    }
}
