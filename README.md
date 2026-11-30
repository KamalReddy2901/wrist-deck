# Wrist Deck

Turns a Galaxy Watch 7, or any Android phone (Android 13+), into a wireless presentation remote
and trackpad for a Mac.

- **Remote**: ←, → and Space as real keyboard events (Keynote, PowerPoint, Google Slides, PDF viewers, YouTube…).
- **Trackpad**: relative cursor, tap to click, double tap, tap-and-drag, long press or two-finger tap for right click, two-finger or bezel scroll.

Three parts: a Wear OS app (`android/wear`), an Android phone app (`android/phone`) and a small
macOS menu-bar companion (`mac/`) that receives
input over an encrypted local-network link and posts it with Core Graphics. An experimental
Bluetooth HID mode (watch acts as a Bluetooth keyboard/mouse, no Mac app) is in the watch's
*Settings → Bluetooth HID lab*; see [ARCHITECTURE.md](ARCHITECTURE.md) for why it is not the default yet.

## Install on the Mac (Apple Silicon, macOS 13+)

Needs Xcode or the Command Line Tools (`xcode-select --install`).

```sh
cd mac
swift test                 # protocol + crypto tests, including vectors shared with the watch
./scripts/build-app.sh     # builds mac/dist/Wrist Deck.app
open "dist/Wrist Deck.app"
```

1. A watch icon appears in the menu bar. Allow **Accessibility** when asked (System Settings →
   Privacy & Security → Accessibility → Wrist Deck on). Without it macOS silently drops the keys.
2. If macOS asks to allow incoming connections or local network access, click **Allow**.
3. Optional: move the app to /Applications and tick *Launch at login*.

An ad-hoc signed build loses its Accessibility grant on every rebuild: toggle Wrist Deck off and
on again in the Accessibility list after rebuilding.

## Install on the watch

Build: `cd android && ./gradlew :wear:assembleRelease` → `wear/build/outputs/apk/release/wear-release.apk`
(sideload build, signed with the local debug key).

Wireless ADB (watch and Mac on the same Wi-Fi):

1. Watch: Settings → About watch → Software → tap *Software version* 5 times (Developer options on).
2. Watch: Settings → Developer options → **ADB debugging** on, **Wireless debugging** on.
3. Wireless debugging → **Pair new device**. Keep that screen open; it shows a 6-digit code and an
   `IP:port`. That port is only for pairing, and the code expires when the screen closes.
4. Mac, immediately: `adb pair <IP>:<pairing port> <code>`
5. Back on the Wireless debugging screen, note the **other** `IP:port` and run `adb connect <IP>:<port>`.
6. `adb install -r wear-release.apk`

If `adb pair` reports a protocol fault, the code or port went stale: reopen *Pair new device* and
run step 4 within a few seconds. If install says signatures don't match, `adb uninstall app.wristdeck` first.

## Install on an Android phone

Build: `cd android && ./gradlew :phone:assembleRelease` → `phone/build/outputs/apk/release/phone-release.apk`
(package `app.wristdeck.phone`, sideload build signed with the local debug key).

Phone: Settings → About phone → tap *Build number* 7 times, then Developer options → **USB debugging**
(or **Wireless debugging**, paired the same way as the watch). Then `adb install -r phone-release.apk`.
With both the watch and the phone connected, pick one with `adb -s <serial> install -r …` (`adb devices`
lists serials).

## Pair

1. Mac: menu-bar icon → **Pair new device** (pairing stays open for 2 minutes).
2. Watch or phone: open Wrist Deck → tap **Remote** (or Settings → Mac). Your Mac appears; tap it.
   If it doesn't, choose *Enter IP address* (Mac: System Settings → Wi-Fi → Details → IP address).
3. Both screens show the same 6-digit code. Click **Allow** on the Mac.

From then on the device reconnects by itself whenever the app is open. Pair the watch and the
phone separately; both can stay connected to the Mac at the same time.

## Use

- Home: **Remote** or **Trackpad**; the three-dot button below opens Settings. The dot at the top is the
  link: solid white = ready, breathing = connecting, red = needs attention (offline, Accessibility off or
  input off on the Mac).
- Leave a control screen with the watch's **Back** key, or long-press the status label at the top.
  Swipe-to-close is disabled so trackpad strokes can't close the app mid-presentation.
- Remote buttons fire on touch-down. *Keep screen on* is on by default while the remote is open.
- Trackpad: see [PRODUCT.md](PRODUCT.md#trackpad-gestures). Speed, acceleration and scroll are in Settings.
- Phone: big ← / → halves and a wide Space key; volume up / down also change slides while the remote
  is open (Settings → *Volume keys change slides*). The trackpad fills the screen with **Left** and
  **Right** buttons under it that you can hold while dragging with another finger. Back is the system
  Back gesture; the trackpad blocks edge swipes inside its area.
- Mac menu: **Remote input** switch disables all input instantly; **Remove** revokes a device.

## Troubleshooting

| Symptom | Fix |
|---|---|
| Watch says *Looking for <Mac>* | Same Wi-Fi? Mac awake and Wrist Deck running? Guest/office networks often block device-to-device traffic: use a phone hotspot for both. |
| Connected but nothing happens | Accessibility for Wrist Deck is off (re-toggle after rebuilds), or *Remote input* is off. |
| Keys go to the wrong place | Keys go to the focused window. Click into the presentation or player first. |
| *Mac forgot this watch* | The watch was removed on the Mac. Pair again. |
| Laggy cursor | Settings → Diagnostics on the watch. RTT p95 above ~40 ms means Wi-Fi trouble: move closer to the router, or use the 5 GHz band. |

## Tech stack

- **Watch and phone**: Kotlin, Jetpack Compose (Compose for Wear OS 1.7.2 on the watch), shared `android/shared` module for the link and design. Package `app.wristdeck` (watch) and `app.wristdeck.phone`.
- **Mac**: Swift, SwiftPM, AppKit + SwiftUI menu-bar app, CryptoKit, Core Graphics events, Network.framework with Bonjour (`_wristdeck._tcp`).
- **Link**: persistent TCP on port 47820, X25519 pairing with a 6-digit code, AES-GCM encrypted records. See [PROTOCOL](docs/PROTOCOL.md).

Docs: [PRODUCT](PRODUCT.md) · [ARCHITECTURE](ARCHITECTURE.md) · [PROTOCOL](docs/PROTOCOL.md) · [TESTING](TESTING.md) · [ROADMAP](ROADMAP.md) · [CHANGELOG](CHANGELOG.md) · [AGENTS](AGENTS.md)
