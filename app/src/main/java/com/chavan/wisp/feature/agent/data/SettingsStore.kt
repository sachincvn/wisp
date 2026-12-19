package com.chavan.wisp.feature.agent.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.chavan.wisp.feature.agent.domain.AgentSettings
import com.chavan.wisp.feature.agent.domain.Limits
import com.chavan.wisp.feature.agent.domain.Price
import com.chavan.wisp.feature.agent.domain.Provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.LocalDate

private val Context.dataStore by preferencesDataStore("wisp")

data class Usage(val spentMicros: Long = 0, val tokens: Int = 0)

class SettingsStore(context: Context) {
    private val store = context.applicationContext.dataStore

    private object Keys {
        val provider = stringPreferencesKey("provider")
        val model = stringPreferencesKey("model")
        val baseUrl = stringPreferencesKey("base_url")
        val legacyKey = stringPreferencesKey("api_key_enc")
        val jev = booleanPreferencesKey("typesafe_enabled")
        val jevKey = stringPreferencesKey("typesafe_key_enc")
        fun key(s: AgentSettings) = stringPreferencesKey("key_" + s.credentialScope)
        val maxReply = intPreferencesKey("max_reply")
        val task = longPreferencesKey("task_micros")
        val day = longPreferencesKey("day_micros")
        val steps = intPreferencesKey("max_steps")
        val usedDate = stringPreferencesKey("used_date")
        val spentMicros = longPreferencesKey("spent_micros")
        val usedTokens = intPreferencesKey("used_tokens")
        fun price(model: String) = stringPreferencesKey("price_$model")
    }

    val settings: Flow<AgentSettings> = store.data.map { p ->
        val defaults = Limits()
        val provider = Provider.entries.firstOrNull { it.name == p[Keys.provider] } ?: Provider.ANTHROPIC
        val model = p[Keys.model].orEmpty()
        val endpoint = AgentSettings(provider = provider, baseUrl = p[Keys.baseUrl].orEmpty())
        endpoint.copy(
            model = model,
            jevEnabled = p[Keys.jev] ?: false,
            jevKey = p[Keys.jevKey]?.let(KeyVault::decrypt).orEmpty(),
            apiKey = (p[Keys.key(endpoint)] ?: p[Keys.legacyKey])?.let(KeyVault::decrypt).orEmpty(),
            customPrice = p[Keys.price(model.ifBlank { provider.defaultModel })]?.let(::parsePrice),
            limits = Limits(
                maxReplyTokens = p[Keys.maxReply] ?: defaults.maxReplyTokens,
                taskMicros = p[Keys.task] ?: defaults.taskMicros,
                dayMicros = p[Keys.day] ?: defaults.dayMicros,
                maxSteps = p[Keys.steps] ?: defaults.maxSteps,
            ),
        )
    }.flowOn(Dispatchers.Default)

    val today: Flow<Usage> = store.data.map { p ->
        if (p[Keys.usedDate] == LocalDate.now().toString()) Usage(p[Keys.spentMicros] ?: 0, p[Keys.usedTokens] ?: 0) else Usage()
    }

    /** A blank [newKey] keeps the stored key. */
    suspend fun save(settings: AgentSettings, newKey: String) {
        val encrypted = newKey.trim().takeIf { it.isNotEmpty() }?.let { withContext(Dispatchers.Default) { KeyVault.encrypt(it) } }
        store.edit { p ->
            // Bind the original encrypted key to the old endpoint before switching providers.
            p.remove(stringPreferencesKey("jev_key_enc"))
            p.remove(Keys.legacyKey)?.let { old ->
                val provider = Provider.entries.firstOrNull { it.name == p[Keys.provider] } ?: Provider.ANTHROPIC
                p[Keys.key(AgentSettings(provider = provider, baseUrl = p[Keys.baseUrl].orEmpty()))] = old
            }
            p[Keys.jev] = settings.jevEnabled
            p[Keys.provider] = settings.provider.name
            p[Keys.model] = settings.model.trim()
            p[Keys.baseUrl] = settings.baseUrl.trim()
            encrypted?.let { p[Keys.key(settings)] = it }
            settings.customPrice?.let { p[Keys.price(settings.effectiveModel)] = "${it.inputPerMillion},${it.outputPerMillion}" }
            p[Keys.maxReply] = settings.limits.maxReplyTokens
            p[Keys.task] = settings.limits.taskMicros
            p[Keys.day] = settings.limits.dayMicros
            p[Keys.steps] = settings.limits.maxSteps
        }
    }

    suspend fun setJevKey(key: String) {
        val encrypted = withContext(Dispatchers.Default) { KeyVault.encrypt(key.trim()) }
        store.edit {
            it[Keys.jevKey] = encrypted
            it[Keys.jev] = true
        }
    }

    suspend fun current(): AgentSettings = settings.first()

    suspend fun currentUsage(): Usage = today.first()

    suspend fun addUsage(micros: Long, tokens: Int) {
        val day = LocalDate.now().toString()
        store.edit { p ->
            val fresh = p[Keys.usedDate] != day
            p[Keys.usedDate] = day
            p[Keys.spentMicros] = (if (fresh) 0 else p[Keys.spentMicros] ?: 0) + micros
            p[Keys.usedTokens] = (if (fresh) 0 else p[Keys.usedTokens] ?: 0) + tokens
        }
    }

    private fun parsePrice(raw: String): Price? = raw.split(',').mapNotNull { it.toDoubleOrNull() }
        .takeIf { it.size == 2 }?.let { Price(it[0], it[1]) }
}
