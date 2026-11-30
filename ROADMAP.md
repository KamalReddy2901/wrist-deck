# Roadmap

## Done (in code, pending hardware verification)

- v0.1 Feasibility: environment inspected; Bluetooth HID feasibility build (HID lab) written; network architecture chosen and documented.
- v0.2 Remote: three keys, pairing, auto-reconnect, keep-awake, haptics.
- v0.3 Trackpad: acceleration, click/double/drag/right click, two-finger and bezel scroll, sensitivity settings, diagnostics.
- v0.6 Phone app sharing the link and design code with the watch; Mac accepts several devices at once.
- v0.4–v0.5 Design: Nothing-style pass, then Nothing OS 5.0 tokens on watch and Mac, checked at 192 dp and 227 dp.

## Next

- v0.3 hardware pass: run the HID experiment, measure latency on the real watch (TESTING.md), tune gesture timings and gain.
- Next UI work: connection troubleshooting screen; battery measurements; optional on-screen click buttons if tap-to-click proves awkward; Mac app icon.
- v1.0: full acceptance test run, signed builds, release tag.

## Ideas (not committed)

- Promote Bluetooth HID to default if it proves reliable (no Mac app, works with iPad).
- Hold-to-repeat arrows (protocol already has KEY_DOWN/KEY_UP).
- Wear OS tile / complication to jump straight into Remote.
