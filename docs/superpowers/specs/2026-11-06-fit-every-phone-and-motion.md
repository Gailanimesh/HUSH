# Fit every phone, and premium motion

Date: 2026-11-06. Branch: `feature/fit-every-phone-and-motion`, which builds on PR #5.

This change has two goals:

1. **Fit:** Hush must look right and stay usable on every phone shape and navigation style.
2. **Motion:** Hush gets one calm, premium motion language. It should feel "smooth as butter" without becoming noisy.

The evidence comes from a code audit of every screen: 151 unique findings (4 critical, 55 major, 92 minor) and 35 motion opportunities. It lives in the git-ignored work folder `.superpowers/sdd/2026-11-06-fit-and-motion/`:
- `audit-digest.md`: every finding, with file:line, the problem, the configs that trigger it, and the fix.
- `motion-opps.md`: the motion opportunities, numbered M00 to M34.
- `audit.json`: the raw audit, which includes the design-language summary.

## The phone matrix (every screen must pass)

- **Navigation:** gesture handle; 2-button pill (Android 9); 3-button bar. In landscape on phones, the 3-button bar sits on the left or right edge.
- **Cutouts:** none, centre punch-hole, corner hole, tall notch, double. In landscape the cutout moves to a side edge.
- **Widths:** 320 dp up to 1280 dp (small phones, standard phones, large phones, foldables, tablets). Heights: down to about 560 dp in portrait and about 320 dp in landscape.
- **Text and display size:** font scale 0.85 to 2.0; bold text; display size from smallest to largest.
- **Theme:** light and dark, with the in-app theme setting differing from the system setting.
- **Keyboard:** open on every screen that has a text field.
- **Android versions:** 8.0 (API 26) to 17 (API 37). Edge-to-edge is enforced only from API 35.
- **Reduce motion:** animator scale 0, or "Remove animations".

## Layout rules

1. **Insets.** Every edge-to-edge surface pads interactive content with `WindowInsets.safeDrawing` on every side it touches. `safeDrawing` covers the system bars and display cutouts. On screens with a text field, the keyboard (`ime`) is handled where that field's container needs it.
   - Backgrounds may bleed under the bars. Touch targets and text may not.
   - In landscape this means horizontal insets matter too (side navigation bar, side cutout).
2. **The FAB** gets the end-side inset. Material3 1.3.1's Scaffold does not move it inward.
3. **Content width.** On wide windows, cap reading and control columns at 640 dp and centre them. Use a single helper for this.
4. **No fixed stacks that can starve.** Any screen whose fixed parts can exceed the window height must scroll, or switch layout.
   - **Map picker:** in landscape or short windows, the map goes on the start side and the card becomes a scrollable side panel (360 to 420 dp wide). In portrait, the card scrolls inside a height cap, so the map always keeps at least about 40% of the height.
   - **Alarm screen:** scrollable. In landscape, two columns: the ripple on the start side, text and actions on the end side. The actions must never be clipped.
   - **Editor sheets:** the primary action (Save / Start trip) lives in a fixed bottom bar outside the scroll. That bar is padded by the navigation bar and the keyboard. Delete stays in the scroll body.
5. **Text never clips mid-glyph.**
   - Single-line labels get an ellipsis or a size that fits. Segmented-control labels may wrap to two lines and the control grows.
   - The radius options keep their units ("1 km", not "1").
   - Long names get an ellipsis wherever a line limit exists.
6. **Touch targets** are at least 48 dp.
7. **Contrast.** Raised surfaces inside sheets must be visible against the sheet (slider inactive track, coordinates box, segmented track). Use the next surface step up.
8. **System bar icons** follow Hush's in-app theme, not the system theme, in every window: the activity, the sheets, the picker and the alarm.
9. **Back on the alarm** never hides a ringing alarm. Back acts like "I'm awake" or is consumed. The volume and power keys keep working.
10. **State survives recreation** (rotation, fold, split-screen resize). The open editor, its draft and the open picker survive. The picker may reopen at its last camera position.

## Motion language: "House lights down"

Motion feels like lights dimming in a theatre. It is calm, deliberate and confident. There is no bounce except in one place, the map pin landing. Everything related finishes together.

### Tokens (`ui/theme/Motion.kt`)

- **Durations:**
  - Quick 150 ms: colour and alpha.
  - Medium 280 ms: content swaps.
  - Calm 450 ms: sheet-sized moves.
  - Hero 700 ms: the ringer conductor, matching the existing SoundGlyph fold.
- **Easings:**
  - EmphasizedDecelerate `CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)` for arrivals.
  - EmphasizedAccelerate `CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)` for exits.
  - FastOutSlowIn for state changes.
- **Springs:**
  - Settle `spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow)` for size and placement.
  - Land `spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium)`, for the map pin only.
