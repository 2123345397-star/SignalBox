package com.signalbox.app.data.local

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class StudyHistoryEntry(
    val id: String,
    val pageTitle: String,
    val question: String,
    val explanation: String,
    val createdAtMillis: Long
)

/**
 * 纯本地小信箱搜题解析历史记录（SharedPreferences MODE_PRIVATE，最多保留 100 条，不上传服务器）。
 */
class StudyHistoryStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _historyState = MutableStateFlow(load())
    val historyState: StateFlow<List<StudyHistoryEntry>> = _historyState.asStateFlow()

    @Synchronized
    fun addEntry(
        question: String,
        explanation: String,
        pageTitle: String = "",
        createdAtMillis: Long = System.currentTimeMillis()
    ) {
        val cleanQuestion = question.trim()
        val cleanExplanation = explanation.trim()
        if (cleanQuestion.isBlank() || cleanExplanation.isBlank()) return

        val newItem = StudyHistoryEntry(
            id = "sh-${UUID.randomUUID().toString().take(8)}",
            pageTitle = pageTitle.trim().take(60),
            question = cleanQuestion.take(6000),
            explanation = cleanExplanation.take(8000),
            createdAtMillis = createdAtMillis
        )
        val updated = buildList {
            add(newItem)
            for (existing in _historyState.value) {
                if (existing.question != cleanQuestion || existing.explanation != cleanExplanation) {
                    add(existing)
                }
                if (size >= MAX_ENTRIES) break
            }
        }
        persist(updated)
    }

    @Synchronized
    fun deleteEntry(id: String) {
        val updated = _historyState.value.filterNot { it.id == id }
        persist(updated)
    }

    @Synchronized
    fun clearAll() {
        persist(emptyList())
    }

    private fun persist(list: List<StudyHistoryEntry>) {
        val array = JSONArray()
        for (entry in list) {
            val obj = JSONObject()
                .put("id", entry.id)
                .put("pageTitle", entry.pageTitle)
                .put("question", entry.question)
                .put("explanation", entry.explanation)
                .put("createdAtMillis", entry.createdAtMillis)
            array.put(obj)
        }
        prefs.edit().putString(KEY_ITEMS, array.toString()).apply()
        _historyState.value = list
    }

    private fun load(): List<StudyHistoryEntry> {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val results = mutableListOf<StudyHistoryEntry>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
            val question = obj.optString("question").takeIf { it.isNotBlank() } ?: continue
            val explanation = obj.optString("explanation").takeIf { it.isNotBlank() } ?: continue
            results.add(
                StudyHistoryEntry(
                    id = id,
                    pageTitle = obj.optString("pageTitle"),
                    question = question,
                    explanation = explanation,
                    createdAtMillis = obj.optLong("createdAtMillis", 0L)
                )
            )
        }
        return results
    }

    companion object {
        private const val PREFS_NAME = "signalbox_study_history"
        private const val KEY_ITEMS = "history_items_json"
        private const val MAX_ENTRIES = 100
    }
}
