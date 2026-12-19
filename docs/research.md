# Research: a Freefall-style agent on Android

Date: 19 Dec 2026. Sources: a hands-on look at the Freefall repo (github.com/walidboulanouar/freefall, v0.3.0, cloned and tested 19 Dec 2026) plus platform knowledge. Re-check the Play policy and Android 16/17 changes before release.

## 1. What Freefall does (the thing we copy)
- A voice and screen agent for Mac (Windows and Linux in preview). You say what you want; it looks at the screen and clicks or types for you, in real time.
- Works with any model: OpenAI, Anthropic, Gemini, OpenRouter, or a local model. The user brings the key.
- Split brain: a big model plans, and a fast "decider" handles quick judgments. It starts acting while you are still talking.
- The model answers in short command lines (`open "Safari"`, `done "Safari is open"`), not free text. The app parses them and dispatches each one.
- Safety: a dry-run mode that only shows where it would act; Esc twice stops everything; risky steps ask first; a run whose every line is refused stops after three turns.
- Permissions: Screen Recording + Accessibility (+ microphone). The app is unsigned, so the first launch needs "Open Anyway".
- Test status on 19 Dec 2026: the Python suite passes locally except one test that breaks on this Mac's curl version; the latest main build fails 2 of 5,135 tests on Windows only (an "everyday requests" benchmark: open Safari).

## 2. Is it possible on phones?
| | Android | iOS |
|---|---|---|
| Read any app's screen | Yes: AccessibilityService gives the UI tree (text, buttons, bounds) | No. ReplayKit can stream pixels but nothing can act on them |
| Act in any app | Yes: `performAction` (click, set text, scroll) and `dispatchGesture` (tap/swipe anywhere), plus Back/Home/Recents | No API. Only Shortcuts/App Intents that apps choose to expose |
| Floating window over other apps | Yes: `TYPE_ACCESSIBILITY_OVERLAY` from the accessibility service (no extra permission) or `SYSTEM_ALERT_WINDOW` | No |
| Store | Play allows it only with a review and a clear disclosure; sideload works | Not allowed |

**Decision: Android only.** iOS cannot control other apps without a Mac attached (XCUITest/WebDriverAgent), which is a developer setup, not a product.

## 3. Android building blocks we use
| Need | API | Notes |
|---|---|---|
| See the screen | `AccessibilityService.rootInActiveWindow` → walk `AccessibilityNodeInfo` | Structured and cheap: a screen is ~1–3K tokens of text instead of an image. Banking apps and `FLAG_SECURE` screens may hide content: expected |
| Tap | `node.performAction(ACTION_CLICK)` on the nearest clickable ancestor; fall back to `dispatchGesture` at the bounds' centre | |
| Type | `ACTION_SET_TEXT` on an editable node | Replaces the field's text |
| Scroll | `ACTION_SCROLL_FORWARD/BACKWARD` on a scrollable node; fall back to a swipe gesture | |
| Back / Home / Recents / Notifications | `performGlobalAction` | |
| Open an app | Launcher intent by app label (`<queries>` launcher intent, no `QUERY_ALL_PACKAGES`) | |
| Floating input | A Compose view in a `TYPE_ACCESSIBILITY_OVERLAY` window, added by the service | Needs no overlay permission; it exists only while the service is on |
| Know when the screen settled | Track the last accessibility event time; read the screen after ~300 ms of quiet (2.5 s max) | |

Not needed for v0: MediaProjection (screenshots). Add it later only for screens with no usable tree (games, canvases, some Flutter apps).

## 4. Prior art (Android phone agents)
- **DroidRun**, **AppAgent** (Tencent), **Mobile-Agent** (Alibaba), **AutoGLM** (Zhipu): all read the accessibility tree and/or screenshots, number the elements, and let the model pick an action by number. That's the pattern we follow.
- Google's Gemini is moving toward the same thing on Android, as a system feature.

## 5. Permissions and policy
- **Accessibility service**: the user turns it on in Settings > Accessibility. On Android 13+ sideloaded apps first need App info > ⋮ > **Allow restricted settings**.
- **Internet**: normal permission.
- **Play Store**: AccessibilityService for non-accessibility use needs the `isAccessibilityTool=false` declaration, a prominent in-app disclosure, and policy review. Plan for possible rejection; ship as a sideloaded APK first.
- No `SYSTEM_ALERT_WINDOW`, no `QUERY_ALL_PACKAGES`, no microphone in v0.
- **Sideloaded, not Play Store (owner, 20 Dec 2026)**, so we may take what makes Wisp better. Granted: accessibility (read, tap, type, gestures, overlay) and internet. Worth adding: accessibility screenshots (`canTakeScreenshot`, Android 11+, no MediaProjection prompt) for screens with no tree, and a battery-optimisation exemption. Still not needed: `SYSTEM_ALERT_WINDOW` (the accessibility overlay covers it), `QUERY_ALL_PACKAGES` (the launcher `<queries>` finds every openable app).