- **Reduce motion:** helpers such as `hushTween(...)` and `hushSpring(...)` return `snap()` under reduce motion. `LocalReduceMotion` becomes live: a ContentObserver on `ANIMATOR_DURATION_SCALE`, plus `ValueAnimator.areAnimatorsEnabled()`.
  - Infinite or ambient effects get a deliberate static frame.
  - MapLibre camera moves fall back to `moveCamera`, and map paint transitions are set to 0 ms.
  - Never choreograph with `delay()`. Use `delayMillis` in specs instead.

### Signature moments (from motion-opps.md)

- **App-wide:**
  - M00 the tokens.
  - M01 per-frame reads move out of composition.
  - M16 a sliding segmented thumb.
  - M17 animated chip colours.
  - M18 `HushPrimaryButton`, with a subtle press-scale of 0.97 and smooth enabled/disabled colour.
  - M19 press feedback clipped to shape.
- **Launch:** M02, the splash mark breathes out into the dashboard hero.
- **Dashboard:**
  - M03 the theme change cross-fades instead of snapping.
  - M04 the ringer state change is conducted on the 700 ms clock: glyph, colour, background and headline together, with the headline a polite live region.
  - M05 the trip strip enters and leaves.
  - M06 the setup card animates between steps.
  - M07 one tab indicator slides and morphs colour between tabs.
  - M08 tab content uses fade-through.
  - M09 the FAB morphs between tabs and states.
  - M10 list items insert, delete and reorder with `animateItem`.
  - M12 row state changes.
  - M13 the "you" dot glides.
- **Editors:**
  - M11 the sheet slides away on save or delete, using hide-then-callback.
  - M14 the sheet-to-picker hand-off.
  - M15 notices appear with expand plus fade.
- **Picker:**
  - M20 a window animation that slides up with a fade, replacing the dialog pop.
  - M21 the pin lifts while dragging and lands on rest, with the Land spring.
  - M22 the ring blooms, and the radius change is eased.
  - M23 calmer camera moves (longer, eased).
  - M24 suggestions enter.
  - M25 card text cross-fades.
  - M26 buttons cross-fade.
- **Nearby:**
  - M27 the scan button and progress.
  - M28 results stream in with `animateItem`.
  - M29 results dissolve when invalidated.
  - M30 empty states.
- **Alarm:** M31 the arrival choreography (under 600 ms, never delaying the actions), M32 eased ripple rings, M33 starting window and exits.
- **Not doing:** M34, shared-element transitions from rows into editors. The current structure can't support it.

### Performance budget

- No allocations or `.value` reads in composition for per-frame animations. Read in `drawBehind`/`graphicsLayer` lambdas or use `Modifier.offset { }`.
- Animate `graphicsLayer` properties (alpha, translation, scale) rather than layout where possible.
- Lazy lists keep stable keys.
- Target 0% janky frames on a mid-range phone (`dumpsys gfxinfo`) for tab switches, sheet open and close, the picker open, and list inserts.

## Tasks (in order, one commit each)

1. **Foundation:**
   - `Motion.kt` tokens and helpers, with live reduce motion.
   - Inset and content-width helpers.
   - `HushPrimaryButton`.
   - `SegmentedChoice`: sliding thumb, labels that wrap, contrast on sheets.
   - Chips: animated, with an ellipsis for long text.
   - SoundGlyph per-frame reads out of composition.
2. **Dashboard:**
   - Every dashboard finding: side insets, cutouts, the FAB inset, tablet content width, the hero, the setup card, the trip strip, rows, the snackbar, `rememberSaveable` state.
   - Motion M02–M10, M12, M13, M19.
3. **Editor sheets:**
   - Every editor finding: the fixed bottom action bar, the sheet top versus the status bar, bar icons following the in-app theme, contrast, the use-my-location overwrite bug, state survival.
   - Motion M11, M14, M15.
4. **Nearby:**
   - Every Nearby finding: insets, content width, radius labels with units, the spinner on the disabled button, rows.
   - Motion M27–M30.
5. **Map picker:**
   - Every picker finding: the landscape/short two-pane layout, the scrollable card with a height cap, the suggestion overlay bounded by the keyboard, cutouts, attribution placement.
   - Motion M20–M26.
6. **Alarm screen:**
   - Every alarm finding: scroll, the landscape two-column layout, Back, the API 26–28 nav scrim, the starting window, long names.
   - Motion M31–M33.
7. **Permissions and states:**
   - The location dead end, notifications or channel off, the full-screen-intent card resurfacing when a trip is armed.
   - The picker messages for zero results and offline.
8. **Device matrix pass:**
   - Screenshot every screen and state on the emulator matrix: API 37, 30 and 28 images × navigation modes × sizes × font scales × cutouts × themes × orientation.
   - Then the real Realme phone.
   - Fix what fails. Measure jank with `gfxinfo`.

Each task:
- writes unit tests for the pure logic it adds;
- keeps `testDebugUnitTest lintDebug assembleDebug` green;
- gets an independent review before the next task starts.
