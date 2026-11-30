# Notes for coding agents

Read README, PRODUCT, ARCHITECTURE and docs/PROTOCOL.md before changing anything.

- Scope is v1: remote (←, →, Space) and trackpad. Don't add unrelated features or dependencies.
- The protocol is mirrored in Kotlin (`android/core`) and Swift (`mac/Sources/WristDeckCore`).
  Any wire change must update both, docs/PROTOCOL.md, and the shared vectors in
  `CryptoTest.protocolVectors` and `VectorTests`. Bump `Proto.VERSION` for incompatible changes.
- The UI only talks to `InputTransport`; keep transport details out of screens.
- Input path rules: no allocation-heavy work, no disk or database writes, no network round trips per
  event, never drop a key-up/button-up, release everything on disconnect, never replay after reconnect.
- The Mac must only ever accept the closed message set; parse strictly and close on anything else.
- Never commit signing keys, keystores or real pairing data.
- Android code shared by the watch and phone apps lives in `android/shared` (link + design). Put
  anything both apps need there; keep round-screen and phone-layout code in their own modules.
- Before significant changes: commit a checkpoint. After: `./gradlew :core:test :wear:lintDebug
  :wear:assembleRelease :phone:lintDebug :phone:assembleRelease :wear:testDebugUnitTest
  :phone:testDebugUnitTest` and (on a Mac with Xcode) `swift test`, then update CHANGELOG, TESTING and ROADMAP.

Cloud build box notes: Android SDK at ~/android-sdk (platforms 36 and 37, build-tools 36); Maven
Central can 404 behind the proxy, so ~/.gradle/init.d/mirror.gradle.kts puts the Google mirror first.
No Swift toolchain in the cloud: Swift builds and tests run on the Mac.

Kamal's Mac has Command Line Tools only (no Xcode): no XCTest, so `swift test` can't run there, and no
SwiftUI macro plugins. Don't use macro-backed attributes such as `@State`, `@Observable` or `#Preview`
in the Mac app; use `ObservableObject` / `@Published` / `@StateObject`, or spell the wrapper type out
(see `DotState` in Theme.swift). `build-app.sh` uses `--build-system native` because the default Swift
Build system fails to initialise with Command Line Tools.
