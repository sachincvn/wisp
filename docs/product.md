# Wisp: product

Wisp is a small floating helper for Android. You type what you want ("open WhatsApp and search for Mom", "turn on dark mode"), and Wisp reads the screen and taps, types and scrolls for you, live, in any app. It is a phone version of Freefall (see `research.md`).

## v0 (now): typed prompt only
1. **The app**: three tabs. **Home**: status, an ask box, examples, recent tasks. **Activity**: every task with outcome, steps, cost and time. **Settings**: accessibility access, provider, model, key, price, limits, about.
2. **Floating bubble** over every app while the service is on. Tap it for a small chat panel: your last request, Wisp's answer, and an input pill with a send arrow. While Wisp works the panel steps aside and an arrow cursor glides to each target with a short note saying what it is doing. Tapping the bubble mid-task pauses Wisp and opens the panel: type a new instruction to replace the task, or use the stop button inside the send button; minimise resumes. Wisp works without follow-up questions: it decides moves and options itself, and asks only when it truly can't go on (a detail only you know, like a name or phone number, or something that spends money or can't be undone).
3. **Live run**: read screen → ask the model → do one action or a short batch → wait for the screen to settle → repeat, until the model says `done`, a cap is hit, or the user taps **Stop**.
4. **Ask before risky taps** (send, pay, call, delete…): the panel shows "Tap 'Send'?" with **Allow** / **Stop**.
5. **Spending caps** in dollars per task and per day, worked out from the tokens the provider reports and the model's price, plus reply length and step limits. Settings shows today's spend.

## Not in v0 (later, in order)
See `roadmap.md`: more speed (broader verification and measurement), a Python brain if needed, vision for apps with no tree, safety polish, release, and voice last.

## Providers
OpenAI, Anthropic, Google Gemini, OpenRouter, and "Custom (OpenAI-compatible)" with its own base URL for local or other servers.

Optional Jev 1.16 uses a separate TypeSafe key alongside the selected planner. Saving it enables text checks for progress, risk and replanning. Settings → Decision model → Planner only disables Jev. Both models count against spending and step limits. Hosted planners stream replies, so eligible actions can begin after the first complete JSON object.

Simple navigation and recognized board-cell taps do not need Allow. Ambiguous actions may get a Jev risk check, while sends, purchases, calls, deletions and resignations still require approval. Wisp can use grid positions, colours and image changes on board games. It cannot guarantee legal moves or keep up with every real-time game.
