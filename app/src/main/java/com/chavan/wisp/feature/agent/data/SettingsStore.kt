package com.chavan.wisp.feature.agent.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.chavan.wisp.feature.agent.domain.AgentSettings
import com.chavan.wisp.feature.agent.domain.Limits
import com.chavan.wisp.feature.agent.domain.Provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.LocalDate

private val Context.dataStore by preferencesDataStore("wisp")

class SettingsStore(context: Context) {
    private val store = context.applicationContext.dataStore

    private object Keys {
        val provider = stringPreferencesKey("provider")
        val model = stringPreferencesKey("model")
        val baseUrl = stringPreferencesKey("base_url")
        val apiKey = stringPreferencesKey("api_key_enc")
        val maxReply = intPreferencesKey("max_reply")
        val task = intPreferencesKey("task_tokens")
        val day = intPreferencesKey("day_tokens")
        val steps = intPreferencesKey("max_steps")
        val usedDate = stringPreferencesKey("used_date")
        val usedTokens = intPreferencesKey("used_tokens")
    }

    val settings: Flow<AgentSettings> = store.data.map { p ->
        val defaults = Limits()
        AgentSettings(
            provider = Provider.entries.firstOrNull { it.name == p[Keys.provider] } ?: Provider.ANTHROPIC,
            model = p[Keys.model].orEmpty(),
            baseUrl = p[Keys.baseUrl].orEmpty(),
            apiKey = p[Keys.apiKey]?.let(KeyVault::decrypt).orEmpty(),
            limits = Limits(
                maxReplyTokens = p[Keys.maxReply] ?: defaults.maxReplyTokens,
                taskTokens = p[Keys.task] ?: defaults.taskTokens,
                dayTokens = p[Keys.day] ?: defaults.dayTokens,
                maxSteps = p[Keys.steps] ?: defaults.maxSteps,
            ),
        )
    }.flowOn(Dispatchers.Default)

    val usedToday: Flow<Int> = store.data.map { p ->
        if (p[Keys.usedDate] == LocalDate.now().toString()) p[Keys.usedTokens] ?: 0 else 0
    }

    /** A blank [newKey] keeps the stored key. */
    suspend fun save(settings: AgentSettings, newKey: String) {
        val encrypted = newKey.trim().takeIf { it.isNotEmpty() }?.let { withContext(Dispatchers.Default) { KeyVault.encrypt(it) } }
        store.edit { p ->
            p[Keys.provider] = settings.provider.name
            p[Keys.model] = settings.model.trim()
            p[Keys.baseUrl] = settings.baseUrl.trim()
            encrypted?.let { p[Keys.apiKey] = it }
            p[Keys.maxReply] = settings.limits.maxReplyTokens
            p[Keys.task] = settings.limits.taskTokens
            p[Keys.day] = settings.limits.dayTokens
            p[Keys.steps] = settings.limits.maxSteps
        }
    }

    suspend fun current(): AgentSettings = settings.first()

    suspend fun currentUsage(): Int = usedToday.first()

    suspend fun addUsage(tokens: Int) {
        val today = LocalDate.now().toString()
        store.edit { p ->
            val before = if (p[Keys.usedDate] == today) p[Keys.usedTokens] ?: 0 else 0
            p[Keys.usedDate] = today
            p[Keys.usedTokens] = before + tokens
        }
    }
}
