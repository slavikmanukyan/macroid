// swift-tools-version: 5.9
// Macroid macOS package. Each target is an independent ownership boundary
// so parallel agents can implement without merge conflicts.
import PackageDescription

let package = Package(
    name: "Macroid",
    platforms: [
        .macOS(.v14)
    ],
    products: [
        .library(name: "MacroidProtocol", targets: ["MacroidProtocol"]),
        .library(name: "MacroidClipboard", targets: ["MacroidClipboard"]),
        .library(name: "MacroidTransport", targets: ["MacroidTransport"]),
        .library(name: "MacroidDiscovery", targets: ["MacroidDiscovery"]),
        .library(name: "MacroidActions", targets: ["MacroidActions"]),
        .library(name: "MacroidScreen", targets: ["MacroidScreen"]),
        .library(name: "MacroidTerminal", targets: ["MacroidTerminal"]),
        .library(name: "MacroidControl", targets: ["MacroidControl"]),
        .executable(name: "Macroid", targets: ["MacroidApp"])
    ],
    targets: [
        .target(
            name: "MacroidProtocol",
            path: "Sources/MacroidProtocol"
        ),
        .target(
            name: "MacroidClipboard",
            dependencies: ["MacroidProtocol"],
            path: "Sources/MacroidClipboard"
        ),
        .target(
            name: "MacroidTransport",
            dependencies: ["MacroidProtocol"],
            path: "Sources/MacroidTransport"
        ),
        .target(
            name: "MacroidDiscovery",
            dependencies: ["MacroidProtocol"],
            path: "Sources/MacroidDiscovery"
        ),
        .target(
            name: "MacroidActions",
            dependencies: ["MacroidProtocol"],
            path: "Sources/MacroidActions",
            linkerSettings: [
                .linkedFramework("AppKit"),
                .linkedFramework("CoreAudio"),
                .linkedFramework("AudioToolbox")
            ]
        ),
        .target(
            name: "MacroidScreen",
            dependencies: ["MacroidProtocol"],
            path: "Sources/MacroidScreen",
            linkerSettings: [
                .linkedFramework("AppKit"),
                .linkedFramework("CoreGraphics"),
                .linkedFramework("CoreMedia"),
                .linkedFramework("ImageIO"),
                .linkedFramework("ScreenCaptureKit")
            ]
        ),
        .target(
            name: "MacroidTerminal",
            dependencies: ["MacroidProtocol"],
            path: "Sources/MacroidTerminal"
        ),
        .target(
            name: "MacroidControl",
            dependencies: ["MacroidProtocol"],
            path: "Sources/MacroidControl",
            linkerSettings: [
                .linkedFramework("AppKit"),
                .linkedFramework("ApplicationServices"),
                .linkedFramework("CoreGraphics")
            ]
        ),
        .executableTarget(
            name: "MacroidApp",
            dependencies: [
                "MacroidProtocol",
                "MacroidClipboard",
                "MacroidTransport",
                "MacroidDiscovery",
                "MacroidActions",
                "MacroidScreen",
                "MacroidTerminal",
                "MacroidControl"
            ],
            path: "Sources/MacroidApp"
        ),
        .testTarget(
            name: "MacroidProtocolTests",
            dependencies: ["MacroidProtocol"],
            path: "Tests/MacroidProtocolTests"
        ),
        .testTarget(
            name: "MacroidClipboardTests",
            dependencies: ["MacroidClipboard", "MacroidProtocol"],
            path: "Tests/MacroidClipboardTests"
        ),
        .testTarget(
            name: "MacroidTransportTests",
            dependencies: ["MacroidTransport", "MacroidProtocol"],
            path: "Tests/MacroidTransportTests"
        ),
        .testTarget(
            name: "MacroidDiscoveryTests",
            dependencies: ["MacroidDiscovery", "MacroidProtocol"],
            path: "Tests/MacroidDiscoveryTests"
        ),
        .testTarget(
            name: "MacroidActionsTests",
            dependencies: ["MacroidActions", "MacroidProtocol"],
            path: "Tests/MacroidActionsTests"
        ),
        .testTarget(
            name: "MacroidScreenTests",
            dependencies: ["MacroidScreen", "MacroidProtocol"],
            path: "Tests/MacroidScreenTests"
        ),
        .testTarget(
            name: "MacroidTerminalTests",
            dependencies: ["MacroidTerminal", "MacroidProtocol"],
            path: "Tests/MacroidTerminalTests"
        ),
        .testTarget(
            name: "MacroidControlTests",
            dependencies: ["MacroidControl", "MacroidProtocol"],
            path: "Tests/MacroidControlTests"
        ),
        .testTarget(
            name: "MacroidAppTests",
            dependencies: [
                "MacroidApp",
                "MacroidProtocol",
                "MacroidClipboard",
                "MacroidTransport",
                "MacroidDiscovery",
                "MacroidActions",
                "MacroidScreen",
                "MacroidTerminal",
                "MacroidControl"
            ],
            path: "Tests/MacroidAppTests"
        )
    ]
)
