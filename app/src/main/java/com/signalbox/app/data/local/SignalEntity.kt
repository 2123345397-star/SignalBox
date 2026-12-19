package com.signalbox.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "signals")
data class SignalEntity(
    @PrimaryKey val id: String,
    val title: String,
    val normalizedTitle: String,
    val courseOrGroup: String,
    val normalizedCourse: String,
    val type: String,
    val primarySource: String,
    val sourcesCsv: String,
    val deadlineIso: String?,
    val deadlineText: String?,
    val rawContent: String,
    val summary: String,
    val submissionMethod: String?,
    val submissionTarget: String?,
    val namingTemplate: String?,
    val status: String,
    val isTruncatedSuspected: Boolean,
    val truncationHint: String?,
    val fingerprint: String,
    val createdAtIso: String,
    val updatedAtIso: String,
    val reminderOffsetsCsv: String = "72,24,6,2",
    @ColumnInfo(defaultValue = "'[]'")
    val customRemindersJson: String = "[]"
)
