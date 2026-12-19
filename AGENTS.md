# AGENTS.md: Wisp (Android, Kotlin)

Wisp is a floating helper that does what you type, in any Android app, live: it reads the screen through an AccessibilityService, asks the user's chosen AI model for one action at a time, and taps, types or scrolls. A phone version of Freefall.

Read first: `docs/product.md` (what v0 is), `docs/research.md` (why it works this way), `docs/architecture.md` (files, loop, action protocol), `docs/design.md` (UI; based on ReadFirst's design system).

## Build & run
- Open the `Wisp` folder in Android Studio, or:
- `./gradlew :app:assembleDebug`: build
- `./gradlew :app:testDebugUnitTest`: unit tests (run before every hand-off)
- `./gradlew :app:installDebug`: install on the connected phone
- `./gradlew :app:installRelease`: the fast, shrunk build (`com.chavan.wisp`, installs beside the debug app). Signed with the key in `keystore.properties` (copy `keystore.properties.example`); without it, the debug key. The keystore and `keystore.properties` are git-ignored and must never be committed: the repo is public. The `wisp_goal` test trigger works only in debug.
- Toolchain: AGP 9.5 (built-in Kotlin), Gradle 9.6, JDK 25, compileSdk/targetSdk 37, minSdk 26. Namespace and applicationId `com.chavan.wisp` (debug adds `.debug`).
- Always use the SDK adb (`$HOME/Library/Android/sdk/platform-tools/adb`), not Homebrew's.
- Gradle needs network access outside the sandbox for dependency downloads.

## Physical device rules
- The test phone is the owner's real phone. Without the owner's go-ahead: only install, launch, screenshot (`adb exec-out screencap -p`) and read logs (`adb logcat`). **Never tap, swipe, dial, force-stop or clear data from adb**, and never run Wisp tasks that send, pay, call or delete.
- The accessibility service must be turned on by the owner in Settings (sideloaded on Android 13+: App info > ⋮ > Allow restricted settings first).

## Definition of done (every change)
1. Unit tests pass (`./gradlew :app:testDebugUnitTest`); new domain logic gets a JVM test (fakes, no mocking libraries).
2. Builds and installs on the phone; no `FATAL` / `AndroidRuntime` in logcat; changed screens screenshotted.
3. UI follows `docs/design.md` (and ReadFirst's design system it points to): theme roles only, `Spacing`, 48dp targets, content descriptions.
4. No network or disk on the main thread. The API key is never logged, printed or sent anywhere but the chosen provider.
5. Docs updated in the same change when a pattern, rule, command or decision changes.

## Rules
- Smallest change that fully solves the task. No speculative abstractions or unused dependencies. No Hilt/Room until something needs them.
- Domain (`feature/*/domain`) is plain Kotlin: no Android imports.
- Spending caps ($ per task, $ per day, plus reply length and steps) are enforced in `Budget.kt` before every model call, and real cost is charged after it from the provider's reported `usage` × the model's price (`Pricing.kt`). Never bypass them.
- Risky taps (send, pay, call, delete…) always ask the user first (`isRisky` in `Action.kt`).
- No `SYSTEM_ALERT_WINDOW` or `QUERY_ALL_PACKAGES`: the overlay is a `TYPE_ACCESSIBILITY_OVERLAY`, apps are found with a `<queries>` launcher intent.
- Shortcuts get a comment: `// shortcut: <limit>, <when to upgrade>`.
