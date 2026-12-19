package com.chavan.wisp.feature.setup.presentation

import android.app.Application
import android.content.ComponentName
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.chavan.wisp.feature.agent.data.SettingsStore
import com.chavan.wisp.feature.agent.domain.AgentSettings
import com.chavan.wisp.feature.agent.domain.Limits
import com.chavan.wisp.feature.agent.service.WispService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SetupViewModel(app: Application) : AndroidViewModel(app) {
    private val store = SettingsStore(app)

    val settings: StateFlow<AgentSettings?> = store.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val usedToday: StateFlow<Int> = store.usedToday.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _serviceOn = MutableStateFlow(false)
    val serviceOn: StateFlow<Boolean> = _serviceOn.asStateFlow()

    fun update(newKey: String = "", change: (AgentSettings) -> AgentSettings = { it }) {
        val current = settings.value ?: return
        viewModelScope.launch { store.save(change(current), newKey) }
    }

    fun updateLimits(change: (Limits) -> Limits) = update { it.copy(limits = sane(change(it.limits))) }

    fun recheckService() {
        val app = getApplication<Application>()
        val me = ComponentName(app, WispService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        _serviceOn.value = enabled.split(':').any { it.equals(me, ignoreCase = true) }
    }

    private fun sane(l: Limits) = l.copy(
        maxReplyTokens = l.maxReplyTokens.coerceIn(256, 16_000),
        taskTokens = l.taskTokens.coerceAtLeast(2_000),
        dayTokens = l.dayTokens.coerceAtLeast(l.taskTokens.coerceAtLeast(2_000)),
        maxSteps = l.maxSteps.coerceIn(1, 100),
    )
}