## 6. Models and keys
- The user picks a provider, types the model name and pastes their key in the app. The key is encrypted with an Android Keystore AES key and never leaves the phone except to that provider.
- Two wire formats cover everything:
  - **OpenAI-compatible** `POST {base}/chat/completions`: OpenAI (`https://api.openai.com/v1`), Gemini (`https://generativelanguage.googleapis.com/v1beta/openai`), OpenRouter (`https://openrouter.ai/api/v1`), and local servers.
  - **Anthropic** `POST https://api.anthropic.com/v1/messages`, headers `x-api-key`, `anthropic-version: 2026-10-21`. Read only `content[]` blocks with `type == "text"`. Current IDs: `claude-opus-5-5` (default), `claude-sonnet-5-5`, `claude-haiku-5-5` (cheapest, good for a phone loop). Thinking can't be turned off on Opus 5.5, so we send `output_config.effort = "low"` to keep tokens down.
- The model replies with **one JSON action** per turn (see `docs/architecture.md`). We send one stateless user message per turn (goal + last 8 steps + current screen) instead of a growing chat, so each call costs about the same.

## 7. Spending caps (so one task can't use up the key)
| Cap | Default | What happens |
|---|---|---|
| Max reply tokens | 1,024 | Sent as `max_tokens` on every call |
| Per-task spend | $0.25 | Checked before each call (estimate); real cost from the reply's `usage` × the model's price is added after; the task stops with a clear message |
| Daily spend | $2.00 | Same check, stored per calendar day |
| Max steps per task | 25 | Stops loops that go nowhere |
| Screen text sent | 150 elements, 80 chars each | Keeps one turn around 1–3K tokens |

All caps are editable in the app.

## 8. Risks
- The phone is a real phone: a wrong tap can send a message or place a call. v0 asks before tapping anything labelled send, pay, buy, call, delete, post, order, confirm or transfer, and the overlay has a Stop button that works at any step.
- OEM battery killers (Xiaomi, Samsung, Oppo…) can turn the accessibility service off; ReadFirst's `KeepAlive` steps apply here too (later).
- Some apps hide their tree or use custom drawing; the agent will say it can't see the screen. Screenshots + a vision model are the later fix.

## 9. Do we need a Python backend? Jev? (decided 19 Dec 2026)
- **Python backend: not now.** The whole loop (read screen, call the model, act) runs on the phone; the user's key goes straight to their provider. A server would add a network hop per step and a place that holds keys. Revisit in Phase 3 only if Phase 2 timings show the phone is the bottleneck. Python is still the right tool for the offline benchmark harness.
- **Jev (original research, superseded by direct TypeSafe Jev 1.16 in architecture.md):** Freefall uses it as a fast *decider*: typed yes/no and pick-one questions (`risk`, `step_done`, `needs_replan`, `addressed_to_agent`) that fail closed. Wisp doesn't need it to understand the screen, because the accessibility tree is already text. Planned for Phase 2 as an optional decider lane, next to Haiku 5.5, measured against the main model on the exit-check tasks.
- **Cost display:** prices for Anthropic models are from the list prices of Nov 2026; the cap uses the provider's real token counts, so what Wisp shows matches the bill except for rounding and provider-side discounts.

