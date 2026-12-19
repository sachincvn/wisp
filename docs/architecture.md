# Wisp: architecture

Single `:app` module, Kotlin + Jetpack Compose, the same toolchain as ReadFirst (AGP 9.5 with built-in Kotlin, Gradle 9.6, JDK 25, compileSdk/targetSdk 37, minSdk 26). Package layout follows ReadFirst's `docs/architecture.md`: `core/` for shared code, `feature/<name>/{presentation,domain,data}` per feature, and domain is plain Kotlin.

## Folder structure (`app/src/main/java/com/chavan/wisp/`)
```
MainActivity.kt                 hosts the Setup screen
core/designsystem/theme/        Theme, Color (one brand palette + Wallpaper), Type, Spacing: copied from ReadFirst
core/designsystem/component/    GroupedSection, SectionHeader, PrimaryButton (ReadFirst's look, trimmed)
feature/agent/
  domain/                       pure Kotlin, unit-tested
    AgentSettings.kt            Provider (OpenAI, Anthropic, Gemini, OpenRouter, Custom), caps, defaults
    Action.kt                   Action sealed class + parseAction(JSON) + isRisky(label)
    Screen.kt                   ScreenElement + formatScreen() (what the model sees)
    Prompt.kt                   SYSTEM_PROMPT + turnMessage(goal, history, screen)
    Budget.kt                   checkBudget(): per-task, per-day, step caps
  data/
    KeyVault.kt                 AES-GCM with an Android Keystore key; the API key is stored encrypted
    SettingsStore.kt            DataStore: provider, model, base URL, caps, encrypted key, today's token count
    LlmClient.kt                one HTTP call per turn (HttpURLConnection): OpenAI-compatible or Anthropic
  service/                      
    WispService.kt              the AccessibilityService: reads the screen, performs actions, owns the overlay
    AgentRunner.kt              the loop: screen → model → action → settle → repeat; caps and Stop
    Overlay.kt                  floating bubble + panel (Compose in a TYPE_ACCESSIBILITY_OVERLAY window)
feature/setup/presentation/     SetupScreen + SetupViewModel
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
    action = parseAction(reply.text) ── bad JSON? ─▶ one retry note in history, then stop
    risky tap? ─▶ panel asks Allow / Stop
    service.perform(action) ─▶ record "step N: <action> → ok/failed"
    done? ─▶ show the message, stop
```
Each turn is one stateless user message, so cost per step stays flat.

## Action protocol (model → app)
The model replies with exactly one JSON object:
| JSON | Does |
|---|---|
| `{"action":"tap","id":7}` | click element 7 (nearest clickable ancestor, else a tap gesture at its centre) |
| `{"action":"long_press","id":7}` | long-click element 7 |
| `{"action":"type","id":3,"text":"hello"}` | set the text of editable element 3 |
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
