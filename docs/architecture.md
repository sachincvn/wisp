# Wisp: architecture

Single `:app` module, Kotlin + Jetpack Compose, the same toolchain as ReadFirst (AGP 9.5 with built-in Kotlin, Gradle 9.6, JDK 25, compileSdk/targetSdk 37, minSdk 26). Package layout follows ReadFirst's `docs/architecture.md`: `core/` for shared code, `feature/<name>/{presentation,domain,data}` per feature, and domain is plain Kotlin.

## Folder structure (`app/src/main/java/com/chavan/wisp/`)
```
MainActivity.kt                 hosts WispNavHost
navigation/WispNavHost.kt       type-safe routes (Home, Activity, Settings) + M3 bottom NavigationBar
core/designsystem/theme/        Theme, Color (one brand palette + Wallpaper), Type, Spacing: copied from ReadFirst
core/designsystem/component/    GroupedSection, SettingsRow, IconTile, WispSheet, ScreenHeader, EmptyState, PrimaryButton
feature/agent/
  domain/                       pure Kotlin, unit-tested
    AgentSettings.kt            Provider (OpenAI, Anthropic, Gemini, OpenRouter, Custom), caps, defaults
    Action.kt                   Action sealed class + parseAction(JSON) + isRisky(label)
    Screen.kt                   ScreenElement + formatScreen() (what the model sees)
    Prompt.kt                   SYSTEM_PROMPT + turnMessage(goal, history, screen)
    Pricing.kt                  Price per 1M in/out tokens, built-in Anthropic prices, micro-dollar helpers
    Budget.kt                   checkBudget(): $ per task, $ per day, step caps
    TaskRecord.kt               one finished task (goal, outcome, steps, tokens, cost, time)
  data/
    KeyVault.kt                 AES-GCM with an Android Keystore key; the API key is stored encrypted
    SettingsStore.kt            DataStore: provider, model, base URL, caps, per-model price, encrypted key, today's spend
    TaskLog.kt                  DataStore: the last 100 TaskRecords
    LlmClient.kt                one HTTP call per turn (HttpURLConnection): OpenAI-compatible or Anthropic
  service/                      
    WispService.kt              the AccessibilityService: reads the screen, performs actions, owns the overlay
    AgentRunner.kt              the loop: screen → model → action → settle → repeat; caps and Stop
    Overlay.kt                  three TYPE_ACCESSIBILITY_OVERLAY windows: draggable bubble; full-width floating panel (own window, focusable only while up, Back minimises, drag the header to move); full-screen untouchable cursor
    Cursor.kt                   arrow that glides to the target, presses it (dip + ring) and shows a tag with the step
feature/home/presentation/      HomeScreen (ask box, live status, examples, recent), StatusCard, HomeViewModel
feature/activity/presentation/  ActivityScreen (task history, detail sheet, clear), TaskRows
feature/settings/presentation/  SettingsScreen (Access, Model, Limits, About; rows open sheets) + SettingsViewModel
```

## The loop (AgentRunner)
```
user types goal ─▶ runner.start(goal)
  repeat (≤ maxSteps):
    wait for adaptive quiet (120–220 ms) and a changed screen within the time limits below
    elements = service.readScreen()            // numbered, own overlay excluded
    checkBudget(estimate) ── over cap? ─▶ stop with message
    reply = LlmClient.complete(SYSTEM_PROMPT, turnMessage(goal, last 8 steps, elements))
    add reply.usage to task + day totals
    actions = parseActions(reply.text) ── bad JSON? ─▶ one retry note in history, then stop
    done? ─▶ show the message, stop · ask? ─▶ wait for the owner's answer
    for each action (1–3):
      later ones: wait ≤ 0.6 s for quiet
      risky tap? ─▶ panel asks Allow / Stop
      after the cursor glide, refresh any target by id and re-read if it changed
      service.perform(action) ─▶ record "step N: <action> → ok/failed"
```
For full reads, each external accessibility event sets a quiet deadline of 120 ms for content, 180 ms for scroll or 220 ms for window changes. Later events can extend this deadline but never shorten it. Between batched actions Wisp allows 80 ms for events to arrive and follows the same quiet deadlines for up to 600 ms.

