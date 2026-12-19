package com.signalbox.app.data.local

import android.content.Context
import android.content.SharedPreferences
import com.signalbox.domain.service.AssignmentFileNameFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AssignmentNamingProfile(
    val studentId: String = "",
    val studentName: String = "",
    val className: String = "",
    val defaultTemplate: String = AssignmentFileNameFormatter.DEFAULT_TEMPLATE,
    val defaultExtension: String = ""
) {
    val isConfigured: Boolean
        get() = studentId.isNotBlank() || studentName.isNotBlank()
}

/**
 * 纯本地学号、班级与作业默认命名偏好存储（SharedPreferences MODE_PRIVATE）。
 */
class AssignmentNamingStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _profileState = MutableStateFlow(loadProfile())
    val profileState: StateFlow<AssignmentNamingProfile> = _profileState.asStateFlow()

    @Synchronized
    fun saveProfile(profile: AssignmentNamingProfile) {
        val normalized = AssignmentNamingProfile(
            studentId = profile.studentId.trim(),
            studentName = profile.studentName.trim(),
            className = profile.className.trim(),
            defaultTemplate = profile.defaultTemplate.trim()
                .ifBlank { AssignmentFileNameFormatter.DEFAULT_TEMPLATE },
            defaultExtension = AssignmentFileNameFormatter.sanitizeExtension(profile.defaultExtension)
        )
        prefs.edit()
            .putString(KEY_STUDENT_ID, normalized.studentId)
            .putString(KEY_STUDENT_NAME, normalized.studentName)
            .putString(KEY_CLASS_NAME, normalized.className)
            .putString(KEY_DEFAULT_TEMPLATE, normalized.defaultTemplate)
            .putString(KEY_DEFAULT_EXTENSION, normalized.defaultExtension)
            .apply()
        _profileState.value = normalized
    }

    private fun loadProfile(): AssignmentNamingProfile {
        val template = prefs.getString(KEY_DEFAULT_TEMPLATE, null)
            ?.trim()
            ?.ifBlank { AssignmentFileNameFormatter.DEFAULT_TEMPLATE }
            ?: AssignmentFileNameFormatter.DEFAULT_TEMPLATE
        return AssignmentNamingProfile(
            studentId = prefs.getString(KEY_STUDENT_ID, null).orEmpty().trim(),
            studentName = prefs.getString(KEY_STUDENT_NAME, null).orEmpty().trim(),
            className = prefs.getString(KEY_CLASS_NAME, null).orEmpty().trim(),
            defaultTemplate = template,
            defaultExtension = AssignmentFileNameFormatter.sanitizeExtension(
                prefs.getString(KEY_DEFAULT_EXTENSION, null)
            )
        )
    }

    companion object {
        private const val PREFS_NAME = "signalbox_assignment_naming"
        private const val KEY_STUDENT_ID = "student_id"
        private const val KEY_STUDENT_NAME = "student_name"
        private const val KEY_CLASS_NAME = "class_name"
        private const val KEY_DEFAULT_TEMPLATE = "default_template"
        private const val KEY_DEFAULT_EXTENSION = "default_extension"
    }
}
