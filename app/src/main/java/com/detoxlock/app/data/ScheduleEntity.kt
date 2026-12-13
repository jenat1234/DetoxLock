package com.detoxlock.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "schedules")
data class ScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val startHour: Int,
    val startMinute: Int,
    val durationMinutes: Int,
    val daysBitmask: Int = 0b1111111, // bit 0 = Sun, 1 = Mon, ... 6 = Sat
    val enabled: Boolean = true
)