The service uses the same tree and node map for settling and planning. After an action it allows 1 s for a change (3 s for `wait`), with up to 1.5 s extra for noisy screens. Initial reads and `look` only wait for quiet (up to 2.5 s). Blank windows get up to 1.5 s more for content. The app package counts as part of screen identity.
Before acting on an element id, Wisp refreshes the node and checks visibility, kind, label, centre and checked state. Focus alone can change between tapping and typing. A mismatch skips the action and remaining batch, then replans. Coordinate gestures have no node id and don't get this refresh.

Each turn is one stateless user message, so cost per step stays flat.

## Action protocol (model → app)
The model replies with one JSON object: one action, or `{"actions":[…]}` with up to 3 on the current screen (`done`/`ask` alone; `open_app`/`back`/`home`/`wait` only last).
| JSON | Does |
|---|---|
| `{"action":"tap","id":7}` | click element 7 (nearest clickable ancestor, else a tap gesture at its centre) |
| `{"action":"long_press","id":7}` | long-click element 7 |
| `{"action":"type","id":3,"text":"hello","submit":true}` | set the text of editable element 3; `submit` then presses the keyboard's search/enter (Android 11+) |
| `{"action":"scroll","id":5,"direction":"down"}` | scroll element 5 (`id` optional: whole screen) |
| `{"action":"open_app","name":"WhatsApp"}` | launch an installed app by its label |
| `{"action":"back"}` / `{"action":"home"}` | global Back / Home |
| `{"action":"wait"}` | wait one second and look again |
| `{"action":"done","message":"…"}` | finish and tell the user the result (or why it can't) |
Optional `"why"` on any action is shown in the panel's status line.

## Screen format (app → model)
```
App: com.whatsapp
[1] button "Search" (540,120)
[2] edit "Ask Meta AI or Search" focused (540,220)
[3] text "Chats"
[4] scroll list (540,1200)
```
Kinds: button, edit, scroll, check (with on/off), text. Only visible nodes with text, a description, or an action are listed; at most 300, labels cut at 80 chars.

## Tests
| Kind | Location | Run |
|---|---|---|
| JVM unit | `app/src/test` | `./gradlew :app:testDebugUnitTest` |
Domain files (Action, Screen, Prompt, Budget) are pure Kotlin and covered there. The service and overlay are checked by hand on the physical device (see AGENTS.md).

## Spending caps (real cost, per model)
- Every reply's `usage` gives input and output tokens (Anthropic: `input_tokens` + cache tokens, `output_tokens`; OpenAI-compatible: `prompt_tokens`, `completion_tokens`). Cost = input × in-price + output × out-price per 1M. OpenRouter is asked for `usage.include` and its reported `usage.cost` is used as-is.
- Prices: built in for Anthropic models (`Pricing.kt`), entered in Settings for any other model (stored per model id). A model with no price can't run, so a cap is never silently skipped. Use 0 for a local model.
- Before each call: estimated prompt tokens × in-price + max reply × out-price must fit in both the task and the day cap. Spend is stored in micro-dollars per calendar day.

## Cursor (what the user sees while it works)
Ported from the Flutter copilot's `CopilotCursor` (github.com/sachincvn/flutter_mobile_agent, `lib/src/ui/cursor.dart`). Before a tap, long press, type or scroll on an element, AgentRunner sets `pointer` to the element's centre with the step's note and waits `GLIDE_MS` (280 ms) so the arrow arrives before the press. While the agent works the panel hides and the bubble opens a paused panel with Stop and replace controls.

## Questions and forms
- **Wisp finishes without questions by default** (owner, 20 Dec 2026). The model decides moves, options and settings itself; it asks only when it can't go on without the owner: a value only they know (names, phone numbers, emails, addresses, amounts, dates) or a choice that spends money or can't be undone, or when the goal itself says to check in. Risky taps still need Allow (`isRisky`).
- The model can reply `{"action":"ask","question":"…","options":[…]}`. The runner shows it in the panel (question bubble, option chips, reply box), waits, and adds the answer to an `answers` list that `turnMessage` sends on every later turn ("The owner told you"), so answers aren't lost when old steps drop out of the 8-step history.
- The prompt has form rules: fill required fields, ask instead of inventing values, open dropdowns then pick, tap chips, re-read after a choice reveals fields, scroll to Save, check for errors after saving.
- Debug builds: `--es wisp_answer "…"` answers the current question from adb.

## Self-healing (wrong screen mid-task)
`Drift.kt` decides, every turn, whether the app in front is the one the task was using (`taskApp`, the last app with content that the agent reached on purpose).
- **Detours** (home screen, notification shade, Wisp's own app) that the agent didn't cause: `WispService.bringBack` relaunches the task's app with `FLAG_ACTIVITY_NEW_TASK`, which brings its existing task back as it was left, and the loop continues with no model call. At most `MAX_RETURNS` (3) per task.
- **Another app** the agent didn't open (after a tap): the model gets a note ("you were working in X, Y is now in front…") and decides whether to `open_app` back or carry on, since a link opening the browser can be intended.
- Wisp's own app is never read or tapped; when it is in front the model is told so instead of seeing an empty screen.

## Seeing and drawing (any site, game or canvas)
- The tree is enough for normal apps. When a screen is mostly unlabelled buttons (`needsLook`: ≥12 and ≥30% of buttons blank, e.g. a board), or the model replies `{"action":"look"}`, the runner attaches a screenshot from `AccessibilityService.takeScreenshot` (Android 11+, `canTakeScreenshot`, no MediaProjection prompt). The bubble and cursor are hidden for the shot. It is scaled to 540 px wide (~860 tokens), JPEG 70.
- Once an app needed a picture, every later step of the task in that app gets one, and its taps become real touch gestures (`touchApps`): web games and canvases often ignore accessibility clicks (they only focus the cell).
- With a picture, the element list's positions are in picture pixels, so the list and the image agree. New actions: `{"action":"tap","x":X,"y":Y}` (`TapAt`) and `{"action":"drag","points":[[x,y],…]}` (2–50 points; draws strokes, moves pieces, swipes sliders). Both map back to screen pixels in `WispService.toScreen`. A tap by position still gets the risky check against the labelled element under it (`Screen.nearest`).
- Thinking is off on models that allow it (`thinkingOff` in `LlmClient`): on Haiku 5.5 it was 200–1,000 output tokens a step and cut replies off at the reply limit.

## Optional direct Jev decisions

Keep the planner (for example Claude on Anthropic) selected. In Settings → Model, saving a Jev TypeSafe key enables direct [System One requests](https://docs.typesafe.ai/introduction/quickstart) to `https://api.typesafe.ai/v1/systemone` with `jev-1.16.0`. Decision model → Planner only disables them. Each planner provider and custom URL has its own encrypted key. On first save the previous planner key stays with its old endpoint. The Jev key has a separate encrypted slot, never falls back to a planner credential and is never routed via OpenRouter. Redirects are disabled.

Jev receives task text, app id, action context and up to 24 labels, never a screenshot. The following thresholds are experimental.
- A submitted simple search or a single named page opened by tapping a matching label may use a completion judgment. Require a changed screen in the same app, visible query or title, no screenshot or drift, an available fallback step, and a score of at least 0.99. Otherwise re-read for the planner.
- Simple navigation and known low-impact labels such as Apply filters and Start date skip the Jev risk question. For ambiguous actions, a score of 0.10 or higher for an immediate consequential effect, or a missing risk answer, requires confirmation. This threshold is an experimental decision rule, not a measured false-positive rate. Local risky labels always require approval, including resign, surrender and forfeit.
- Before later non-board batch actions, one call checks prior step success and replanning, adding a risk question only for ambiguous actions. A success score below 0.95, a replan score above 0.05 or missing evidence ends the batch. A model decision never overrides local checks.
- Before each call Budget reserves the [standard rate](https://help.typesafe.ai/articles/5187202169-how-much-does-jev-cost) of $0.042/M input, zero output. Charge measured input at $0.021/M through December 2026 UTC, then standard. Each request counts as a step. Missing usage or transport failures stop the run. Debug goal launches can use `--ez wisp_planner_verify true` to compare planner completion while retaining safety gates.

## Streaming and approvals

Claude Messages and OpenAI-compatible hosted planners stream SSE. Custom endpoints keep buffered JSON. The first complete root object is parsed and the full batch validated before starting an eligible action. Quoted braces and inner objects do not trigger dispatch. Confirmations, optional decision gates and final results wait for billing. Drain the same stream for usage before another call. A broken stream stops without automatic replay. A dispatched action can outlive a broken connection, and missing usage cannot be measured.

The Allow panel does not request keyboard focus. Allow dismisses it before resolving the pending confirmation. Recheck the original window, visible context, draft and target before dispatch. If restoration fails, stop instead of asking again. A second recognized send attempt in one run is blocked. Never test real sends from adb.

Three consecutive unchanged reads after the same tap kind and element id stop the task before another model call. Visual screens are exempt because the tree can remain identical after the picture changes.

## Interruptions, event tracking and batch boundaries

Stop cancels the runner before releasing pause, removes its pointer and disconnects outstanding HTTP work on IO. Backoff uses cancellable delays. Replacement waits for the previous record to finish. Pause invalidates the current turn even after a quick resume. A received reply is charged before discarding a stale plan. An interrupted connection can lose provider usage, so local spend can undercount. Android may finish a gesture already submitted. Debug only: launch MainActivity with `--activity-single-top --ez wisp_stop true` to exercise Stop without touching the screen.

External accessibility events advance a revision counter. Wisp checks the active application window before dispatching screen-bound actions. It refreshes target nodes by id and rechecks the tree on revisions for coordinate actions, global navigation, questions and completion. Text-only completion can ignore layout motion. Back can tolerate up to two disappearing labels if six distinct labels remain in order in the same window. This is event-driven observation, with no continuous video upload.

An editable-field tap immediately followed by typing on the same id is redundant unless risky. Scroll and submit terminate a batch. For navigation, the planner can return `{"action":"back","finishOnReturn":"Returned to the list."}`. Wisp compares the original page's ordered labelled content, field types and check states after Back from a different page in the same app, allowing time for outgoing labels to clear. A mismatch falls back to planning. This verifies the return only, not the truth of any other claim in the message.

## Board and canvas perception

When a picture is available, TouchGrid groups unlabelled buttons with at least three aligned rows and columns. The planner sees their original ids in screen order, scaled coordinates and sparse centre-colour hints calculated locally. Labelled controls stay explicit. Games still need a vision-capable planner. Jev only sees text and cannot judge pixels or move legality.

For board-related goals, identified blank grid cells use the regular target and window checks without a Jev risk request. For a two-cell batch Wisp captures a second frame and requires a visible change near the first cell before continuing. The second frame stays local. Stop the batch on a missing frame, unchanged selection, changed dimensions or stale target. Coordinate taps and drag paths must fit the current screenshot. Wisp resets touch preferences on each task.

After a visual gesture the service waits 220–500 ms for settling on the same app instead of requiring a tree change. Wisp compares small RGB samples across turns. Changes are hints only. If the same gesture twice produces no visible change, stop. Animations, timers and similar colours can fool these heuristics. The planner still checks the selected piece, turn and destination.
