# Wisp roadmap

**Status (20 Dec 2026):** Phase 0 ✅ · Phase 1 ✅ · Phase 2 🔨 (✅ instant commands, latency readout, type+submit, prompt caching, retries, batched actions · direct TypeSafe Jev and hosted streaming implemented · ⏳ broader benchmarks, battery exemption, exit check) · Phase 4 started (screenshots, tap by position, drag). Thinking is off on Haiku/Sonnet for speed. Wisp finishes without follow-up questions unless truly blocked. Look: dark monochrome, Inter set up like iOS, pointer icon (see `design.md`). Not pushed to GitHub since 563511d (waiting on the owner).

The goal is a phone agent as fast and dependable as Freefall on the Mac or OpenAI's Skydive. We build it in phases, and each phase ends with something tested on the real phone. We don't start a phase until the previous one meets its exit check.

## The bar we are chasing
- **Skydive** (OpenAI, Mac + Windows, Dec 2026): takes a continuous live video and audio stream instead of a screenshot loop, starts before you finish talking, can be interrupted any time, draws pointers on screen, pauses a few seconds before sending or deleting, your mouse takes control back, Esc twice stops it. OpenAI says it's 17–26× faster to respond than its old computer use, and about 2 min per task vs 11 on OSWorld.
- **Freefall** (open source, Mac): any model, a big model that plans plus a fast "decider", short command lines instead of chat, acts while you talk, dry run, Esc twice to stop.
- **Our advantage on Android:** the accessibility tree is structured text, so a step needs no screenshot and no vision model. It's cheaper and faster than streaming video, when the app exposes its tree.

## Phase 0: Research and plan ✅ (19 Dec 2026)
- `research.md`, `product.md`, `architecture.md`, `design.md`, `AGENTS.md`.
- Project created; domain logic (action protocol, screen format, prompt, token caps) and data layer (encrypted key, settings, multi-provider client) written with unit tests.

## Phase 1: It works (typed prompt, on the phone) ✅ (owner signed off 20 Dec 2026)
Done: dark mode, YouTube search, Chrome, Leadrat search and others run on the Moto g52 with Haiku 5.5. Also built in Phase 1: questions back to the owner (`ask`, for forms), pause/replace from the bubble, self-healing when another app pops up.
Build: Home / Activity / Settings tabs, dollar spending caps from real usage, arrow cursor, accessibility service (read screen + act), floating bubble and panel, agent loop with caps, Stop, and "ask before risky taps".
**Exit check:** on the physical phone, 7 of these 10 tasks succeed on the first try with one model: open Settings and turn on dark mode · open YouTube and search "lofi" · open Chrome and go to wikipedia.org · set a 5-minute timer · turn Wi-Fi off and on · open Play Store and search "Wisp" · open Calculator and compute 12×34 · open Contacts and search a name · open Gmail and search "invoice" · open Maps and search "coffee". Log the time per step and tokens per task.

