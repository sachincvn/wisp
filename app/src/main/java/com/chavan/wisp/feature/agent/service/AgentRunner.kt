package com.chavan.wisp.feature.agent.service

import android.os.SystemClock
import android.util.Log
import com.chavan.wisp.feature.agent.data.LlmClient
import com.chavan.wisp.feature.agent.data.searchRequest
import com.chavan.wisp.feature.agent.data.gateRequest
import com.chavan.wisp.feature.agent.data.LlmReply
import com.chavan.wisp.feature.agent.domain.decisionState
import com.chavan.wisp.feature.agent.domain.decisionTarget
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import com.chavan.wisp.feature.agent.domain.searchEvidence
import com.chavan.wisp.feature.agent.domain.pageEvidence
import com.chavan.wisp.feature.agent.domain.jevPrice
import com.chavan.wisp.feature.agent.data.SettingsStore
import com.chavan.wisp.feature.agent.data.TaskLog
import com.chavan.wisp.feature.agent.domain.StalledTaps
import com.chavan.wisp.feature.agent.domain.Outcome
import com.chavan.wisp.feature.agent.domain.TaskRecord
import com.chavan.wisp.feature.agent.domain.Action
import com.chavan.wisp.feature.agent.domain.ElementKind
import com.chavan.wisp.feature.agent.domain.SYSTEM_PROMPT
import com.chavan.wisp.feature.agent.domain.changeWaitMs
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
import com.chavan.wisp.feature.agent.domain.prepareBatch
import com.chavan.wisp.feature.agent.domain.verifiedReturn
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import com.chavan.wisp.feature.agent.domain.toMicros
import com.chavan.wisp.feature.agent.domain.usd
import com.chavan.wisp.feature.agent.domain.turnMessage
import com.chavan.wisp.feature.agent.domain.isFormSave
import com.chavan.wisp.feature.agent.domain.SaveStatus
import com.chavan.wisp.feature.agent.domain.Picture
import com.chavan.wisp.feature.agent.domain.boardTarget
import com.chavan.wisp.feature.agent.domain.FrameSample
import com.chavan.wisp.feature.agent.domain.visualGesture
import com.chavan.wisp.feature.agent.domain.visualAttempt
import com.chavan.wisp.feature.agent.domain.fitsPicture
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
    private var interruption = 0L
    private var dispatchEpoch = 0L
    private var observedRevision = 0L
    private var steps = 0
    private var saveAttempted = false
    private var sendAttempted = false
    private var taskTokens = 0
    private var taskMicros = 0L
    private var modelMs = 0L

    fun start(goal: String, plannerVerification: Boolean = false) {
        if (goal.isBlank()) return
        if (job?.isCompleted == false) {
            if (job?.isCancelled == true) replace(goal)
            return
        }
        job = scope.launch {
            steps = 0
            saveAttempted = false
            sendAttempted = false
            taskTokens = 0
            taskMicros = 0
            modelMs = 0
            val startedAt = System.currentTimeMillis()
            var end: RunState = RunState.Stopped
            try {
                end = run(goal.trim(), plannerVerification)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "task failed: ${e.javaClass.simpleName}")
                end = RunState.Failed(e.message ?: e.javaClass.simpleName)
            } finally {
                service.clearFields()
                Log.i(TAG, "end state=${end.javaClass.simpleName} steps=$steps model=${modelMs}ms total=${System.currentTimeMillis() - startedAt}ms cost=${usd(taskMicros)}")
                _pointer.value = null
                _state.value = end
                withContext(NonCancellable) { record(goal.trim(), end, startedAt) }
            }
        }
    }

    fun pause() {
        if (job?.isActive != true) return
        interruption++
        _pointer.value = null
        _paused.value = true
    }

    fun resume() { _paused.value = false }

    /** Stops the running task, if any, and starts [goal] once it has ended. */
    fun replace(goal: String) {
        if (goal.isBlank()) return
        val old = job
        stop()
        val request = interruption
        scope.launch {
            old?.join()
            if (request == interruption) start(goal)
        }
    }

    fun stop() {
        Log.i(TAG, "stop requested")
        interruption++
        _pointer.value = null
        job?.cancel()
        _paused.value = false
        (_state.value as? RunState.Confirm)?.answer?.complete(false)
        (_state.value as? RunState.Ask)?.answer?.complete(null)
        _state.value = RunState.Stopped
    }

    fun reset() { if (job?.isActive != true) _state.value = RunState.Idle }

    private suspend fun run(goal: String, plannerVerification: Boolean): RunState {
        service.resetTouchMode()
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
        var startPage: Screen? = null
        var navigationOnly = true
        var lastAction: Action? = instantCommand(goal)?.action
        var taskApp: String? = null
        var returns = 0
        var lastTarget: ScreenElement? = null
        val stalled = StalledTaps()
        val lookApps = mutableSetOf<String>()
        var priorFrame: FrameSample? = null
        var unchangedAttempt: String? = null
        while (true) {
            waitIfPaused()
            dispatchEpoch = interruption
            _state.value = RunState.Working(steps + 1, null)
            val t0 = SystemClock.uptimeMillis()
            val visualMove = priorFrame != null && lastAction?.visualGesture() == true && previous != null
            var screen = service.readScreen(previous, changeWaitMs(lastAction), visualMove)
            val finish = (lastAction as? Action.Back)?.finishOnReturn
            if (dispatchEpoch != interruption) continue
            if (startPage == null && screen.elements.isNotEmpty() && !needsLook(screen)) startPage = screen
            if (finish != null && navigationOnly && startPage != null && screen.app == startPage.app) {
                // Outgoing window labels can linger for the last frames of a navigation animation.
                while (!verifiedReturn(startPage, previous, screen) && screen.app == startPage.app &&
                    dispatchEpoch == interruption && SystemClock.uptimeMillis() - t0 < 1100) {
                    delay(140)
                    screen = service.readScreen(null, 0)
                }
                if (dispatchEpoch == interruption && verifiedReturn(startPage, previous, screen) && service.sameWindow()) {
                    Log.i(TAG, "verified return read=${SystemClock.uptimeMillis() - t0}ms")
                    return RunState.Finished(finish)
                }
            }
            if (dispatchEpoch != interruption) continue
            observedRevision = service.revision
            val changed = screen != previous
            if (stalled.shouldStop(lastAction, !changed, screen.app in lookApps || needsLook(screen))) {
                return RunState.Failed("Three taps on the same target produced no visible change.")
            }
            if (!visualMove && !changed && (lastAction is Action.Tap || lastAction is Action.LongPress)) {
                history[history.lastIndex] = history.last() + " (no visible change)"
                lastTarget?.let { service.preferTouchAt(it.centerX, it.centerY) }
                // Taps through accessibility don't reach this app (web games often listen for touches only): use real touches from now on.
                if (taskApp != null && service.touchApps.add(taskApp!!)) Log.i(TAG, "touch mode for $taskApp")
            }
            val before = previous
            previous = null
            val acted = lastAction
            lastAction = null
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
            if (visualMove && shot != null && before != null && screen.app == before.app && acted != null) {
                val changedPixels = shot.sample.changedFrom(requireNotNull(priorFrame))
                val attempt = visualAttempt(acted, before)
                if (!changedPixels && attempt != null) {
                    if (unchangedAttempt == attempt) return RunState.Failed("The same move twice made no visible change.")
                    unchangedAttempt = attempt
                    history += "No visible change after $attempt. Check the turn, piece selection and legal targets. Try a different approach."
                } else {
                    unchangedAttempt = null
                    history += "The image changed. Verify the piece or selection in the new image before continuing."
                }
                Log.i(TAG, "visual feedback changed=$changedPixels")
            } else if (acted !is Action.Wait && acted !is Action.Look) unchangedAttempt = null
            priorFrame = shot?.sample
            val t1 = SystemClock.uptimeMillis()

            val day = store.currentUsage().spentMicros
            if (dispatchEpoch != interruption) continue
            // Leave room for a planner turn if the verifier is uncertain.
            val decision = if (!plannerVerification && settings.useJev && steps + 1 < settings.limits.maxSteps && drift == Drift.NONE && shot == null)
                searchEvidence(settings, goal, acted, before, screen)?.let { searchRequest(it) }
                    ?: pageEvidence(goal, acted, before, screen)?.let { searchRequest(it, page = true) }
            else null
            val useJev = decision != null && checkBudget(settings.limits, jevPrice, steps, taskMicros, day,
                decision.toString().toByteArray().size + 128) == null
            var early: Acted? = null
            var t2 = t1
            val reply = if (useJev) {
                val result = LlmClient.decide(settings.jevKey, requireNotNull(decision))
                t2 = SystemClock.uptimeMillis()
                steps++
                charge(result, t2 - t1)
                result
            } else {
                val message = turnMessage(goal, history, screen, answers, driftNote, picture, shot?.sample)
                checkBudget(settings.limits, settings.price, steps, taskMicros, day,
                    estimateTokens(SYSTEM_PROMPT, message) + (picture?.let { imageTokens(it.width, it.height) } ?: 0))
                    ?.let { return RunState.Failed(it) }
                Log.i(TAG, "planner started")
                steps++
                coroutineScope {
                    val ready = CompletableDeferred<String?>()
                    val stream = async {
                        try {
                            LlmClient.complete(settings, SYSTEM_PROMPT, message, shot?.jpegBase64) { ready.complete(it) }
                        } finally { ready.complete(null) }
                    }
                    val first = ready.await()?.let { json ->
                        runCatching { prepareBatch(parseActions(json), screen).first() }.getOrNull()
                    }
                    // Start the first validated move while the same request drains its usage trailer.
                    // Confirmation, Jev and terminal replies wait until usage has been recorded.
                    val pending = if (first != null && first.fitsPicture(picture) && first !is Action.Done && first !is Action.Ask &&
                        (decisionTarget(first, screen) == null || boardTarget(goal, screen, first, picture)) && first !is Action.TapAt &&
                        first.targetId()?.let { isRisky(screen.labelOf(it)) || isFormSave(screen.labelOf(it)) } != true &&
                        dispatchEpoch == interruption) {
                        Log.i(TAG, "stream ready step=$steps elapsed=${SystemClock.uptimeMillis() - t1}ms")
                        async { act(first, screen, history) }
                    } else null
                    val result = stream.await()
                    t2 = SystemClock.uptimeMillis()
                    charge(result, t2 - t1, settings.price?.cost(result.inputTokens, result.outputTokens,
                        result.cacheWriteTokens, result.cacheReadTokens))
                    early = pending?.await()
                    result
                }
            }
            currentCoroutineContext().ensureActive()
            if (dispatchEpoch != interruption) continue

            if (reply.refused) return RunState.Failed("The model declined this request.")
            if (useJev) {
                Log.i(TAG, "step=$steps verifier=jev model=${t2 - t1}ms result=${reply.text}")
                if (reply.text == "verified" && service.stillCurrent(screen, observedRevision, textOnly = true)) {
                    return RunState.Finished(if (acted is Action.Tap) "The requested page is open." else "Search results are visible.")
                }
                // Read again and let the planner decide. The previous action is already consumed.
                continue
            }

            val actions = try {
                prepareBatch(parseActions(reply.text), screen).also { badReplies = 0 }
            } catch (e: IllegalArgumentException) {
                if (++badReplies >= 2) return RunState.Failed("the model's replies couldn't be read")
                history += "Your reply could not be used (${e.message}). Reply with one JSON object only."
                continue
            }
            val action = actions.first()
            if ((action is Action.Done || action is Action.Ask) && !service.stillCurrent(screen, observedRevision, textOnly = shot == null)) {
                Log.i(TAG, "discarded stale response")
                continue
            }
            if (action is Action.Done) {
                logStep(screen.elements.size, t1 - t0, t2 - t1, 0, reply.tokens, action)
                return RunState.Finished(action.message)
            }
            if (action is Action.Ask) {
                navigationOnly = false
                logStep(screen.elements.size, t1 - t0, t2 - t1, 0, reply.tokens, action)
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
                if (!next.fitsPicture(picture)) {
                    history += "Invalid coordinates. Request look if no screenshot is attached and use points inside it."
                    break
                }
                val id = next.targetId()
                if (next !is Action.Back && next !is Action.Wait &&
                    !(next is Action.Tap && screen.elements.any { it.id == next.id && it.kind != ElementKind.CHECK && !isRisky(it.label) })
                ) navigationOnly = false
                if (done > 0) {
                    service.settleBatch()
                    if (dispatchEpoch != interruption || !service.sameWindow()) break
                }
                var confirm = next is Action.Type && next.submit && !screen.labelOf(next.id).contains("search", true)
                val saveLabel = when (next) {
                    is Action.Tap -> screen.labelOf(next.id)
                    is Action.TapAt -> service.toScreen(next.x, next.y).let { screen.nearest(it.first, it.second)?.label }
                    else -> null
                }
                val saving = isFormSave(saveLabel) && (service.hasFields() || saveAttempted)
                if (saving && saveAttempted) return RunState.Failed("Already tried saving. Check the record before trying again.")
                if (saving && !service.fieldsVerified()) {
                    history += "Save blocked: at least one typed value is missing or unreadable. Check the fields and fix the missing value first."
                    Log.i(TAG, "save blocked: field mismatch")
                    break
                }
                val plainSave = saving && next is Action.Tap && saveLabel?.startsWith("save", true) == true &&
                    screen.elements.none { it.kind != ElementKind.EDIT && isRisky(it.label) }
                val ambiguous = if (plainSave) null else decisionTarget(next, screen)
                val boardTap = boardTarget(goal, screen, next, picture)
                val priorCell = lastTarget
                if (done > 0 && boardTap) {
                    // Only continue a two-cell move when selection is visible at the first cell.
                    val prior = lastAction ?: break
                    if (done != 1 || shot == null || priorCell == null || !boardTarget(goal, screen, prior, picture)) break
                    val check = service.screenshot() ?: break
                    if (dispatchEpoch != interruption || check.scale != shot.scale || check.height != shot.height ||
                        !service.sameWindow() || !service.targetStillMatches(priorCell)) break
                    val x = (priorCell.centerX * shot.scale * shot.sample.width / shot.width).toInt()
                    val y = (priorCell.centerY * shot.scale * shot.sample.height / shot.height).toInt()
                    if (!check.sample.changedFrom(shot.sample, x to y)) break
                    Log.i(TAG, "grid selection changed")
                } else if (!boardTap && settings.useJev && (done > 0 || ambiguous != null)) {
                    val live = if (done > 0) service.batchSnapshot() else screen
                    if (live.app != screen.app || (id != null && live.labelOf(id) != screen.labelOf(id))) break
                    val prior = if (done > 0) lastAction else null
                    val gate = gateRequest(decisionState(goal, prior, next, live), done > 0, ambiguous != null)
                    val spent = store.currentUsage().spentMicros
                    if (dispatchEpoch != interruption) break
                    checkBudget(settings.limits, jevPrice, steps, taskMicros, spent, gate.toString().toByteArray().size + 128)
                        ?.let { return RunState.Failed(it) }
                    val start = SystemClock.uptimeMillis()
                    val result = LlmClient.decide(settings.jevKey, gate)
                    steps++
                    charge(result, SystemClock.uptimeMillis() - start)
                    Log.i(TAG, "step=$steps gate=jev elapsed=${SystemClock.uptimeMillis() - start}ms result=${result.text}")
                    if (dispatchEpoch != interruption) break
                    if (result.text == "replan") {
                        history += "Batch paused: check whether the previous action worked before continuing."
                        break
                    }
                    confirm = confirm || result.text != "continue"
                }
                val performed = early?.takeIf { done == 0 } ?: act(next, screen, history, confirm, saving)
                when (performed) {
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
                if (saving) break
                if (done < actions.size && waitIfPaused()) break
            }
            if (done > 1) Log.i(TAG, "batch ran $done of ${actions.size}")
        }
    }

    private suspend fun charge(reply: LlmReply, elapsed: Long, fallbackCost: Double? = null) {
        modelMs += elapsed
        val micros = requireNotNull(reply.reportedCostUsd ?: fallbackCost).toMicros()
        taskTokens += reply.tokens
        taskMicros += micros
        withContext(NonCancellable) { store.addUsage(micros, reply.tokens) }
        currentCoroutineContext().ensureActive()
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
    private suspend fun act(action: Action, screen: Screen, history: MutableList<String>, confirm: Boolean = false, saving: Boolean = false): Acted {
        if (dispatchEpoch != interruption) return Acted.RELOOK
        val label = when (action) {
            is Action.Tap -> screen.labelOf(action.id)
            is Action.LongPress -> screen.labelOf(action.id)
            is Action.Type -> if (action.submit) screen.labelOf(action.id) else null
            // A tap by position can still hit "Send" or "Resign": check the element under it.
            is Action.TapAt -> service.toScreen(action.x, action.y).let { (x, y) -> screen.nearest(x, y)?.label }
            else -> null
        }
        val requiresApproval = confirm || label != null && isRisky(label)
        val sending = requiresApproval && (action is Action.Type || label?.contains("send", true) == true)
        if (sending && sendAttempted) throw IllegalStateException("Already tried sending. Check the chat before retrying.")
        val approvedSnapshot = if (requiresApproval) service.batchSnapshot() else null
        if (requiresApproval) {
            val answer = CompletableDeferred<Boolean>()
            _pointer.value = null
            _state.value = RunState.Confirm(label?.takeIf { it.isNotBlank() } ?: decisionTarget(action, screen)?.takeIf { it.isNotBlank() } ?: "this control", answer)
            if (!answer.await()) return Acted.STOP
            Log.i(TAG, "approval received")
        }
        val described = action.describe { id -> screen.labelOf(id).ifBlank { "#$id" } }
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
        currentCoroutineContext().ensureActive()
        if (dispatchEpoch != interruption) { _pointer.value = null; return Acted.RELOOK }
        if (approvedSnapshot != null) {
            if (!service.restoreApprovedTarget(approvedSnapshot, target)) {
                throw IllegalStateException("The window, draft or target changed after approval. Nothing was tapped.")
            }
            if (dispatchEpoch != interruption) return Acted.STOP
        }
        val bound = action.targetId() != null || action is Action.TapAt || action is Action.Drag ||
            action is Action.Scroll || action is Action.Back || action is Action.Home
        if (bound && (!service.sameWindow() ||
                (action.targetId() == null && !service.stillCurrent(screen, observedRevision,
                    navigation = action is Action.Back && !needsLook(screen))))) {
            _pointer.value = null
            if (requiresApproval) throw IllegalStateException("The window changed after approval. Nothing was tapped.")
            history += "Step $steps: skipped because the screen changed. Check the current screen."
            return Acted.RELOOK
        }
        if (action.targetId() != null && (target == null || !service.targetStillMatches(target))) {
            _pointer.value = null
            if (requiresApproval) throw IllegalStateException("The target changed after approval. Nothing was tapped.")
            history += "Step $steps: skipped $described because the target changed. Check the new screen."
            return Acted.RELOOK
        }
        if (saving && !service.fieldsVerified()) {
            history += "Save blocked: the fields changed. Recheck them."
            return Acted.RELOOK
        }
        val formBefore = if (saving) service.batchSnapshot() else null
        val t = SystemClock.uptimeMillis()
        if (saving) saveAttempted = true
        if (sending) sendAttempted = true
        val error = service.perform(action)
        if (formBefore != null) {
            val result = service.observeSave(formBefore)
            Log.i(TAG, "form save=$result")
            when (result) {
                SaveStatus.SAVED -> {
                    history += "The app explicitly confirmed saving. Do not submit this record again."
                    service.clearFields()
                }
                SaveStatus.INVALID -> throw IllegalStateException("The form reported a validation error. Check the fields. I did not retry Save.")
                SaveStatus.UNKNOWN -> throw IllegalStateException("I could not verify that the record was saved. Check the app before retrying.")
            }
        }
        if (requiresApproval && error != null) throw IllegalStateException("Could not verify the approved action. Check the app before retrying.")
        logStep(screen.elements.size, 0, 0, SystemClock.uptimeMillis() - t, 0, action)
        history += "Step $steps: $described" + (action.why?.let { " ($it)" } ?: "") + (error?.let { " → FAILED: $it" } ?: " → done")
        return if (error == null) Acted.OK else Acted.FAILED
    }

    private suspend fun waitIfPaused(): Boolean {
        if (!_paused.value) return false
        _paused.first { !it }
        return true
    }

    private fun logStep(elements: Int, readMs: Long, modelMs: Long, actMs: Long, tokens: Int, action: Action) =
        Log.i(TAG, "step=$steps elements=$elements read=${readMs}ms model=${modelMs}ms act=${actMs}ms tokens=$tokens task=$taskTokens cost=${usd(taskMicros)} action=${action.javaClass.simpleName}")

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
