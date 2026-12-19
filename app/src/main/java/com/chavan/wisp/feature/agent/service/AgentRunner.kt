package com.chavan.wisp.feature.agent.service

import android.os.SystemClock
import android.util.Log
import com.chavan.wisp.feature.agent.data.LlmClient
import com.chavan.wisp.feature.agent.data.SettingsStore
import com.chavan.wisp.feature.agent.domain.Action
import com.chavan.wisp.feature.agent.domain.SYSTEM_PROMPT
import com.chavan.wisp.feature.agent.domain.checkBudget
import com.chavan.wisp.feature.agent.domain.describe
import com.chavan.wisp.feature.agent.domain.estimateTokens
import com.chavan.wisp.feature.agent.domain.isRisky
import com.chavan.wisp.feature.agent.domain.parseAction
import com.chavan.wisp.feature.agent.domain.turnMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface RunState {
    data object Idle : RunState
    data class Working(val step: Int, val status: String?) : RunState
    data class Confirm(val label: String, val answer: CompletableDeferred<Boolean>) : RunState
    data class Finished(val message: String) : RunState
    data class Failed(val reason: String) : RunState
    data object NotSetUp : RunState
    data object Stopped : RunState
}

class AgentRunner(
    private val service: WispService,
    private val store: SettingsStore,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<RunState>(RunState.Idle)
    val state: StateFlow<RunState> = _state
    private var job: Job? = null

    fun start(goal: String) {
        if (goal.isBlank() || job?.isActive == true) return
        job = scope.launch {
            _state.value = try {
                run(goal.trim())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "task failed", e)
                RunState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun stop() {
        job?.cancel()
        (_state.value as? RunState.Confirm)?.answer?.complete(false)
        _state.value = RunState.Stopped
    }

    fun reset() { if (job?.isActive != true) _state.value = RunState.Idle }

    private suspend fun run(goal: String): RunState {
        val settings = store.current()
        if (!settings.isReady) return RunState.NotSetUp
        val history = mutableListOf<String>()
        var taskUsed = 0
        var badReplies = 0
        var step = 0
        while (true) {
            _state.value = RunState.Working(step + 1, null)
            val t0 = SystemClock.uptimeMillis()
            service.settle()
            val screen = service.readScreen()
            val message = turnMessage(goal, history, screen)
            val t1 = SystemClock.uptimeMillis()

            checkBudget(settings.limits, step, taskUsed, store.currentUsage(), estimateTokens(SYSTEM_PROMPT, message))
                ?.let { return RunState.Failed(it) }

            val reply = LlmClient.complete(settings, SYSTEM_PROMPT, message)
            val t2 = SystemClock.uptimeMillis()
            taskUsed += reply.tokens
            store.addUsage(reply.tokens)
            step++

            val action = try {
                parseAction(reply.text).also { badReplies = 0 }
            } catch (e: IllegalArgumentException) {
                if (++badReplies >= 2) return RunState.Failed("the model's replies couldn't be read")
                history += "Your reply could not be used (${e.message}). Reply with one JSON object only."
                continue
            }
            if (action is Action.Done) {
                log(step, screen.elements.size, t1 - t0, t2 - t1, 0, reply.tokens, taskUsed, action)
                return RunState.Finished(action.message)
            }

            val label = when (action) {
                is Action.Tap -> screen.labelOf(action.id)
                is Action.LongPress -> screen.labelOf(action.id)
                else -> null
            }
            if (label != null && isRisky(label)) {
                val answer = CompletableDeferred<Boolean>()
                _state.value = RunState.Confirm(label, answer)
                if (!answer.await()) return RunState.Stopped
            }

            val described = action.describe(screen::labelOf)
            _state.value = RunState.Working(step, action.why ?: described)
            val error = service.perform(action)
            val t3 = SystemClock.uptimeMillis()
            log(step, screen.elements.size, t1 - t0, t2 - t1, t3 - t2, reply.tokens, taskUsed, action)
            history += "Step $step: $described" + (error?.let { " → FAILED: $it" } ?: " → done")
        }
    }

    private fun log(step: Int, elements: Int, readMs: Long, modelMs: Long, actMs: Long, tokens: Int, taskTokens: Int, action: Action) =
        Log.i(TAG, "step=$step elements=$elements read=${readMs}ms model=${modelMs}ms act=${actMs}ms tokens=$tokens task=$taskTokens action=${action.javaClass.simpleName}")

    private companion object { const val TAG = "WispAgent" }
}
