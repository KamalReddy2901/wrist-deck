// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "WristDeck",
    platforms: [.macOS(.v13)],
    products: [
        .executable(name: "WristDeck", targets: ["WristDeck"]),
    ],
    targets: [
        // Protocol, crypto and session logic. No UI, no event injection: unit-testable.
        .target(name: "WristDeckCore"),
        // Menu bar app: networking (Network.framework), CGEvent injection, Keychain, SwiftUI.
        .executableTarget(name: "WristDeck", dependencies: ["WristDeckCore"]),
        .testTarget(name: "WristDeckCoreTests", dependencies: ["WristDeckCore"]),
    ]
)