## Phase 2: Fast 🔨 in progress (started 20 Dec)
**First test (dark mode on Haiku 5.5, 20 Dec):** 16 steps, ~2 s each; the model was fine (0.8–2 s) but 7 of 16 screen reads came back empty during screen transitions, so the model waited, went back or quit. Fixed: `readScreen` polls up to 1.5 s for content, settle also waits on window changes, the prompt forbids `done` on an empty screen.
Measure first, then cut, step by step:
1. ✅ A latency readout (Activity details now show average step and model time): time to read the screen, time for the model call, time to act, time for the screen to settle (the numbers are already in logcat under `WispAgent`).
2. ✅ **Instant commands** (from Freefall's `instant.py`, `Instant.kt`; "open X and …" opens X locally and leaves the rest to the model): a small local grammar ("open YouTube", "go back", "go home", "scroll down", "again") runs with no model call at all. Anything longer goes to the model.
3. **Direct decision model implemented.** Settings → Jev TypeSafe key enables optional search and page verification, supplementary risk checks, and batch progress and replan judgments. Keep Claude direct. See architecture.md for thresholds. Initial comparison in research.md §11.
4. ✅ **Type and submit** in one action (`"submit":true` presses the keyboard's search/enter), saving a step on every search.
5. Hosted planner streaming implemented. Measure time to first complete action and final usage separately on device.
6. ✅ (built 20 Dec, not yet tested on the phone) **Several actions per reply**: `{"actions":[…]}`, up to 3 on one screen (a pawn then its square, a field then Save). `done`/`ask` go alone; `open_app`/`back`/`home`/`wait` only last. Before each later action the runner waits up to 0.6 s and refreshes the target and checks it still matches (`targetStillMatches`), else it stops and looks again.
7. ✅ Prompt caching (system prompt, ~920 tokens, cached on every step after the first; cache reads priced at 10%, or 5% on Opus/Sonnet 5.5), connections reused (no `disconnect()`), retries with backoff on 408/429/5xx/529 and dropped connections, "no internet connection" when offline.
   Measured (Haiku 5.5, 20 Dec): YouTube search 4 steps / 11.7 s, model ~1.1–1.6 s per step.
8. ⏳ **Battery-optimisation exemption** so OEM power saving doesn't kill the service (sideloaded, so we can ask for it).
**Screen reads and reliability (20 Dec):** Reuse the settled tree, skip the change wait for `look`, and revalidate targets by id just before dispatch, including the first action. Installed on Moto g52. Batch checks with keyboard movement are pending.

**Adaptive settling (20 Dec, Moto g52):** Open Settings → Display → return without changes. Three runs each, fixed 300 ms vs adaptive 120–220 ms. All six reported completion. Task times in ms: 8155/5461/5520 vs 6409/5639/4993. Summed read times per task: 2005/1787/1440 vs 1455/1601/1298. Median read total fell 19%, median task time rose 2%. The first baseline needed an extra model turn. Read timing includes tree traversal and prompt preparation. This sample does not establish an end-to-end speedup. Measure more apps before tuning further.

**Exit check:** first action within 1.5 s of Go and a median step under 1.2 s on the test phone, with Phase 1's success rate the same or better.

**Interruption and event-aware navigation (20 Dec, Moto g52).** Open Settings → Display → return, three trials per build. Baseline 13497/5933/5912 ms, final 6798/5094/4891 ms. Median fell 14.1%, median planner calls 3 → 2. Both reported 3/3 completion. The final build verified all three returns locally. A debug Stop during a model request reached Stopped in 15 ms with no later dispatch observed. The sample covers one workflow. Test keyboard batches, moving targets, pause/resume, redirects and Stop during gestures on more apps before claiming broader gains. Track unknown provider charges on cancellation.

**Device checks (20 Dec):** Direct Jev and streaming ran on Moto g52. No consistent time win across two goals. One approval led to one press in the offline keyboard fixture (see research.md §11). Telegram delivery remains unverified. Next measure how often Jev avoids a planner call and test changed recipients and duplicate prevention with harmless fixtures.

### Next experiments in priority order

The reference experiences are [Freefall](https://github.com/walidboulanouar/freefall) and [OpenAI Skydive](https://openai.com/index/meet-skydive/). Compare observable Android behavior on the same tasks. Desktop speed claims are not Android benchmarks.

1. **Owner control first.** Follow Skydive's interrupt and redirect behavior. Test Stop during an HTTP call, cursor glide, batch, question and confirmation. No new action may start after Stop. Cancel pending work, discard stale replies and account for billed usage. Prototype touch takeover only if Android can distinguish user input reliably. Require approval for risky keyboard submits and gestures as well as taps. Never auto-approve on timeout.
2. **Repeatable measurements.** For each of the ten Phase 1 goals, separate cold and warm starts. Capture first useful action, model time, tree traversal, quiet wait, cursor time, total, steps, failures and cost without logging screen text. Report median and p95, plus first-try success. Compare screen outcomes independently of model-reported success. Replay synthetic or redacted screens offline.
3. **Jev A/B test.** Alternate planner-only and Jev with the same direct Claude planner, same starting screen and query. Try YouTube, Play Store and Maps, at least ten paired runs per app. Include loading, suggestions, errors, wrong app and extra instructions as negative cases. Measure verifier hit rate and fallback costs. Require zero false completions in the suite, no loss in task success, and lower median time with no p95 regression before extending to other goals.
4. **Cut wasted work.** Three identical ineffective taps now stop on text screens. Next detect alternating loops, validate the active window before coordinate gestures, and test batch invalidation when a keyboard opens. Compare local success checks with Jev before paying for decisions. Stream only complete, validated actions with reliable final usage accounting.
5. **Preview and guidance.** Bring Freefall's offline demo and dry run forward. Preview a target with no dispatch, then add Skydive-style annotations and adjustable cursor speed. Show what data leaves the phone, mask sensitive fields and exclude password screens from vision. Treat screen instructions as untrusted.
6. **Continuous context and voice.** Evaluate event-driven screen updates during model calls before considering continuous image capture. Keep voice last, with push-to-talk, mid-task corrections and switching between text and voice in one session. Test that partial speech cannot trigger a consequential action.

## Phase 3: Python brain (only if Phase 2 data says we need it)
A Python server (FastAPI + WebSocket, the same shape as Freefall's brain) that runs the loop: the phone sends screen JSON and executes the actions it gets back.
- **Pros:** change prompts and models without reinstalling, replay recorded screens as a benchmark on the laptop, one place for logs and evals.
- **Cons:** a network hop per step, a server to host, and screen text leaves the phone for one more place.
- **Decision rule:** keep the loop on the phone unless the bench clearly needs the server. Either way, build the Python **benchmark harness** (recorded screens → expected actions) here.

## Phase 4: See everything 🔨 first part built 20 Dec (pulled forward by the barricade.gg test)
Built: accessibility screenshots on picture screens or on request (`look`), tap by position, `drag` for drawing and moving pieces, real touches on those screens (see `architecture.md` › Seeing and drawing). Implemented grid ids, centre-colour hints, local frame comparison and two-cell selection checks. Pending: test Barricade puzzles and untimed practice against the computer, verify turn and legal-move recognition, evaluate a pointer model and test other canvases. Record wrong squares and premature completion independently of model reports.
Screenshots through the accessibility service (`takeScreenshot`, Android 11+, `canTakeScreenshot`; no MediaProjection prompt) plus a vision model only for screens with no usable tree (games, canvases, some Flutter apps). Freefall's optional pointer lane (Dexter-1, a 0.8B model that finds "the Apply button" in a frame) is the model to try. Draw an on-screen pointer where Wisp is about to act, like Skydive.

## Phase 5: Safe and polished
- Skydive-style pause: a 3-second countdown with Cancel before anything that sends, pays, calls or deletes.
- The user's own touch takes control back and pauses the task.
- Expand task history, dry-run coverage, onboarding, more languages, and the OEM keep-alive steps from ReadFirst.

## Phase 6: Release (typed input)
Signing, an APK for direct install, then the Play Store with the accessibility disclosure and policy review.

## Phase 7: Voice, live (last)
Only after typed input is tested end to end. Push to talk first, then live talk over a realtime voice API (OpenAI Realtime or Gemini Live): start acting while the user is still talking, interrupt any time, short spoken confirmations.
**Exit check:** a spoken task starts its first action before the user stops talking.
