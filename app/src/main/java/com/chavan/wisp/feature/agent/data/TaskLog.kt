package com.chavan.wisp.feature.agent.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.chavan.wisp.feature.agent.domain.MAX_RECORDS
import com.chavan.wisp.feature.agent.domain.TaskRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

private val Context.taskStore by preferencesDataStore("tasks")

class TaskLog(context: Context) {
    private val store = context.applicationContext.taskStore
    private val key = stringPreferencesKey("records")
    private val json = Json { ignoreUnknownKeys = true }

    val records: Flow<List<TaskRecord>> = store.data
        .map { p -> p[key]?.let { runCatching { json.decodeFromString<List<TaskRecord>>(it) }.getOrNull() }.orEmpty() }
        .flowOn(Dispatchers.Default)

    suspend fun add(record: TaskRecord) {
        store.edit { p ->
            val old = p[key]?.let { runCatching { json.decodeFromString<List<TaskRecord>>(it) }.getOrNull() }.orEmpty()
            p[key] = json.encodeToString((listOf(record) + old).take(MAX_RECORDS))
        }
    }

    suspend fun clear() {
        store.edit { it.remove(key) }
    }
}
