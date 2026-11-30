# Testing

## Automated (run on every change)

| Suite | Command | Last result |
|---|---|---|
| Kotlin core | `cd android && ./gradlew :core:test` | 28/28 pass (2026-11-30, cloud, 0.5.0) |
| Watch lint + build | `cd android && ./gradlew :wear:lintDebug :wear:assembleRelease` | 0 errors, APK 2.3 MB (2026-11-30, 0.5.0) |
| Watch screenshots | `cd android && ./gradlew :wear:testDebugUnitTest` (PNGs in `wear/build/screenshots`) | Home, Remote, Settings at 192 dp; Home, Remote, Trackpad, Settings at 227 dp render and fit (2026-11-30) |
| Mac app build | `cd mac && ./scripts/build-app.sh` | Builds and runs on Kamal's Mac, 0.5.0 + a2a069e (2026-11-30, Command Line Tools) |
| Phone lint + build + screenshots | `cd android && ./gradlew :phone:lintDebug :phone:assembleRelease :phone:testDebugUnitTest` | 0 errors; Home, Remote, Trackpad, Settings, Pair, Diagnostics render at 412 × 915 dp, Home and Remote at 360 × 740 dp (2026-11-30, 0.6.0) |
| Swift core | `cd mac && swift test` | Not yet run: needs the Mac (no Swift toolchain in the cloud build box) |

Kotlin coverage: X25519 (RFC 7748) and HKDF (RFC 5869) vectors; cross-platform protocol vectors
(also asserted by the Swift suite); record replay/tamper rejection; over real loopback TCP to an
independent fake Mac: pairing with matching codes, 500 alternating key presses arriving exactly once
and in order, 2000 sub-pixel moves summing exactly after coalescing, ping RTT, link drop → Mac
releases held button → watch reconnects with nothing replayed, stop() sends RELEASE_ALL, forgotten
watch → re-pair prompt, forged key rejected, pairing closed/declined; gesture recogniser (tap,
double tap, slow double tap, move without jump, lift and re-place, long press, tap-drag, tap-hold-drag,
cancel during drag, two-finger scroll and tap); acceleration curve.

## Bluetooth HID experiment (v0.1, needs the watch and Mac)

1. Watch: Wrist Deck → Settings → **Bluetooth HID lab** → **1 · Start**, allow the Bluetooth permission.
2. Note the status line. *HID Device profile not offered* or *did not start* = unsupported: stop here.
3. **2 · Discoverable**, then on the Mac: System Settings → Bluetooth → find the watch → Connect.
4. If it connects, open TextEdit and tap **Send →** and **Send space**; tap **Move circle**.
5. Record: does pairing succeed, does the phone stay connected, do keys/mouse work, *Send report time*.
6. Logs: `adb logcat -s WristDeckHID` (paste them into the project thread).

| Date | Result |
|---|---|
| – | not run yet |

## Hardware acceptance (v0.2–v1.0)

Run with the Mac app open and the watch on the same Wi-Fi. Record results in the table below.

1. **Presses**: open TextEdit, press → 300 times at varied speed; count characters moved (cursor
   position) or use a key-counter page. Expect exactly 300, no stuck keys.
2. **Alternating**: rapid ← → ← → for 30 s in Keynote; no skipped or doubled slides.
3. **Presentation**: Keynote, PowerPoint, Google Slides (browser, presenting), Preview PDF.
4. **YouTube**: Space toggles play (player focused), arrows seek 5 s.
5. **Trackpad**: smooth slow motion, fast traversal across the screen, click, double click a Finder
   file, drag a window, right click, scroll a long page, bezel scroll.
6. **Multiple displays**: move across the boundary both ways; cursor never gets stuck off-screen.
7. **Held input**: start a drag, turn off watch Wi-Fi (or walk away) → Mac releases within 4 s.
8. **Reconnect**: Mac sleep/wake, Wi-Fi off/on, app restart; time to reconnect (Diagnostics).
9. **Screen timeout**: with keep-awake off, let the watch dim during Remote; next press still works after wake.
10. **Battery**: 30 min of Remote with keep-awake on; note battery % before/after.

### Latency measurement

- Watch → Settings → Diagnostics → **Ping ×100**. Report RTT p50/p95 and Mac inject p50/p95.
  One-way network latency ≈ RTT / 2.
- End-to-end (touch → pixels): film the watch and Mac screen together with a phone in 240 fps
  slow-motion, tap → in TextEdit 20 times, count frames from finger contact to the cursor moving
  (each frame ≈ 4.2 ms). This includes the Mac display's refresh (up to 8–16 ms).

| Date | Test | Result |
|---|---|---|
| – | – | not run yet |
