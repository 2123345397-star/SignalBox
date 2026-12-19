package com.signalbox.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [SignalEntity::class, PendingMergeEntity::class],
    version = 1,
    exportSchema = false
)
abstract class SignalBoxDatabase : RoomDatabase() {
    abstract fun signalDao(): SignalDao
    abstract fun pendingMergeDao(): PendingMergeDao

    companion object {
        private const val DATABASE_NAME = "signalbox.db"

        fun create(context: Context): SignalBoxDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                SignalBoxDatabase::class.java,
                DATABASE_NAME
            )
                // 禁止破坏性迁移；后续升级数据库版本必须通过 addMigrations(...) 编写显式 Migration
                .build()
        }
    }
}
