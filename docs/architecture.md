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
    wait until the screen is quiet (300 ms without accessibility events, 2.5 s max)
    elements = service.readScreen()            // numbered, own overlay excluded
    checkBudget(estimate) ── over cap? ─▶ stop with message
    reply = LlmClient.complete(SYSTEM_PROMPT, turnMessage(goal, last 8 steps, elements))
    add reply.usage to task + day totals
    actions = parseActions(reply.text) ── bad JSON? ─▶ one retry note in history, then stop
    done? ─▶ show the message, stop · ask? ─▶ wait for the owner's answer
    for each action (1–3):
      later ones: wait ≤ 0.6 s, element gone? ─▶ stop the batch, look again
      risky tap? ─▶ panel asks Allow / Stop
      service.perform(action) ─▶ record "step N: <action> → ok/failed"
```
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
Kinds: button, edit, scroll, check (with on/off), text. Only visible nodes with text, a description, or an action are listed; at most 150, labels cut at 80 chars.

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
Ported from the Flutter copilot's `CopilotCursor` (github.com/sachincvn/flutter_mobile_agent, `lib/src/ui/cursor.dart`). Before a tap, long press, type or scroll on an element, AgentRunner sets `pointer` to the element's centre with the step's note and waits `GLIDE_MS` (280 ms) so the arrow arrives before the press. While the agent works the panel hides and the bubble becomes a Stop button.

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
