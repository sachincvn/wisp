# Wisp

Type what you want. Wisp does it, in any Android app, live.

Wisp is an open-source phone agent for Android. A small floating bubble sits over every app; tap it, type "open YouTube and search lofi" or "turn on dark mode", and Wisp reads the screen, then taps, types and scrolls for you, one step at a time, until it's done. Bring your own model and key: Anthropic, OpenAI, Gemini, OpenRouter, or any OpenAI-compatible server.

Inspired by [Freefall](https://github.com/walidboulanouar/freefall) and OpenAI's Skydive on the desktop.

> Status: early (Phase 1). Typed input works end to end; speed work, vision and voice are on the [roadmap](docs/roadmap.md).

## How it works
- An **Accessibility service** reads the current app's screen as text (buttons, fields, lists) and numbers each element. No screenshots, so a step is fast and cheap.
- Your **model** gets the goal, the last few steps and the screen, and answers with one JSON action: `tap`, `type`, `scroll`, `open_app`, `back`, `home`, `wait` or `done`.
- Wisp does the action, waits for the screen to settle, and repeats.
- **Token limits** per reply, per task and per day, plus a step limit, so one task can't use up your key.
- **Asks first** before tapping anything that sends, pays, calls or deletes. **Stop** works at any step.
- Your API key is encrypted with the Android Keystore and goes only to the provider you chose.

## Build
Requirements: Android Studio (or JDK 25 + Android SDK 37). Open the folder in Android Studio, or:
```bash
./gradlew :app:assembleDebug        # build
./gradlew :app:testDebugUnitTest    # unit tests
./gradlew :app:installDebug         # install on a connected phone
```
Then open Wisp, tap **Turn on** and enable "Wisp helper" in Accessibility settings (on Android 13+, sideloaded apps first need App info → ⋮ → Allow restricted settings). Add your provider and key, and tap the bubble on any app.

## Docs
- [Product](docs/product.md) · [Roadmap](docs/roadmap.md) · [Research](docs/research.md) · [Architecture](docs/architecture.md) · [Design](docs/design.md)
- [AGENTS.md](AGENTS.md): rules for contributors and coding agents.

## Privacy
Wisp sends the text of the screen it is working on, and your typed goal, to the AI provider you configure, with your own key. Nothing is sent anywhere else. Don't run it on screens you don't want that provider to see.

## License
MIT
