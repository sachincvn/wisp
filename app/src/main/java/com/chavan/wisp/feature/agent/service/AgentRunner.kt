package com.chavan.wisp.feature.agent.service

import android.os.SystemClock
import android.util.Log
import com.chavan.wisp.feature.agent.data.LlmClient
import com.chavan.wisp.feature.agent.data.SettingsStore
import com.chavan.wisp.feature.agent.data.TaskLog
import com.chavan.wisp.feature.agent.domain.Outcome
import com.chavan.wisp.feature.agent.domain.TaskRecord
import com.chavan.wisp.feature.agent.domain.Action
import com.chavan.wisp.feature.agent.domain.SYSTEM_PROMPT
import com.chavan.wisp.feature.agent.domain.checkBudget
import com.chavan.wisp.feature.agent.domain.describe
import com.chavan.wisp.feature.agent.domain.estimateTokens
import com.chavan.wisp.feature.agent.domain.isRisky
import com.chavan.wisp.feature.agent.domain.Drift
import com.chavan.wisp.feature.agent.domain.MAX_RETURNS
import com.chavan.wisp.feature.agent.domain.drift
import com.chavan.wisp.feature.agent.domain.instantCommand
import com.chavan.wisp.feature.agent.domain.Screen
import com.chavan.wisp.feature.agent.domain.ScreenElement
import com.chavan.wisp.feature.agent.domain.parseActions
import com.chavan.wisp.feature.agent.domain.toMicros
import com.chavan.wisp.feature.agent.domain.usd
import com.chavan.wisp.feature.agent.domain.turnMessage
import com.chavan.wisp.feature.agent.domain.Picture
import com.chavan.wisp.feature.agent.domain.imageTokens
import com.chavan.wisp.feature.agent.domain.needsLook
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface RunState {
    data object Idle : RunState
    data class Working(val step: Int, val status: String?) : RunState
    data class Confirm(val label: String, val answer: CompletableDeferred<Boolean>) : RunState
    data class Ask(val question: String, val options: List<String>, val answer: CompletableDeferred<String?>) : RunState
    data class Finished(val message: String) : RunState
    data class Failed(val reason: String) : RunState
    data object NotSetUp : RunState
    data object Stopped : RunState
}

