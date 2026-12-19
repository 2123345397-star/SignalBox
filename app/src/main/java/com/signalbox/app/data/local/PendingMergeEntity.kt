package com.signalbox.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "pending_merges")
data class PendingMergeEntity(
    @PrimaryKey val id: String,
    val decision: String,
    val similarity: Double,
    val existingSignalId: String,
    val incomingSignalId: String? = null,
    val incomingFingerprint: String = "",
    val incomingSignalJson: String,
    val mergedSignalJson: String,
    val diffsJson: String,
    val reason: String,
    val createdAtIso: String
)
