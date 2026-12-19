package com.signalbox.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [SignalEntity::class, PendingMergeEntity::class],
    version = 2,
    exportSchema = false
)
abstract class SignalBoxDatabase : RoomDatabase() {
    abstract fun signalDao(): SignalDao
    abstract fun pendingMergeDao(): PendingMergeDao

    companion object {
        private const val DATABASE_NAME = "signalbox.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE signals ADD COLUMN customRemindersJson TEXT NOT NULL DEFAULT '[]'"
                )
            }
        }

        fun create(context: Context): SignalBoxDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                SignalBoxDatabase::class.java,
                DATABASE_NAME
            )
                // 禁止破坏性迁移；所有版本升级必须通过显式 Migration 保留用户数据
                .addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
