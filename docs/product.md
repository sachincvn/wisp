# Wisp: product

Wisp is a small floating helper for Android. You type what you want ("open WhatsApp and search for Mom", "turn on dark mode"), and Wisp reads the screen and taps, types and scrolls for you, live, in any app. It is a phone version of Freefall (see `research.md`).

## v0 (now): typed prompt only
1. **Setup screen** (the app itself): turn on the Wisp accessibility service, pick a provider, type the model, paste the API key, set the token caps. One primary action: **Save**.
2. **Floating bubble** over every app while the service is on. Tap it to open a small panel: a text field, **Go**, and a status line showing the current step ("Tapping 'Search'…"). Drag the bubble anywhere.
3. **Live run**: read screen → ask the model → do one action → wait for the screen to settle → repeat, until the model says `done`, a cap is hit, or the user taps **Stop**.
4. **Ask before risky taps** (send, pay, call, delete…): the panel shows "Tap 'Send'?" with **Allow** / **Stop**.
5. **Token caps** per reply, per task and per day, plus a step limit. The setup screen shows today's usage.

## Not in v0 (later, in order)
See `roadmap.md`: speed (instant commands, a fast decider model), a Python brain if needed, vision for apps with no tree, safety polish, release, and voice last.

## Providers
OpenAI, Anthropic, Google Gemini, OpenRouter, and "Custom (OpenAI-compatible)" with its own base URL for local or other servers.
