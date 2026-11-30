# Product

Wrist Deck makes a Galaxy Watch 7 feel like a physical wireless presentation remote and trackpad
for a Mac. Priorities, in order: very low latency, reliable connection, excellent gestures,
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

Nothing-style system shared with Kamal's other wrist apps:

- True black with a faint dot grid; no gradients, shadows or decorative animation.
- **Doto** (dot-matrix) for numbers and short titles: pairing code, latency figures, screen titles.
- **Space Mono** for small uppercase labels and buttons; **Space Grotesk** for body text.
- White pill primary buttons (black text); outlined dark secondary buttons; remote keys invert to white while pressed.
- Pill switches with a sliding dot for on/off settings.
- Glyph-style dot rings for status: all dots lit = ready, alternate dim dots = connecting, red centre = needs attention.
- One colour, Nothing crimson (#D71921), used only for attention (offline, errors, Accessibility missing, input off).
- Subtle haptics. Visual work never sits on the input path: fonts and grids are drawn once and cached.

Fonts are bundled under the SIL Open Font License (docs/OFL-*.txt).
