# Coradian v1.1.12

**The app no longer opens with a keyboard. `adjustResize` was the only soft-input mode on
`MainActivity`, which leaves the window's IME state UNSPECIFIED — so the window came to the
front carrying whatever the IME was doing last, and with the home screen's input pill still
holding focus from the previous visit, the keyboard could be on screen before the splash had
finished. The window now says `stateAlwaysHidden|adjustResize`, and the first frame drops the
IME once as well. A tap on any field still opens the keyboard, exactly as before.**

## What changed

**1. The window keeps the IME down when it is brought to the front** (`AndroidManifest.xml`)

- `android:windowSoftInputMode="adjustResize"` → `"stateAlwaysHidden|adjustResize"`.
  `adjustResize` sets the *adjust* half of the mode and leaves the *state* half UNSPECIFIED,
  and with UNSPECIFIED the system is free to bring the previous IME state back with the
  window. `stateAlwaysHidden` is the state flag that says: when this window comes to the
  front, the keyboard is not up.
- `adjustResize` is kept, not replaced: the input pill and the note editor pad themselves
  with `imePadding()`, which only has the right height if the window still resizes for the
  IME the user did ask for.
- Nothing else was added to the manifest: still one permission (`INTERNET`), one activity,
  one provider.

**2. The launch path drops the IME once** (`CoradianApp.kt`)

- `LocalSoftwareKeyboardController.hide()` on the first frame, and again as the splash hands
  over to the home screen (`SplashScreen(onFinished = …)`), for a system that has already
  decided to show the IME before the window flag is read. Both calls are no-ops when no IME
  is up, and neither touches focus, so the field's own show request on a tap is unaffected.
- The splash is 820 ms of a full-size field over the home screen, so the hand-over is the
  first moment the home screen is the thing on screen; dropping the IME there is the moment
  the user would otherwise have seen it.

**3. The unused focus requester on the input pill is gone** (`HomeScreen.kt`)

- `HomeScreen` built a `FocusRequester`, passed it into `InputPill`, and attached it to the
  `BasicTextField` — and nothing ever called `requestFocus()` on it. It was dead code, and it
  was precisely the hook a later change would use to focus the pill at launch. Removed:
  `val focus = remember { FocusRequester() }`, the parameter on `InputPill`, the
  `.focusRequester(…)` modifier and the two imports.
- Verified against the rest of the app while there: `TextPromptDialog` is the only place that
  calls `requestFocus()` (140 ms after it opens, because the user just asked to type a title),
  and `NoteScreen`'s editor and the vault search field never request focus — they are focused
  by a tap.

**4. Version**

`versionCode 14`, `versionName 1.1.12`. README badge follows.

## Verified

- `:app:testDebugUnitTest` — **302 tests, 0 failures, 0 errors, 0 skipped** (v1.1.11: 296).
  The 6 new ones are `ui/LaunchKeyboardTest.kt`, which reads `AndroidManifest.xml` as XML
  (namespace-aware, so a typo such as `android:softInputMode` fails here instead of on a
  phone) and the launch composables as source:
  - the launch window declares `stateAlwaysHidden`; it still declares `adjustResize`;
  - the manifest never asks for `stateVisible` or `stateAlwaysVisible`, and the attribute is
    the one the platform reads (`windowSoftInputMode`);
  - `CoradianApp` holds the launch-time `keyboard?.hide()`, and neither `CoradianApp.kt` nor
    `HomeScreen.kt` contains a `requestFocus`;
  - `Dialogs.kt` is the only source file in the app that calls `requestFocus`.
- `:app:lintDebug` — **0 errors, 25 warnings** (unchanged from v1.1.11: 9 `UseKtx`,
  6 `GradleDependency`, 5 `IconLauncherShape`, 2 `NewerVersionAvailable`,
  2 `ModifierParameter`, 1 `ChromeOsAbiSupport`).
- `:app:assembleRelease` — signed with `keystore/coradian-release.jks`, same certificate as
  v1.0.0–v1.1.11.

## Honest limits

- **No arm64 phone or emulator was available to this build**, so the fix was not watched on a
  screen. What is verified is the window flag (read back out of the manifest by a test) and
  that the launch path never asks for focus; the symptom itself was reported on the user's
  phone and could not be reproduced here.
- `stateAlwaysHidden` applies to every "window comes to the front", not only a cold start:
  coming back from the document or voice picker, or from another app, leaves the keyboard
  down even if it was up when the user left. The field keeps its text and its focus, so one
  tap brings it back. That is the trade the request asks for — never open with one — and it
  is the only behaviour change beyond launch.
- The IME is dropped by the app, not prevented at the source: if a future change focuses a
  field programmatically at launch, the keyboard will come back with it. `LaunchKeyboardTest`
  pins the current launch path so that change would have to be deliberate.