## 10. Device-test findings (20 Dec 2026, Moto g52, Haiku 5.5)
- **Stale and blank screens were the main cause of "confused" runs**, not the model: screens were read mid-transition. Now `settle(previous)` waits for the screen to differ from the one we acted on (1 s, 3 s after `wait`), and `readScreen` polls up to 1.5 s for content.
- **Success was reported as failure**: `perform` used `?.let { tap() } ?: "no element"`, and `tap()` returns null on success. Never put `?:` after a call whose null means success.
- **Flutter apps** (e.g. Leadrat) can accept `ACTION_CLICK` and ignore it. A tap that leaves the screen unchanged is told to the model as "(no visible change)" and the next tap at that spot is a real gesture.
- Dark mode (Settings > Display > Dark theme): 4 steps, ~8.5 s, <$0.001 after the fixes (was 16 steps). The model's own "why" note goes into the step history, or Haiku claims "already on" after switching it on itself.
- Device tests run without adb taps: debug builds accept `am start -n com.chavan.wisp.debug/com.chavan.wisp.MainActivity --es wisp_goal "…"`, and Wisp itself does the tapping. Don't start one while the owner is using the phone: only one task runs at a time and a second start is ignored.
- **Phase 2 speed (20 Dec):** prompt caching works on Haiku 5.5 (cache_read 921 tokens every step after the first, no new writes); YouTube search fell to 4 steps / 11.7 s with type+submit.
- **barricade.gg (a real-time Quoridor-style board game in Chrome) failed:** 19 steps, 83 s, ~2,900 tokens a step (the board is dozens of unlabelled cells), ~2.5 s of model time per move, and Haiku said "done" mid-game. Fixes: a prompt rule to keep playing until the game ends, and batched actions (pawn then square in one reply). The real fix is vision (Phase 4): a board is a picture, not a list of buttons. Timed games (1+0 clocks) stay out of reach at ~4 s a move.
- **barricade.gg, second pass (20 Dec):** three causes. (1) 229 elements but only 150 were sent, so the bottom rows (the owner's pawn, the wall buttons) were cut off and the model kept scrolling: the cap is now 300. (2) Accessibility clicks on the web board only focused a square ("only choosing a block"); real touches move the pawn. (3) Haiku thinking used 200–1,024 output tokens a step. With screenshots, touch taps and thinking off: one move in 4 steps / 13 s, model ~1.5 s a step (was 2–3.4 s), ~80 output tokens.
- **No follow-up questions by default (owner, 20 Dec):** in barricade.gg Haiku stopped to ask which move to play. Asking is now for high-priority blocks only (personal values, money, irreversible choices, or when the goal says to check in); everything else the model decides and continues.

## 11. Direct TypeSafe and approval check (20 Dec 2026, Moto g52, a9afd30)

Claude Haiku 5.5 streamed in both groups. Jev 1.16 used its separate TypeSafe credential. Before each run launch Android Settings, wait one second and launch Wisp with the same debug goal. Use `--ez wisp_planner_verify true` for planner completion (P) and false for Jev eligibility (J). Order P J J P P J for each goal. Exclude the initial navigation warm-up. Total milliseconds from WispAgent:

| Goal | Planner completion | Jev eligible | Median change |
|---|---|---|---|
| Open Settings and open Display | 4065, 4019, 3946 | 3942, 3813, 3720 | 206 ms faster |
| Open Settings and search for brightness | 10856, 6050, 6728 | 6905, 7987, 6903 | 177 ms slower |

All 12 runs reported Finished. The last search screenshot showed actual brightness results. All six Jev-enabled trials still used a Claude Done response. Jev sometimes returned uncertain, and a positive verdict was discarded after the tree changed. Three trials per arm cannot establish a general gain. Measure the share of stable verified completions before tuning the confidence threshold.

For safe approval testing, build `:app:assembleDebugAndroidTest`, install the test APK with SDK adb install -t -r and launch `com.chavan.wisp.debug.test/com.chavan.wisp.ApprovalFixture`. The fixture has an editable draft, keyboard and a local counter button labelled Send. Restrict the debug goal to pressing that counter once in the fixture and stopping. Only the owner can press Allow. One approval was logged, followed 299 ms later by one fixture press and then Finished. Keyboard remained visible. This exercises Wisp's approval flow without testing Telegram delivery or its custom controls. The button disables itself after a press, so also inspect the number of approval events.

## 12. Offline board targeting (20 Dec 2026, Moto g52)

The test APK includes `com.chavan.wisp.debug.test/com.chavan.wisp.BoardFixture`. Launch with integer extra `layout` 0, 1 or 2. The goal is to select blue then tap gold. The 36 buttons have no text. The first tap changes colour only. Check WispBoard cell logs and the independent solved marker. All six comparison runs used the same Haiku planner and enabled Jev.

| Layout | Required cells (zero-based) | Text-based Jev gates | Final local grid checks |
|---|---|---:|---:|
| 0 | 26 → 20 | 9012 ms | 5600 ms |
| 1 | 9 → 10 | 6701 ms | 6175 ms |
| 2 | 19 → 25 | 7342 ms | 6152 ms |

During development the intermediate local version tapped cell 8 twice on layout 1 and stopped on unchanged pixels. Added centre-colour hints tied to actual ids. Final runs hit all six cells in order, no extra touches or approval requests. Layout 0 used the two-action batch and local selection check. Median fell from 7342 to 6152 ms (16.2%). These are three small targeting tasks, one run per layout per comparison build. They do not measure strategy, opponent timing or live Barricade play. Jev remains enabled for ambiguous actions outside these grid taps.
