package com.bit.ui.screen.learn

import android.content.Context
import com.bit.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

class LearnRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _learnedIds = MutableStateFlow<Set<String>>(
        prefs.getStringSet(KEY_LEARNED, emptySet())?.toSet().orEmpty()
    )
    val learnedIds: StateFlow<Set<String>> = _learnedIds.asStateFlow()

    private val _savedIds = MutableStateFlow<Set<String>>(
        prefs.getStringSet(KEY_SAVED, emptySet())?.toSet().orEmpty()
    )
    val savedIds: StateFlow<Set<String>> = _savedIds.asStateFlow()

    suspend fun loadLessons(includeDrafts: Boolean = BuildConfig.DEBUG): List<LearnLesson> =
        withContext(Dispatchers.IO) {
            runCatching {
                val json = appContext.assets.open(ASSET_PATH).bufferedReader().use { it.readText() }
                LearnLessonParser.parseJson(json, includeDrafts = includeDrafts)
            }.getOrDefault(emptyList())
        }

    fun toggleLearned(lessonId: String): Boolean {
        val current = _learnedIds.value
        val nowLearned = !current.contains(lessonId)
        val updated = if (nowLearned) current + lessonId else current - lessonId
        _learnedIds.value = updated
        prefs.edit().putStringSet(KEY_LEARNED, updated).apply()
        return nowLearned
    }

    fun toggleSaved(lessonId: String): Boolean {
        val current = _savedIds.value
        val nowSaved = !current.contains(lessonId)
        val updated = if (nowSaved) current + lessonId else current - lessonId
        _savedIds.value = updated
        prefs.edit().putStringSet(KEY_SAVED, updated).apply()
        return nowSaved
    }

    companion object {
        private const val ASSET_PATH = "learn/lessons.json"
        private const val PREFS_NAME = "bit_learn_progress"
        private const val KEY_LEARNED = "learned_ids"
        private const val KEY_SAVED = "saved_ids"
    }
}
