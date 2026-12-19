package com.chavan.wisp.feature.home.presentation

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.chavan.wisp.feature.agent.data.SettingsStore
import com.chavan.wisp.feature.agent.data.TaskLog
import com.chavan.wisp.feature.agent.domain.TaskRecord
import com.chavan.wisp.feature.agent.service.RunState
import com.chavan.wisp.feature.agent.service.WispService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class HomeState(
    val serviceOn: Boolean = false,
    val ready: Boolean = false,
    val run: RunState = RunState.Idle,
    val recent: List<TaskRecord> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(app: Application) : AndroidViewModel(app) {
    val state: StateFlow<HomeState?> = combine(
        WispService.connected,
        WispService.connected.flatMapLatest { it?.state ?: flowOf(RunState.Idle) },
        SettingsStore(app).settings.map { it.isReady },
        TaskLog(app).records.map { it.take(3) },
    ) { runner, run, ready, recent -> HomeState(runner != null, ready, run, recent) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Starts the task on the live service; false when the service is off. */
    fun start(goal: String): Boolean {
        val runner = WispService.connected.value ?: return false
        runner.start(goal)
        return true
    }

    fun stop() = WispService.connected.value?.stop()
}
