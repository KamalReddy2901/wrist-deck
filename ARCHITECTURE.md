# Architecture

```
 Galaxy Watch 7 (Wear OS, Kotlin + Compose)                     Mac (Swift, menu bar)
 ┌──────────────────────────────────────────┐                 ┌───────────────────────────────┐
 │ RemoteScreen / TrackpadScreen            │                 │ Server (Network.framework)    │
 │   TrackpadGestures, PointerAcceleration  │                 │   Bonjour _wristdeck._tcp     │
 │            │  InputTransport             │   one TCP conn  │   ServerSession (handshake,   │
 │   ┌────────┴─────────┐                   │  TCP_NODELAY    │     AES-GCM, strict parsing)  │
 │   │ TcpTransport     │── OutboundQueue ──┼────────────────▶│   Injector (CGEvent)          │
 │   │ BluetoothHid…    │   (coalescing)    │  Wi-Fi, LAN     │   WatchStore (Keychain)       │
 │   └──────────────────┘                   │                 │   SwiftUI MenuBarExtra        │
 │ WifiLink: requestNetwork(WIFI), NSD,     │                 └───────────────────────────────┘
 │   low-latency Wi-Fi lock                 │
 └──────────────────────────────────────────┘
```

## Decision: Mac companion over Wi-Fi is the default; Bluetooth HID is an opt-in experiment

**Option A, Bluetooth HID Device profile** (`BluetoothHidDevice`, API 28+) would need no Mac app.
But the API existing does not mean the profile is enabled: it depends on the vendor's Bluetooth
stack configuration, and several Android builds ship without it (getProfileProxy returns false or
never connects). On a watch there are extra unknowns: whether a Mac may pair as a second host while
the phone link is active, background limits, and BT bandwidth shared with the phone connection.
None of that can be answered without the physical watch, so v0.1 ships a feasibility build
(`BluetoothHidTransport` + *Bluetooth HID lab* screen) that logs each stage: profile proxy →
app registration → Mac pairing → reports accepted → latency of `sendReport`.

**Option B, local network** is what can be built and verified end to end now. If the HID lab shows
the profile works reliably with good latency, switching is one setting (Settings → Connection),
because both implement `InputTransport` and the UI never knows which is active. The decision is
recorded in TESTING.md once the experiment has been run.

## Why persistent TCP (not WebSocket, UDP or HTTP)

- One connection for the whole session, so a press costs one ~40-byte write, no handshake.
- TCP_NODELAY + one `write()` per record means no Nagle batching; on a LAN the TCP overhead over UDP
  is negligible, and ordering/reliability come for free (a key-up or button-up is never lost).
- WebSocket adds framing and an HTTP upgrade for no benefit between two apps we control.
- UDP would need our own ordering and retransmission for discrete events; possible later for moves only.

## Latency path and what is done about each part

| Stage | Measures |
|---|---|
| Touch → app | Compose pointer input on the Initial pass; no recomposition per move (gesture state is plain fields). |
| App → socket | `OutboundQueue` hands off to a writer thread; moves coalesce so there is never a backlog; per-record AES-GCM is microseconds. |
| Watch radio | Wear OS routes through the phone by default. `WifiLink` requests a Wi-Fi network and binds sockets to it, and holds `WIFI_MODE_FULL_LOW_LATENCY` while a control screen is open (disables power-save batching, the main source of spikes). Packets are marked DSCP EF (WMM voice). |
| Mac | Records are decrypted and posted on one `userInteractive` queue with no main-thread hop; receive→post time is reported back in every PONG. |

Only these are instrumented automatically: network RTT (encrypted ping on the live link), watch
input handling, queue→socket, Mac receive→post, reconnect time. True input-to-photon latency needs a
high-speed camera; procedure in TESTING.md.

## Security

- Pairing: X25519 with a hash commitment and 6-digit numeric comparison; the user approves on the
  Mac, and the Mac only accepts pairing while *Pair new device* is open (2 min).
- Sessions: fresh ephemeral X25519 per connection mixed with the 32-byte pairing key; both sides
  prove the pairing key with HMAC before any input is accepted.
- Records: AES-256-GCM with per-direction counters (no replay, reorder or forgery).
- Mac accepts connections only from private/link-local addresses, uses `acceptLocalOnly`, and the
  message set is closed: three keys, mouse buttons, move, scroll. No shell, no text, no commands.
- Storage: Mac → Keychain (`app.wristdeck.paired-watch`). Watch → long-term key wrapped by an
  Android Keystore AES key.
- Revocation: *Remove* in the Mac menu deletes the key and drops the session at once; the *Remote
  input* switch blocks all input immediately.

## Reliability rules

- Everything held (keys, buttons) is tracked on the Mac and released on disconnect, BYE, timeout
  (4 s without pings), disable, sleep and quit. Key presses are atomic (`KEY_TAP`).
- On disconnect the watch clears its outbound queue: nothing typed while offline is sent later.
- Reconnect: immediate, then 150/400/800/1500/2500 ms backoff; fresh Bonjour address first, then
  the last address that worked.
- Battery: the link is opened when the app comes to the foreground and closed 20 s after it leaves;
  the low-latency Wi-Fi lock is held only while Remote or Trackpad is visible.

## Several devices

Each watch or phone pairs separately and has its own key. The Mac keeps every authenticated session
live at once and injects input from any of them; a device that reconnects replaces only its own
stale session. When any device disconnects the Mac releases all held keys and buttons (it does not
track which device pressed what), which errs on the side of never leaving a button stuck.

## Code map

- `android/core` (pure Kotlin, JVM-tested): `Protocol`, `Crypto`, `Handshake`, `TcpTransport`,
  `OutboundQueue`, `Trackpad` (gestures + acceleration), `LatencyStats`, `InputTransport`.
- `android/shared` (Android library used by both apps): `app.wristdeck.link` (`LinkController`,
  `Haptics`, `WifiLink`, `BluetoothHidTransport`, `Storage` for settings and pairing) and
  `app.wristdeck.design` (Nothing OS 5.0 tokens, fonts and shared controls such as `PressButton`).
- `android/wear`: `WristDeckApp`, `MainActivity`, `ui/` watch screens (round layouts, bezel ring).
- `android/phone`: `WristDeckPhoneApp`, `MainActivity` (volume keys), `ui/` phone screens.
- `mac/Sources/WristDeckCore`: protocol, crypto, `ServerSession` state machine (tested).
- `mac/Sources/WristDeck`: `Server`, `Injector`, `Store`, `App` (menu UI).
