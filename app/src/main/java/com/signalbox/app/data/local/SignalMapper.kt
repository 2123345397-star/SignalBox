package com.signalbox.app.data.local

import com.signalbox.domain.model.CustomReminderPoint
import com.signalbox.domain.model.DedupDecision
import com.signalbox.domain.model.FieldDiff
import com.signalbox.domain.model.ReminderIntensity
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.model.SignalStatus
import com.signalbox.domain.model.SignalType
import com.signalbox.domain.model.SubmissionInfo
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class PendingMergeRecord(
    val id: String,
    val decision: DedupDecision,
    val similarity: Double,
    val existingSignalId: String,
    val incomingSignalId: String? = null,
    val incomingItem: SignalItem,
    val mergedItem: SignalItem,
    val diffs: List<FieldDiff>,
    val reason: String,
    val createdAt: LocalDateTime
)

object SignalMapper {

    private const val EMPTY_OFFSETS_SENTINEL = "NONE"
    private val isoFormatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME

    fun toEntity(item: SignalItem): SignalEntity {
        val sources = item.sources.ifEmpty { setOf(item.primarySource) }
        return SignalEntity(
            id = item.id,
            title = item.title,
            normalizedTitle = item.normalizedTitle,
            courseOrGroup = item.courseOrGroup,
            normalizedCourse = item.normalizedCourse,
            type = item.type.name,
            primarySource = item.primarySource.name,
            sourcesCsv = sources.joinToString(",") { it.name },
            deadlineIso = item.deadline?.let(::formatIso),
            deadlineText = item.deadlineText,
            rawContent = item.rawContent,
            summary = item.summary,
            submissionMethod = item.submissionInfo.method,
            submissionTarget = item.submissionInfo.target,
            namingTemplate = item.submissionInfo.namingTemplate,
            status = item.status.name,
            isTruncatedSuspected = item.isTruncatedSuspected,
            truncationHint = item.truncationHint,
            fingerprint = item.fingerprint,
            createdAtIso = formatIso(item.createdAt),
            updatedAtIso = formatIso(item.updatedAt),
            reminderOffsetsCsv = serializeReminderOffsets(item.reminderOffsetsHours),
            customRemindersJson = customReminderPointsToJsonArray(item.customReminderPoints).toString()
        )
    }

    fun toDomain(entity: SignalEntity): SignalItem {
        val primarySource = parseEnum(entity.primarySource, SignalSource.MANUAL)
        val parsedSources = entity.sourcesCsv
            .split(",")
            .mapNotNull { token -> token.trim().takeIf { it.isNotEmpty() }?.let { runCatching { SignalSource.valueOf(it) }.getOrNull() } }
            .toSet()
            .ifEmpty { setOf(primarySource) }

        val createdAt = parseIso(entity.createdAtIso) ?: LocalDateTime.now()
        val updatedAt = parseIso(entity.updatedAtIso) ?: createdAt
        val customPoints = parseCustomReminderPointsJson(entity.customRemindersJson)
        val reminderOffsets = parseReminderOffsetsCsv(
            raw = entity.reminderOffsetsCsv,
            hasCustomPoints = customPoints.isNotEmpty()
        )

        return SignalItem(
            id = entity.id,
            title = entity.title,
            normalizedTitle = entity.normalizedTitle,
            courseOrGroup = entity.courseOrGroup,
            normalizedCourse = entity.normalizedCourse,
            type = parseEnum(entity.type, SignalType.NOTICE),
            primarySource = primarySource,
            sources = parsedSources,
            deadline = parseIso(entity.deadlineIso),
            deadlineText = entity.deadlineText,
            rawContent = entity.rawContent,
            summary = entity.summary,
            submissionInfo = SubmissionInfo(
                method = entity.submissionMethod,
                target = entity.submissionTarget,
                namingTemplate = entity.namingTemplate
            ),
            status = parseEnum(entity.status, SignalStatus.PENDING),
            isTruncatedSuspected = entity.isTruncatedSuspected,
            truncationHint = entity.truncationHint,
            fingerprint = entity.fingerprint,
            createdAt = createdAt,
            updatedAt = updatedAt,
            reminderOffsetsHours = reminderOffsets,
            customReminderPoints = customPoints
        )
    }

    fun toPendingMergeEntity(record: PendingMergeRecord): PendingMergeEntity {
        return PendingMergeEntity(
            id = record.id,
            decision = record.decision.name,
            similarity = record.similarity,
            existingSignalId = record.existingSignalId,
            incomingSignalId = record.incomingSignalId,
            incomingFingerprint = record.incomingItem.fingerprint,
            incomingSignalJson = signalToJson(record.incomingItem).toString(),
            mergedSignalJson = signalToJson(record.mergedItem).toString(),
            diffsJson = diffsToJson(record.diffs).toString(),
            reason = record.reason,
            createdAtIso = formatIso(record.createdAt)
        )
    }

