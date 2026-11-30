# Roadmap

## Done (in code, pending hardware verification)

- v0.1 Feasibility: environment inspected; Bluetooth HID feasibility build (HID lab) written; network architecture chosen and documented.
- v0.2 Remote: three keys, pairing, auto-reconnect, keep-awake, haptics.
- v0.3 Trackpad: acceleration, click/double/drag/right click, two-finger and bezel scroll, sensitivity settings, diagnostics.

## Next

- v0.3 hardware pass: run the HID experiment, measure latency on the real watch (TESTING.md), tune gesture timings and gain.
- v0.4: refine UI on 40 mm vs 44 mm; connection troubleshooting screen; battery measurements; optional on-screen click buttons if tap-to-click proves awkward; Mac app icon.
- v1.0: full acceptance test run, signed builds, release tag.

## Ideas (not committed)

- Promote Bluetooth HID to default if it proves reliable (no Mac app, works with iPad).
- Hold-to-repeat arrows (protocol already has KEY_DOWN/KEY_UP).
- Wear OS tile / complication to jump straight into Remote.
