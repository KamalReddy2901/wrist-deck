# Wrist Deck protocol v1

Watch (client) ↔ Mac companion (server) over one persistent TCP connection on the local network.
Implementations: `android/core/src/main/kotlin/app/wristdeck/core/{Protocol,Handshake,Crypto}.kt`
and `mac/Sources/WristDeckCore/{Protocol,ServerSession,Crypto}.swift`. Both test suites assert the
same vectors (`CryptoTest.protocolVectors`, `VectorTests.testProtocolVectorsMatchKotlin`).

## Transport

- TCP, port 47820 (falls back to any free port; the watch learns it from Bonjour).
- Bonjour service `_wristdeck._tcp`, TXT `id` = Mac id (hex), `name`, `v=1`.
- TCP_NODELAY on both ends; watch sets DSCP EF, Mac uses `serviceClass = .interactiveVoice`.
- The Mac accepts only private, link-local, loopback, ULA and CGNAT source addresses.
- Records: `u16 length (big-endian) | body`. Max body 1040 bytes. One `write()` per record.

## Primitives

X25519, HKDF-SHA256, HMAC-SHA256, SHA-256, AES-256-GCM (128-bit tag). Platform libraries only:
JCA/Conscrypt on the watch, CryptoKit on the Mac. Strings are `u8 length | UTF-8` (≤ 64 bytes).

## Pairing (numeric comparison with commitment)

The Mac must be in pairing mode (menu → *Pair New Watch…*, open for 2 minutes).

| # | Dir | Body |
|---|-----|------|
| 1 | W→M | `0x10 PAIR_HELLO` · ver · deviceId[16] · watchName · commit[32] = SHA256("wd commit v1" ‖ pubW ‖ nonceW) |
| 2 | M→W | `0x11 PAIR_KEY` · ver · macId[16] · macName · pubM[32] · nonceM[16] |
| 3 | W→M | `0x12 PAIR_REVEAL` · pubW[32] · nonceW[16] (Mac checks the commitment) |

`th = SHA256(body1 ‖ body2 ‖ body3)`, `ss = X25519(priv, peerPub)`

- code = `u32(HKDF(ss, th, "wd sas v1", 4)) mod 1 000 000`, shown as six digits on both devices
- ltk = `HKDF(ss, th, "wd ltk v1", 32)`, confirm = `HKDF(ss, th, "wd pair confirm v1", 32)`

| # | Dir | Body |
|---|-----|------|
| 4 | M→W | `0x13 PAIR_RESULT` · status (0 allow, 1 deny) · HMAC(confirm, "M" ‖ th ‖ status) — sent after the user clicks Allow/Deny |
| 5 | W→M | `0x14 PAIR_DONE` · HMAC(confirm, "W" ‖ th). The Mac stores the watch only after verifying this. |

The watch committed to its key before seeing the Mac's, so an attacker in the middle cannot search
for keys that make both codes match. The connection then closes; the watch opens a session.

## Session (every connection)

| # | Dir | Body |
|---|-----|------|
| 1 | W→M | `0x20 HELLO` · ver · deviceId[16] · ephW[32] · nonce[16] |
| 2 | M→W | `0x21 HELLO_ACK` · ver · macId[16] · ephM[32] · nonce[16] · tagM[32] |
| 3 | W→M | `0x22 AUTH` · tagW[32] |

`th = SHA256(HELLO ‖ HELLO_ACK without tagM)`, `tagM = HMAC(ltk, "M" ‖ th)`, `tagW = HMAC(ltk, "W" ‖ th)`.
Keys: `HKDF(ltk ‖ X25519(eph, peerEph), th, "wd session v1", 64)` → bytes 0–31 watch→Mac, 32–63 Mac→watch.

Errors at any handshake step: `0x2F ERROR · code` (1 not in pairing mode, 2 unknown watch, 3 bad
version, 4 disabled, 5 busy). Unknown watch makes the watch show *Pair again*.

## Encrypted records

`AES-256-GCM(key, nonce = 0x00000000 ‖ u64 counter, plaintext)`; each direction counts from 0.
A replayed, reordered, dropped or forged record fails authentication and the Mac closes the
connection. Keys are fresh per connection, so nothing from an earlier session can be replayed.

The Mac first sends `0x30 READY · flags` (bit 0 Accessibility granted, bit 1 input enabled).

| Type | Name | Payload | Notes |
|------|------|---------|-------|
| 0x40 | KEY_TAP | key | Mac posts key-down then key-up. Keys: 1 ←, 2 →, 3 space. Nothing else exists. |
| 0x41/0x42 | KEY_DOWN / KEY_UP | key | Reserved for hold-to-repeat; Mac tracks and releases. |
| 0x50 | MOVE | dx i16, dy i16 | Points × 16 (4 fractional bits). Mac keeps fractions. |
| 0x51/0x52 | BUTTON_DOWN / UP | button, clicks | Buttons: 1 left, 2 right. Clicks 1–3 (macOS click state). |
| 0x53 | CLICK | button, clicks | Atomic down + up. Tap → clicks 1, double tap → second CLICK with clicks 2. |
| 0x54 | SCROLL | dx i16, dy i16 | Pixels × 16, CGEvent sign (+dy up, +dx left). |
| 0x55 | RELEASE_ALL | – | Lift everything held. |
| 0x60 | PING | t u64 | Watch monotonic µs. Sent every second; Mac drops a silent link after 4 s. |
| 0x61 | PONG | t u64, injectP50 u32, injectP95 u32 | Echo + Mac receive→post latency (µs). |
| 0x62 | STATUS | flags | Mac → watch when Accessibility or the enable switch changes. |
| 0x70 | BYE | – | Either side; Mac releases all input. |

Any other type, value or length closes the session. Whenever a session ends for any reason the
Mac releases every key and button it holds.
