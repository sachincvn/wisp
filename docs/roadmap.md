# Wisp roadmap

**Status (20 Dec 2026):** Phase 0 ✅ · Phase 1 ✅ · Phase 2 🔨 (✅ instant commands, latency readout, type+submit, prompt caching, retries, batched actions · ⏳ decider lane, streaming, battery exemption, exit check) · Phase 4 started (screenshots, tap by position, drag). Thinking is off on Haiku/Sonnet for speed. Wisp finishes without follow-up questions unless truly blocked. Look: dark monochrome, Inter set up like iOS, pointer icon (see `design.md`). Not pushed to GitHub since 563511d (waiting on the owner).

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
3. ⏳ **A decider lane** (Freefall's `decide/`): a fast decision model answers small typed questions instead of a full planner call:
   - `risk`: does this tap send, pay, call or delete? Replaces the keyword list, which stays as the offline floor.
   - `step_done`: did the last action work? Lets the loop skip a planner call after simple steps.
   - `needs_replan`: is the plan still valid after this screen?
   Candidates: **Jev** (TypeSafe; `typesafe/jev-1.14` through OpenRouter's Decisions API, same key as the planner), structured JSON from Claude Haiku 5.5, or the OpenAI and Gemini Decisions APIs. A broken or empty decision asks the user instead of running (fail closed), like Freefall.
4. ✅ **Type and submit** in one action (`"submit":true` presses the keyboard's search/enter), saving a step on every search.
5. ⏳ Stream the model reply and act as soon as the first complete JSON arrives.
6. ✅ (built 20 Dec, not yet tested on the phone) **Several actions per reply**: `{"actions":[…]}`, up to 3 on one screen (a pawn then its square, a field then Save). `done`/`ask` go alone; `open_app`/`back`/`home`/`wait` only last. Before each later action the runner waits up to 0.6 s and checks the element still exists (`stillThere`), else it stops and looks again.
7. ✅ Prompt caching (system prompt, ~920 tokens, cached on every step after the first; cache reads priced at 10%, or 5% on Opus/Sonnet 5.5), connections reused (no `disconnect()`), retries with backoff on 408/429/5xx/529 and dropped connections, "no internet connection" when offline.
   Measured (Haiku 5.5, 20 Dec): YouTube search 4 steps / 11.7 s, model ~1.1–1.6 s per step.
8. ⏳ **Battery-optimisation exemption** so OEM power saving doesn't kill the service (sideloaded, so we can ask for it).
**Exit check:** first action within 1.5 s of Go and a median step under 1.2 s on the test phone, with Phase 1's success rate the same or better.

## Phase 3: Python brain (only if Phase 2 data says we need it)
A Python server (FastAPI + WebSocket, the same shape as Freefall's brain) that runs the loop: the phone sends screen JSON and executes the actions it gets back.
- **Pros:** change prompts and models without reinstalling, replay recorded screens as a benchmark on the laptop, one place for logs and evals.
- **Cons:** a network hop per step, a server to host, and screen text leaves the phone for one more place.
- **Decision rule:** keep the loop on the phone unless the bench clearly needs the server. Either way, build the Python **benchmark harness** (recorded screens → expected actions) here.

## Phase 4: See everything 🔨 first part built 20 Dec (pulled forward by the barricade.gg test)
Built: accessibility screenshots on picture screens or on request (`look`), tap by position, `drag` for drawing and moving pieces, real touches on those screens (see `architecture.md` › Seeing and drawing). Still to do: a pointer model for precise spots, and testing on canvases like Excalidraw.
Screenshots through the accessibility service (`takeScreenshot`, Android 11+, `canTakeScreenshot`; no MediaProjection prompt) plus a vision model only for screens with no usable tree (games, canvases, some Flutter apps). Freefall's optional pointer lane (Dexter-1, a 0.8B model that finds "the Apply button" in a frame) is the model to try. Draw an on-screen pointer where Wisp is about to act, like Skydive.

## Phase 5: Safe and polished
- Skydive-style pause: a 3-second countdown with Cancel before anything that sends, pays, calls or deletes.
- The user's own touch takes control back and pauses the task.
- Task history, a dry-run mode, onboarding, more languages, and the OEM keep-alive steps from ReadFirst.

## Phase 6: Release (typed input)
Signing, an APK for direct install, then the Play Store with the accessibility disclosure and policy review.

## Phase 7: Voice, live (last)
Only after typed input is tested end to end. Push to talk first, then live talk over a realtime voice API (OpenAI Realtime or Gemini Live): start acting while the user is still talking, interrupt any time, short spoken confirmations.
**Exit check:** a spoken task starts its first action before the user stops talking.
