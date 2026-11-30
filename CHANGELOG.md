# Changelog

## 0.3.0 — 2026-11-30

First build. Not yet run on the physical watch or Mac.

- Wear OS app: Home, Remote, Trackpad, Settings, Pair, Diagnostics, Bluetooth HID lab.
- Transport abstraction (`InputTransport`) with two implementations: encrypted TCP to the Mac app, and Bluetooth HID.
- Protocol v1: X25519 pairing with 6-digit numeric comparison, mutually authenticated sessions, AES-256-GCM records with replay protection.
- macOS menu-bar companion: Bonjour listener, CGEvent keyboard/mouse/scroll injection with multi-display clamping, Keychain-stored pairings, revoke, input kill switch, Accessibility status, launch at login, latency diagnostics.
- Tests: 28 Kotlin tests (crypto RFC vectors, cross-platform protocol vectors, 500-press loopback, coalescing, reconnect/release, gestures); Swift tests for the same vectors and the server state machine.