    fun toPendingMergeRecord(entity: PendingMergeEntity): PendingMergeRecord? {
        return runCatching {
            val decision = DedupDecision.valueOf(entity.decision)
            val incoming = jsonToSignal(JSONObject(entity.incomingSignalJson))
            val merged = jsonToSignal(JSONObject(entity.mergedSignalJson))
            val diffs = jsonToDiffs(JSONArray(entity.diffsJson))
            val createdAt = parseIso(entity.createdAtIso) ?: LocalDateTime.now()
            PendingMergeRecord(
                id = entity.id,
                decision = decision,
                similarity = entity.similarity,
                existingSignalId = entity.existingSignalId,
                incomingSignalId = entity.incomingSignalId,
                incomingItem = incoming,
                mergedItem = merged,
                diffs = diffs,
                reason = entity.reason,
                createdAt = createdAt
            )
        }.getOrNull()
    }

    private fun signalToJson(item: SignalItem): JSONObject {
        val sources = item.sources.ifEmpty { setOf(item.primarySource) }
        val cleanedOffsets = item.reminderOffsetsHours.filter { it > 0 }.distinct().sortedDescending()
        return JSONObject().apply {
            put("id", item.id)
            put("title", item.title)
            put("normalizedTitle", item.normalizedTitle)
            put("courseOrGroup", item.courseOrGroup)
            put("normalizedCourse", item.normalizedCourse)
            put("type", item.type.name)
            put("primarySource", item.primarySource.name)
            put("sources", JSONArray(sources.map { it.name }))
            putNullable("deadlineIso", item.deadline?.let(::formatIso))
            putNullable("deadlineText", item.deadlineText)
            put("rawContent", item.rawContent)
            put("summary", item.summary)
            putNullable("submissionMethod", item.submissionInfo.method)
            putNullable("submissionTarget", item.submissionInfo.target)
            putNullable("namingTemplate", item.submissionInfo.namingTemplate)
            put("status", item.status.name)
            put("isTruncatedSuspected", item.isTruncatedSuspected)
            putNullable("truncationHint", item.truncationHint)
            put("fingerprint", item.fingerprint)
            put("createdAtIso", formatIso(item.createdAt))
            put("updatedAtIso", formatIso(item.updatedAt))
            put("reminderOffsetsHours", JSONArray(cleanedOffsets))
            put("customReminderPoints", customReminderPointsToJsonArray(item.customReminderPoints))
        }
    }

    private fun jsonToSignal(json: JSONObject): SignalItem {
        val primarySource = parseEnum(json.optString("primarySource"), SignalSource.MANUAL)
        val sourcesArray = json.optJSONArray("sources")
        val sources = buildSet {
            if (sourcesArray != null) {
                for (i in 0 until sourcesArray.length()) {
                    val name = sourcesArray.optString(i)
                    runCatching { SignalSource.valueOf(name) }.getOrNull()?.let(::add)
                }
            }
        }.ifEmpty { setOf(primarySource) }

        val customPoints = parseCustomReminderPointsJsonArray(json.optJSONArray("customReminderPoints"))
        val reminders = if (json.has("reminderOffsetsHours") && !json.isNull("reminderOffsetsHours")) {
            val remindersArray = json.optJSONArray("reminderOffsetsHours")
            if (remindersArray != null) {
                buildList {
                    for (i in 0 until remindersArray.length()) {
                        val value = remindersArray.optInt(i, -1)
                        if (value > 0) add(value)
                    }
                }.distinct().sortedDescending()
            } else if (customPoints.isNotEmpty()) {
                emptyList()
            } else {
                SignalItem.DEFAULT_REMINDER_OFFSETS_HOURS
            }
        } else if (customPoints.isNotEmpty()) {
            emptyList()
        } else {
            SignalItem.DEFAULT_REMINDER_OFFSETS_HOURS
        }

        val createdAt = parseIso(json.optNullableString("createdAtIso")) ?: LocalDateTime.now()
        val updatedAt = parseIso(json.optNullableString("updatedAtIso")) ?: createdAt

        return SignalItem(
            id = json.optString("id"),
            title = json.optString("title"),
            normalizedTitle = json.optString("normalizedTitle"),
            courseOrGroup = json.optString("courseOrGroup"),
            normalizedCourse = json.optString("normalizedCourse"),
            type = parseEnum(json.optString("type"), SignalType.NOTICE),
            primarySource = primarySource,
            sources = sources,
            deadline = parseIso(json.optNullableString("deadlineIso")),
            deadlineText = json.optNullableString("deadlineText"),
            rawContent = json.optString("rawContent"),
            summary = json.optString("summary"),
            submissionInfo = SubmissionInfo(
                method = json.optNullableString("submissionMethod"),
                target = json.optNullableString("submissionTarget"),
                namingTemplate = json.optNullableString("namingTemplate")
            ),
            status = parseEnum(json.optString("status"), SignalStatus.PENDING),
            isTruncatedSuspected = json.optBoolean("isTruncatedSuspected", false),
            truncationHint = json.optNullableString("truncationHint"),
            fingerprint = json.optString("fingerprint"),
            createdAt = createdAt,
            updatedAt = updatedAt,
            reminderOffsetsHours = reminders,
            customReminderPoints = customPoints
        )
    }

