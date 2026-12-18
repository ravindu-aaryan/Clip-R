package com.clipvault.data.db

import androidx.room.TypeConverter
import com.clipvault.domain.ClipType

class Converters {
    @TypeConverter
    fun clipTypeToString(type: ClipType): String = type.name

    @TypeConverter
    fun stringToClipType(value: String): ClipType =
        try {
            ClipType.valueOf(value)
        } catch (e: IllegalArgumentException) {
            ClipType.TEXT
        }
}
