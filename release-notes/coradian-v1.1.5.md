# Coradian v1.1.5

**The screen takes touches again.**

A one-bug hotfix. v1.1.4 put the home screen behind a transparent layer: the drawer's
scrim was always composed, and it was only switched off — not removed — while the drawer
was closed. A Compose `clickable` that is disabled still claims the pointer, so every tap,
every long press and every scroll on home ended on an invisible 292 dp layer that did
nothing with them. The app was not frozen; nothing underneath it could be reached.

## What was wrong

- **The scrim was always there.** `VaultDrawer` drew a `fillMaxSize()` box over the whole
  app in every state, with its alpha driven to 0 when the drawer was closed. An invisible
  layer is still a layer, and `Modifier.clickable(enabled = false)` keeps its pointer
  input node: it consumes the down event instead of letting it fall through to the screen
  below.
- **The swipe ran the wrong way.** `progress` is 0 when the drawer is open and 1 when it is
  off screen to the left, so a rightward drag has to *subtract* from it. v1.1.4 added the
  drag, which pushed a closed drawer against the 1 end of its clamp: the edge swipe could
  only ever move the drawer when it was already open.

## What changed

- **Nothing of the drawer is composed while it is closed.** The scrim and the drawer are
  both built only while `open`, a finger is down on them, or any part of the drawer is
  still on screen, so a closed app has no overlay left to swallow a touch. The scrim's
  `clickable` is not "disabled" any more — it is attached only while the drawer is open
  and a tap on it should close the drawer.
- **The swipe subtracts.** `DrawerMotion.afterDrag` turns a rightward drag into a smaller
  progress, clamped to `0..1`: a closed drawer follows the finger out, an open one follows
  it back in, and dragging past either end stops there.
- **The finger's position is its own.** The drag is accumulated inside the gesture instead
  of being read back from the animatable after a launched `snapTo`, so a fast swipe no
  longer reads a stale progress and jitters.
- `DrawerMotion` holds the four decisions (where the drawer starts, what a drag does,
  which way a release settles, whether anything is still on screen) and is covered by ten
  unit tests, so the sign of that drag is now pinned by a test rather than by the eye.

Nothing else moved: the Vulkan backend, the JNI ABI (4), the vault, the agent and the
arm64-only packaging are as they were in v1.1.4.

Verified: `:app:testDebugUnitTest` (271 tests, 0 failures), `:app:lintDebug` (0 errors),
`:app:assembleRelease`, `apksigner` — certificate SHA-256
`1a5e1aec517513901bbee5683f7ae4bc500ca7e3567c95bf9eacdfa8a6d59e6e`, the same key as
v1.0.0–v1.1.4.

- APK: `coradian-v1.1.5.apk` — 28,326,672 bytes
- SHA-256: `c17a23faddb9a84e86dfa92ea90c9dfc4dd555eb466da46cbdfdf645990101f8`

## Honest limits

- **No arm64 device was available for a runtime check.** The layer that ate the touches is
  gone from the composition when the drawer is closed, and the drag arithmetic is tested on
  the JVM, but "the glass responds under a thumb" was not observed by this build.
- Still arm64-v8a only, still Android 8.0+, still one model at a time.
