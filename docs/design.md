# Wisp design

**The source of truth is ReadFirst's design system:** `/Users/sachinchavan/Desktop/Sachin Chavan/ReadFirst/docs/design.md`. Read it before building any screen. Wisp follows its principles (§1), spacing (§2), shapes, type scale (§4), color roles (§3), interaction feedback (§6) and accessibility (§8). Theme code is copied from ReadFirst into `core/designsystem/theme`.

This file lists only what is different in Wisp.

## Brand
- **Dark, monochrome**: near-black screens (`#0A0A0B`, cards `#17171A`), white (`#F5F5F7`) is the accent, greys for secondary. Colour only carries meaning: green done, orange warning, red stop. The app is always dark.
- **Font: Inter** (variable, `res/font/inter.ttf`, OFL), set up to read like iOS's San Francisco (which can't be bundled on Android): iOS type sizes, Inter's display cut (opsz 32) from 20sp up and text cut (opsz 14) below, and Inter's size-based tracking. See `Type.kt`.
- Wallpaper (Material You) is used on Android 12+ when the user picks it later; v0 ships the monochrome palette only.

## Screens in v0
### Setup (the only app screen)
Callytics-style settings on ReadFirst's tokens: grey page, white rounded cards, sentence-case group titles (`titleSmall`), rows with a tinted `IconTile`, the current value and a chevron. Nothing is edited inline: each row opens a `WispSheet` whose bottom button is its one real action (Save).
1. **Header:** "Wisp" in `displaySmall`, subtitle "Type it. Wisp taps it.". Not a top bar.
2. **Status card** (`shapes.extraLarge`): the one next step. Service off → orange accessibility tile, "Turn on Wisp helper", **Turn on** (opens Accessibility settings) and the Android 13+ restricted-setting hint. No key → "Add your API key", **Add key**. Ready → green check, "Wisp is ready", no button.
3. **Model:** Provider (sheet of radio rows) · Model (sheet: pill field + the provider's suggested models as radio rows) · API key (value "Saved", or "Add key" in `primary`; sheet with a password pill field) · Base URL (Custom only). Footer: screen text goes only to this provider.
4. **Limits:** Used today (value "12,340 of 300,000" over a slim progress bar) · Reply length · Per task · Per day · Steps per task, each a number sheet with a one-line note. Footer: a task stops before it would go over any limit.
- Components: `GroupedSection`, `SettingsRow`, `IconTile`, `RowDivider` (inset past the tile), `PrimaryButton`, `WispSheet` in `core/designsystem/component`.

### Floating bubble and panel (over other apps)
- **Bubble**: 56dp circle in `primary`, white spark glyph, soft shadow, draggable; snaps to the nearest side edge. While a task runs it shows a thin progress ring (motion explains: it is working).
- **Panel** (opens from the bubble, `shapes.extraLarge` 28dp card, `card` color, 300dp wide): a filled pill text field with no outline "What should I do?", **Go** (primary) / **Stop** (red only while running), one status line (`bodySmall`, 2 lines max) like "Step 3 · Tapping 'Search'". Risky step: the status line becomes "Tap 'Send'?" and the buttons become **Allow** / **Stop**.
- The panel hides itself while an action runs so it never covers the target, and comes back when the task ends or needs the user.
- Haptics: Go = Confirm, Stop = Reject, done = Confirm.
- All strings in `res/values/strings.xml` (English only in v0; add languages later the ReadFirst way).

## Brand mark
`WispMark` (`core/designsystem/component/WispMark.kt`, same shape as `ic_launcher_foreground.xml`): one bold rounded pointer, white on black. Used for the launcher icon, the floating bubble, the panel header and the example rows; the on-screen action cursor uses the same pointer shape in the brand colour.
