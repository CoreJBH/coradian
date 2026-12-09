# Coradian v1.1.11

**The launch mark is whole again. `drawAppMark()` has been drawing the back card from x 36
since v1.0.0 while `ic_launcher_foreground.xml` draws it from x 30, so the splash showed a
thin lid instead of a second card — and it measured the mark from the gap's rectangle
(44.4 × 60.2) instead of from what the mark actually paints (48 × 58), which left the mark
slightly small and off-centre. Both are fixed; the splash mark is now the launcher icon,
drawn by the same numbers.**

## What changed

**1. The back card starts where the vector starts it** (`SplashScreen.kt`)

- `rounded(36f, 25f, 70f, 75f, 6f)` → `rounded(30f, 25f, 70f, 75f, 6f)`. In the vector,
  `M36,25` is the start of the top-left corner arc on a rectangle whose left edge is x 30;
  reading it as the edge made the card 34 wide instead of 40 and removed the 6-unit strip
  that shows behind the front card. The left strip is the whole of the layered look at
  splash size, so what was left was one flat card with a thin lid on top of it.
- The gap (`35.8 … 80.2`, `30.8 … 85.2`, r 7) is unchanged; it only ever removes pixels, so
  it never belonged in the bounding box.

**2. The mark is centred on what it paints**

- Bound box `x 30–78, y 25–83` (`markWidth = 48`, `markHeight = 58`) instead of the gap's
  `x 35.8–80.2, y 25–85.2` (`44.4 × 60.2`). `ASPECT` follows: `48 / 58` instead of
  `44.4 / 60.2`, so at the splash's 132 dp the box is 109.2 dp wide (218 px at 2x) rather
  than 97.4 dp (195 px), and the drawn height is the full 132 dp rather than 128.8 dp.
  That is the same box `tools/generate-icons.py` has always used for the legacy PNGs
  (`BACK_CARD = (30, 25, 70, 75, 6)`).
- The three shapes and the box are now named constants on `AppMark`
  (`BACK_*`, `GAP_*`, `FRONT_*`, `LEFT/TOP/RIGHT/BOTTOM/WIDTH/HEIGHT/ASPECT`) and
  `drawAppMark()` reads them, so the Kotlin and `AppMarkTest` cannot drift apart the way the
  Kotlin and the vector did. `AppMark.frame(width, height)` is the whole placement
  (`scale`, `left`, `top`), a pure function the test can call.
- `AppMark` is drawn only on the splash — no settings or about screen uses it — and the
  system's own Android 12+ splash keeps using `@drawable/ic_launcher_foreground`, so the
  hand-over from the system window to this screen now has nothing to redraw on any size.

**3. Version**

`versionCode 13`, `versionName 1.1.11`. README badge follows.

## Verified

- `:app:testDebugUnitTest` — **296 tests, 0 failures** (v1.1.10: 287). The 9 new ones are
  `ui/AppMarkTest.kt`: the box is the tight box of the three shapes, the back card keeps its
  drawn left edge of 30, the gap never enlarges the box, the aspect is 48 × 58, a tall and a
  wide canvas each fit one axis and centre the other, nothing the mark draws lands outside
  the canvas at 132 dp at any density, one axis is always filled exactly, and the mark keeps
  its proportions at every canvas size.
- `:app:lintDebug` — **0 errors, 25 warnings** (unchanged from v1.1.10).
- `:app:assembleDebug` — `coradian-v1.1.11-debug.apk`, **23,025,068 bytes**, SHA-256
  `fa0db772c0d5c05fc14a3bb4a266c328ebce99744ad2d8247c58f08b307b7f2a`;
  `aapt2 dump badging`: `versionCode='13' versionName='1.1.11'`. All 132 entries and every
  `.so` offset are identical to v1.1.10's debug APK except `classes5.dex` (+3,100 bytes).
- **Geometry measured off renders of both versions** (412 × 915 dp at 2x, the real layout
  numbers; renders, not captures):
  - v1.1.10 — back card painted **148 × 46 px** (a 34 × 10 icon-unit sliver) starting at the
    canvas' left edge; canvas 195 × 264 px, with 10 px empty at the right and 10 px at the
    bottom.
  - v1.1.11 — back card painted **182 × 226 px** = 40 × 50 icon units at x 30–70, y 25–75,
    i.e. the vector's own rectangle; canvas 218 × 264 px, filled exactly on both axes.
  - `coradian_v1111_preview/mark_before_after.png` (2x side by side),
    `splash_before_v1.1.10.png`, `splash_after_v1.1.11.png`.

## Honest limits

- **No arm64 phone or emulator was available to this build**, so the splash was not looked at
  on a device here. The before/after images are renders of `SplashScreen.kt`'s layout drawn
  from the same numbers the code uses, not screenshots of an installed build.
- The mark gets about 12% wider on screen (195 → 218 px at 2x) and 4% taller (128.8 → 132 dp
  of drawing). That is the bug going away, not a design change: the height was always asked
  for as 132 dp and is now painted at 132 dp, with the width following the real 48 : 58
  aspect of the two cards.
- The debug APK is debug-signed and is not the release artifact. A signed release needs the
  release key on the builder's side (`keystore/keystore.properties` or the `CORADIAN_*`
  variables), which this build host does not hold.
