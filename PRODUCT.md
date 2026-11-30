# Product

Wrist Deck makes a Galaxy Watch 7 (or an Android phone) feel like a physical wireless presentation
remote and trackpad for a Mac. Priorities, in order: very low latency, reliable connection, excellent gestures,
simplicity, premium industrial design, low battery use. Responsiveness beats visual effects.

## Version 1 scope (only these)

1. **Presentation and keyboard controls**: ←, →, Space as ordinary key events.
2. **Wireless trackpad**: relative pointer with clicks, drag and scroll.

Out of scope unless requested: media dashboards, app launchers, AI, automation, macros, cloud.

## Remote

- Two large arrow buttons and a wide accent Space (play/pause) button, symmetric for either wrist.
- Fires on touch-down; exactly one key press per touch; 70 ms bounce guard; haptic after send.
- Mac posts key-down and key-up together, so a key can never stick.
- Pressing while disconnected gives an error buzz and sends nothing, and nothing is queued for later.
- Optional: keep screen on (default on), bezel turns change slides (default off).

## Phone app

Same two tools, same Mac app, protocol and pairing; device-agnostic (Android 13+, tested in layout
at 360 × 740 dp and 412 × 915 dp).

- Remote: two tall ← / → halves and a full-width Space key, all firing on touch-down. Volume up = →,
  volume down = ← while the remote is open (on by default; key repeats ignored; the volume never changes).
- Trackpad: a large surface with the same gestures as the watch (bezel scroll aside), plus Left and
  Right buttons that send button-down on touch and button-up on release, so you can hold one and drag.
  The outline lights white while a drag is held.
- Settings, pairing, diagnostics and the Bluetooth HID lab match the watch.

## Trackpad gestures

| Gesture | Result |
|---|---|
| One finger moves | Cursor moves (velocity-based acceleration, fractions kept) |
| Tap | Left click, sent on lift without waiting |
| Tap, tap | Double click (triple works too) |
| Tap, then touch and move (or hold ~0.2 s) | Drag until lift (a dotted Glyph ring circles the screen while dragging) |
| Press and hold still 0.5 s | Right click |
| Two-finger tap | Right click |
| Two fingers move | Scroll (natural direction; reversible) |
| Rotate bezel | Scroll vertically |

Lifting and re-placing the finger never moves the cursor. Any cancelled touch releases a held button.

## Design

Nothing OS 5.0 system shared with Kamal's other wrist apps (tokens in `ui/Components.kt` and
`mac/Sources/WristDeck/Theme.swift`):

- Pure black (#000000) with #1B1B1B surfaces and a 12 % white hairline. No shadows, gradients, blur or
  dot textures; whitespace separates groups instead of dividers.
- Text is white at 100 % (primary), 50 % (secondary) and 18 % (disabled).
- **Geist** for titles and body (titles 600, sentence case). **Geist Mono** for numbers and values.
  **Doto** only for the one hero numeral on a screen: the pairing code, or round-trip p50 on Diagnostics
  (on the Mac, inject p50 unless the pairing code is showing).
- Uppercase only for small kickers: Geist 500, +0.10 em, 50 % white.
- Active and pressed states invert: white fill, black content. Primary buttons are white pills; secondary
  are #1B1B1B pills; Settings sits behind a hairline three-dot circle on Home. Primaries are never red.
- One red, #D71921, used 0–2 times per screen and only for needs-attention states: offline, Accessibility
  missing, Remote input off, Forget Mac.
- Dots encode status only. Status dot: solid white = ready, breathing white = connecting, red = attention.
  On the trackpad a 48-dot Glyph ring sits at the bezel, unlit at 14 % and fully lit while a drag is held.
- Motion is 100 / 200 / 300 ms on cubic-bezier(0.2, 0, 0, 1), never bouncy, always interruptible.
- Touch targets are at least 48 dp; layouts are checked on 192 dp and 227 dp round screens.
- Haptics only where the outcome isn't visible: key sent or failed, right click, start of a drag.
- Visual work never sits on the input path: the ring and glyphs are drawn once and cached, and remote keys
  fire on touch-down before any animation.

Fonts are bundled under the SIL Open Font License (docs/OFL-*.txt).
