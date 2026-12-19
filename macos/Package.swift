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
        .executableTarget(
            name: "MacroidApp",
            dependencies: [
                "MacroidProtocol",
                "MacroidClipboard",
                "MacroidTransport",
                "MacroidDiscovery"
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
            name: "MacroidAppTests",
            dependencies: [
                "MacroidApp",
                "MacroidProtocol",
                "MacroidClipboard",
                "MacroidTransport",
                "MacroidDiscovery"
            ],
            path: "Tests/MacroidAppTests"
        )
    ]
)
