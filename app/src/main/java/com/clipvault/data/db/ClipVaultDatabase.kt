package com.clipvault.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(entities = [ClipEntity::class], version = 1, exportSchema = false)
@TypeConverters(Converters::class)
abstract class ClipVaultDatabase : RoomDatabase() {
    abstract fun clipDao(): ClipDao

    companion object {
        const val NAME = "clipvault.db"
    }
}