    private fun serializeReminderOffsets(offsets: List<Int>): String {
        val cleaned = offsets.filter { it > 0 }.distinct().sortedDescending()
        return if (cleaned.isEmpty()) EMPTY_OFFSETS_SENTINEL else cleaned.joinToString(",")
    }

    private fun parseReminderOffsetsCsv(raw: String, hasCustomPoints: Boolean): List<Int> {
        val trimmed = raw.trim()
        if (trimmed.equals(EMPTY_OFFSETS_SENTINEL, ignoreCase = true)) {
            return emptyList()
        }
        if (trimmed.isEmpty()) {
            return if (hasCustomPoints) emptyList() else SignalItem.DEFAULT_REMINDER_OFFSETS_HOURS
        }
        val parsed = trimmed
            .split(",")
            .mapNotNull { it.trim().toIntOrNull()?.takeIf { h -> h > 0 } }
            .distinct()
            .sortedDescending()
        return when {
            parsed.isNotEmpty() -> parsed
            hasCustomPoints -> emptyList()
            else -> SignalItem.DEFAULT_REMINDER_OFFSETS_HOURS
        }
    }

    private fun customReminderPointsToJsonArray(points: List<CustomReminderPoint>): JSONArray {
        return JSONArray().apply {
            for (point in points) {
                put(
                    JSONObject().apply {
                        put("triggerAtIso", formatIso(point.triggerAt))
                        putNullable("intensity", point.intensity?.name)
                        put("label", point.label)
                    }
                )
            }
        }
    }

    private fun parseCustomReminderPointsJson(rawJson: String?): List<CustomReminderPoint> {
        if (rawJson.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(rawJson) }.getOrNull() ?: return emptyList()
        return parseCustomReminderPointsJsonArray(array)
    }

    private fun parseCustomReminderPointsJsonArray(array: JSONArray?): List<CustomReminderPoint> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val triggerAt = parseIso(obj.optNullableString("triggerAtIso")) ?: continue
                val intensityRaw = obj.optNullableString("intensity")
                val intensity = intensityRaw?.let { name ->
                    runCatching { ReminderIntensity.valueOf(name) }.getOrNull()
                }
                val label = obj.optString("label", "")
                add(
                    CustomReminderPoint(
                        triggerAt = triggerAt,
                        intensity = intensity,
                        label = label
                    )
                )
            }
        }
    }

    private fun diffsToJson(diffs: List<FieldDiff>): JSONArray {
        return JSONArray().apply {
            for (diff in diffs) {
                put(
                    JSONObject().apply {
                        put("fieldName", diff.fieldName)
                        put("oldValue", diff.oldValue)
                        put("newValue", diff.newValue)
                    }
                )
            }
        }
    }

    private fun jsonToDiffs(array: JSONArray): List<FieldDiff> {
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                add(
                    FieldDiff(
                        fieldName = obj.optString("fieldName"),
                        oldValue = obj.optString("oldValue"),
                        newValue = obj.optString("newValue")
                    )
                )
            }
        }
    }

    private fun formatIso(dateTime: LocalDateTime): String = dateTime.format(isoFormatter)

    private fun parseIso(iso: String?): LocalDateTime? {
        if (iso.isNullOrBlank()) return null
        return runCatching { LocalDateTime.parse(iso, isoFormatter) }.getOrNull()
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String, fallback: T): T {
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }

    private fun JSONObject.putNullable(key: String, value: String?) {
        if (value != null) put(key, value)
    }

    private fun JSONObject.optNullableString(key: String): String? {
        return if (!has(key) || isNull(key)) null else optString(key)
    }
}