class AgentRunner(
    private val service: WispService,
    private val store: SettingsStore,
    private val log: TaskLog,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<RunState>(RunState.Idle)
    private val _pointer = MutableStateFlow<Pointer?>(null)
    val pointer: StateFlow<Pointer?> = _pointer
    val state: StateFlow<RunState> = _state
    private val _paused = MutableStateFlow(false)
    /** Paused while the user has the panel open mid-task: it covers part of the screen, so no taps happen under it. */
    val paused: StateFlow<Boolean> = _paused
    private var job: Job? = null
    private var steps = 0
    private var taskTokens = 0
    private var taskMicros = 0L
    private var modelMs = 0L

    fun start(goal: String) {
        if (goal.isBlank() || job?.isActive == true) return
        job = scope.launch {
            steps = 0
            taskTokens = 0
            taskMicros = 0
            modelMs = 0
            val startedAt = System.currentTimeMillis()
            var end: RunState = RunState.Stopped
            try {
                end = run(goal.trim())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "task failed", e)
                end = RunState.Failed(e.message ?: e.javaClass.simpleName)
            } finally {
                Log.i(TAG, "end state=${end.javaClass.simpleName} steps=$steps model=${modelMs}ms total=${System.currentTimeMillis() - startedAt}ms cost=${usd(taskMicros)} detail=${(end as? RunState.Finished)?.message ?: (end as? RunState.Failed)?.reason ?: ""}")
                _pointer.value = null
                _state.value = end
                withContext(NonCancellable) { record(goal.trim(), end, startedAt) }
            }
        }
    }

    fun pause() { if (job?.isActive == true) _paused.value = true }

    fun resume() { _paused.value = false }

    /** Stops the running task, if any, and starts [goal] once it has ended. */
    fun replace(goal: String) {
        if (goal.isBlank()) return
        val old = job
        stop()
        scope.launch {
            old?.join()
            start(goal)
        }
    }

    fun stop() {
        _paused.value = false
        job?.cancel()
        (_state.value as? RunState.Confirm)?.answer?.complete(false)
        (_state.value as? RunState.Ask)?.answer?.complete(null)
        _state.value = RunState.Stopped
    }

    fun reset() { if (job?.isActive != true) _state.value = RunState.Idle }

    private suspend fun run(goal: String): RunState {
        val history = mutableListOf<String>()
        val answers = mutableListOf<String>()
        instantCommand(goal)?.let { instant ->
            val described = when (val a = instant.action) {
                is Action.OpenApp -> "Opening ${a.name.replaceFirstChar(Char::uppercase)}"
                else -> a.describe { "#$it" }
            }
            _state.value = RunState.Working(1, described)
            _pointer.value = Pointer(null, null, described, press = false)
            val t0 = SystemClock.uptimeMillis()
            val error = service.perform(instant.action)
            steps++
            Log.i(TAG, "step=$steps instant act=${SystemClock.uptimeMillis() - t0}ms action=${instant.action.javaClass.simpleName} error=$error")
            if (error == null && instant.rest == null) return RunState.Finished(described)
            history += "Step $steps: $described" + (error?.let { " → FAILED: $it" } ?: " → done (the app is opening)")
        }
        val settings = store.current()
        if (!settings.isReady) return RunState.NotSetUp
        var badReplies = 0
        var previous: Screen? = null
        var lastAction: Action? = instantCommand(goal)?.action
        var taskApp: String? = null
        var returns = 0
        var lastTarget: ScreenElement? = null
        val lookApps = mutableSetOf<String>()
        while (true) {
            waitIfPaused()
            _state.value = RunState.Working(steps + 1, null)
            val t0 = SystemClock.uptimeMillis()
            val changed = service.settle(previous, changeMs = if (lastAction is Action.Wait) 3_000 else 1_000)
            if (!changed && (lastAction is Action.Tap || lastAction is Action.LongPress)) {
                history[history.lastIndex] = history.last() + " (no visible change)"
                lastTarget?.let { service.preferTouchAt(it.centerX, it.centerY) }
                // Taps through accessibility don't reach this app (web games often listen for touches only): use real touches from now on.
                if (taskApp != null && service.touchApps.add(taskApp!!)) Log.i(TAG, "touch mode for $taskApp")
            }
            previous = null
            val acted = lastAction
            lastAction = null
            val screen = service.readScreen()
            val drift = drift(taskApp, screen.app, acted, service.detourApps())
            if (drift == Drift.RETURN && returns < MAX_RETURNS && service.bringBack(taskApp!!)) {
                returns++
                Log.i(TAG, "drift: ${screen.app} came up, brought back $taskApp")
                _pointer.value = Pointer(null, null, "Going back to the task", press = false)
                history += "Another screen came up by itself; went back to the app you were using"
                continue
            }
            if (drift == Drift.NONE && screen.elements.isNotEmpty()) taskApp = screen.app
            val driftNote = if (drift == Drift.HINT) "You were working in $taskApp, but ${screen.app} is now in front and you didn't open it. " +
                "If it isn't part of the goal, use open_app to go back; otherwise carry on here." else null
            if (drift == Drift.HINT) taskApp = screen.app // the model decides from here; don't nag every turn
            // Boards, canvases and maps are mostly unlabelled buttons: send a picture so the model can see them.
            // Once an app needed a picture this task, keep sending one there: games and drawings keep changing.
            // Picture screens are games, canvases and maps; their taps need real touches (an accessibility click only focuses).
            if (needsLook(screen) || acted is Action.Look) { lookApps += screen.app; service.touchApps += screen.app }
            val shot = if (screen.app in lookApps && screen.app != WispService.OWN_APP) service.screenshot() else null
            val picture = shot?.let { Picture(it.width, it.height, it.scale) }
            val message = turnMessage(goal, history, screen, answers, driftNote, picture)
            val t1 = SystemClock.uptimeMillis()

            checkBudget(settings.limits, settings.price, steps, taskMicros, store.currentUsage().spentMicros, estimateTokens(SYSTEM_PROMPT, message) + (picture?.let { imageTokens(it.width, it.height) } ?: 0))
                ?.let { return RunState.Failed(it) }

            val reply = LlmClient.complete(settings, SYSTEM_PROMPT, message, shot?.jpegBase64)
            val t2 = SystemClock.uptimeMillis()
            modelMs += t2 - t1
            Log.i(TAG, "usage in=${reply.inputTokens} out=${reply.outputTokens} cacheWrite=${reply.cacheWriteTokens} cacheRead=${reply.cacheReadTokens}")
            val micros = (reply.reportedCostUsd ?: settings.price?.cost(reply.inputTokens, reply.outputTokens, reply.cacheWriteTokens, reply.cacheReadTokens) ?: 0.0).toMicros()
            taskTokens += reply.tokens
            taskMicros += micros
            store.addUsage(micros, reply.tokens)
            steps++

            val actions = try {
                parseActions(reply.text).also { badReplies = 0 }
            } catch (e: IllegalArgumentException) {
                if (++badReplies >= 2) return RunState.Failed("the model's replies couldn't be read")
                history += "Your reply could not be used (${e.message}). Reply with one JSON object only."
                continue
            }
            val action = actions.first()
            if (action is Action.Done) {
                logStep(screen.elements.size, t1 - t0, t2 - t1, 0, reply.tokens, action, screen.app)
                return RunState.Finished(action.message)
            }
            if (action is Action.Ask) {
                logStep(screen.elements.size, t1 - t0, t2 - t1, 0, reply.tokens, action, screen.app)
                _pointer.value = null
                val answer = CompletableDeferred<String?>()
                _state.value = RunState.Ask(action.question, action.options, answer)
                val said = answer.await() ?: return RunState.Stopped
                answers += "${action.question} → ${said.trim()}"
                history += "Step $steps: asked the owner \"${action.question}\" → \"${said.trim()}\""
                continue
            }

            Log.i(TAG, "step=$steps elements=${screen.elements.size} read=${t1 - t0}ms model=${t2 - t1}ms tokens=${reply.tokens} task=$taskTokens cost=${usd(taskMicros)} actions=${actions.size} shot=${shot?.let { "${it.width}x${it.height}" } ?: "no"}")
            var done = 0
            for (next in actions) {
                val id = next.targetId()
                if (done > 0) {
                    // Same screen as the read, so give it a moment to react, then check the element is still there.
                    service.settle(null, quietMs = 150, changeMs = 0, maxMs = 600)
                    if (id != null && !service.stillThere(id)) {
                        history += "Step $steps: stopped before ${next.describe(screen::labelOf)}: the screen changed"
                        break
                    }
                }
                when (act(next, screen, done, history)) {
                    Acted.STOP -> return RunState.Stopped
                    Acted.RELOOK -> break
                    Acted.FAILED -> break
                    Acted.OK -> {
                        previous = screen
                        lastAction = next
                        lastTarget = id?.let { t -> screen.elements.firstOrNull { it.id == t } }
                    }
                }
                done++
                if (done < actions.size && waitIfPaused()) break
            }
            if (done > 1) Log.i(TAG, "batch ran $done of ${actions.size}")
        }
    }

    private enum class Acted { OK, FAILED, RELOOK, STOP }

    private fun Action.targetId(): Int? = when (this) {
        is Action.Tap -> id
        is Action.LongPress -> id
        is Action.Type -> id
        is Action.Scroll -> id
        else -> null
    }

    /** Runs one action the model chose for [screen]: risky check, pointer glide, perform, history. */
    private suspend fun act(action: Action, screen: Screen, index: Int, history: MutableList<String>): Acted {
        val label = when (action) {
            is Action.Tap -> screen.labelOf(action.id)
            is Action.LongPress -> screen.labelOf(action.id)
            // A tap by position can still hit "Send" or "Resign": check the element under it.
            is Action.TapAt -> service.toScreen(action.x, action.y).let { (x, y) -> screen.nearest(x, y)?.label }
            else -> null
        }
        if (label != null && isRisky(label)) {
            val answer = CompletableDeferred<Boolean>()
            _pointer.value = null
            _state.value = RunState.Confirm(label, answer)
            if (!answer.await()) return Acted.STOP
        }
        val described = action.describe(screen::labelOf)
        val note = action.why ?: described
        _state.value = RunState.Working(steps, note)
        val target = action.targetId()?.let { id -> screen.elements.firstOrNull { it.id == id } }
        val point = when (action) {
            is Action.TapAt -> service.toScreen(action.x, action.y)
            is Action.Drag -> action.points.first().let { (x, y) -> service.toScreen(x, y) }
            else -> target?.let { it.centerX to it.centerY }
        }
        _pointer.value = Pointer(point?.first, point?.second, note, press = point != null)
        if (point != null) delay(GLIDE_MS.toLong()) // let the arrow arrive so the user sees what is about to be pressed
        // The user may have changed things while paused: look at the screen again instead of acting on a stale one.
        if (waitIfPaused()) { _pointer.value = null; return Acted.RELOOK }
        val t = SystemClock.uptimeMillis()
        val error = service.perform(action)
        logStep(screen.elements.size, 0, 0, SystemClock.uptimeMillis() - t, 0, action, "${screen.app} | ${if (index > 0) "batch ${index + 1}: " else ""}$described${error?.let { " FAILED $it" } ?: ""}")
        history += "Step $steps: $described" + (action.why?.let { " ($it)" } ?: "") + (error?.let { " → FAILED: $it" } ?: " → done")
        return if (error == null) Acted.OK else Acted.FAILED
    }

    private suspend fun waitIfPaused(): Boolean {
        if (!_paused.value) return false
        _paused.first { !it }
        return true
    }

    private fun logStep(elements: Int, readMs: Long, modelMs: Long, actMs: Long, tokens: Int, action: Action, what: String) =
        Log.i(TAG, "step=$steps elements=$elements read=${readMs}ms model=${modelMs}ms act=${actMs}ms tokens=$tokens task=$taskTokens cost=${usd(taskMicros)} action=${action.javaClass.simpleName} what=$what")

    private suspend fun record(goal: String, end: RunState, startedAt: Long) {
        val (outcome, message) = when (end) {
            is RunState.Finished -> Outcome.DONE to end.message
            is RunState.Failed -> Outcome.FAILED to end.reason
            RunState.Stopped -> Outcome.STOPPED to ""
            else -> return
        }
        log.add(TaskRecord(startedAt, goal, outcome, message, steps, taskTokens, taskMicros, System.currentTimeMillis() - startedAt, modelMs))
    }

    private companion object { const val TAG = "WispAgent" }
}
