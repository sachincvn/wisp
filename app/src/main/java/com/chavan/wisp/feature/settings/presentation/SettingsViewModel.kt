package com.chavan.wisp.feature.settings.presentation

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.chavan.wisp.feature.agent.data.SettingsStore
import com.chavan.wisp.feature.agent.data.Usage
import com.chavan.wisp.feature.agent.domain.AgentSettings
import com.chavan.wisp.feature.agent.domain.Limits
import com.chavan.wisp.feature.agent.service.WispService
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val store = SettingsStore(app)

    val settings: StateFlow<AgentSettings?> = store.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val today: StateFlow<Usage> = store.today.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Usage())

    val serviceOn: StateFlow<Boolean> = WispService.connected.map { it != null }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun update(newKey: String = "", change: (AgentSettings) -> AgentSettings = { it }) {
        val current = settings.value ?: return
        viewModelScope.launch { store.save(change(current), newKey) }
    }

    fun setJevKey(key: String) {
        if (key.isNotBlank()) viewModelScope.launch { store.setJevKey(key) }
    }

    fun updateLimits(change: (Limits) -> Limits) = update { it.copy(limits = sane(change(it.limits))) }

    private fun sane(l: Limits) = l.copy(
        maxReplyTokens = l.maxReplyTokens.coerceIn(256, 16_000),
        taskMicros = l.taskMicros.coerceAtLeast(MIN_MICROS),
        dayMicros = l.dayMicros.coerceAtLeast(l.taskMicros.coerceAtLeast(MIN_MICROS)),
        maxSteps = l.maxSteps.coerceIn(1, 100),
    )
}

private const val MIN_MICROS = 10_000L
