# Changelog

## 0.6.0 — 2026-11-30

Android phone app. No protocol changes; existing pairings keep working.

- Phone app (`android/phone`, package `app.wristdeck.phone`): Home, Remote, Trackpad, Settings, Pair,
  Diagnostics and Bluetooth HID lab in the Nothing OS 5.0 system. Remote has tall ← / → halves, a wide
  Space key and optional volume-key slide control; Trackpad has a large surface and hold-able Left / Right
  buttons, and blocks the Back edge swipe inside the surface.
- Shared Android library (`android/shared`): link, pairing storage, settings, haptics, Bluetooth HID and
  the design tokens moved out of the watch app so both apps use one copy. Watch behaviour unchanged.
- Mac: several paired devices can be connected at once (watch and phone), so they no longer replace
  each other's session. Menu copy now says devices instead of watches.
- Tests: phone screenshot test at 412 × 915 dp and 360 × 740 dp.

## 0.5.0 — 2026-11-30

Nothing OS 5.0 pass, shared with Kamal's other wrist apps. No behaviour, protocol or input-path changes.

- Fonts: Geist (titles, body) and Geist Mono (numbers) replace Space Grotesk and Space Mono; Doto is kept
  for one hero numeral per screen. All OFL.
- Watch: #1B1B1B surfaces with hairlines on pure black, dot-grid background removed, single status dot
  (white / breathing / red), sentence-case buttons, Settings behind a three-dot button so Home fits 192 dp,
  setting cards stack their label above the steppers, 48-dot Glyph bezel ring on the trackpad (lit while
  dragging), 100 ms cubic-bezier(0.2, 0, 0, 1) motion, no haptic on plain trackpad taps.
- Mac menu: same tokens, cards instead of divider lines, breathing status dot while waiting, Doto only for
  the pairing code or inject p50, red only for Accessibility missing and Remote input off.
- Tests: Robolectric screenshot test renders Home, Remote, Trackpad and Settings on round 192 dp and 227 dp.

## 0.4.0 — 2026-11-30

Design pass to match the shared Nothing-style system. No behaviour or protocol changes.

- Watch: dot-grid background, Doto / Space Mono / Space Grotesk fonts, Glyph dot-ring status, white pill primaries, inverting remote keys, pill switches, dotted edge ring while dragging, crimson red only for attention.
- Mac menu: same fonts, dot grid, Glyph status ring, pill buttons and switches, Doto pairing code and latency figures. Fonts bundled in the app (`Contents/Resources/Fonts`).

## 0.3.0 — 2026-11-30

First build. Not yet run on the physical watch or Mac.

- Wear OS app: Home, Remote, Trackpad, Settings, Pair, Diagnostics, Bluetooth HID lab.
- Transport abstraction (`InputTransport`) with two implementations: encrypted TCP to the Mac app, and Bluetooth HID.
- Protocol v1: X25519 pairing with 6-digit numeric comparison, mutually authenticated sessions, AES-256-GCM records with replay protection.
- macOS menu-bar companion: Bonjour listener, CGEvent keyboard/mouse/scroll injection with multi-display clamping, Keychain-stored pairings, revoke, input kill switch, Accessibility status, launch at login, latency diagnostics.
- Tests: 28 Kotlin tests (crypto RFC vectors, cross-platform protocol vectors, 500-press loopback, coalescing, reconnect/release, gestures); Swift tests for the same vectors and the server state machine.
