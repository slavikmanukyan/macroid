import Foundation
import XCTest
@testable import MacroidDiscovery

final class TailscaleCLIDiscoveryTests: XCTestCase {
    func testDiscoversSelfAndOnlinePeersFromInjectedCLI() async throws {
        let runner = StubTailscaleCommandRunner(json: DiscoveryFixtures.runningStatusJSON)
        let discovery = TailscaleCLIDiscovery(
            executableURL: URL(fileURLWithPath: "/opt/homebrew/bin/tailscale"),
            commandRunner: runner,
            cliLocator: StaticTailscaleCLILocator(executableURL: nil)
        )

        let selfNode = try await discovery.selfStatus()
        XCTAssertEqual(selfNode.dnsName, "my-mac.tailnet.ts.net")
        XCTAssertEqual(selfNode.cgnatIPv4, "100.64.0.10")
        XCTAssertEqual(selfNode.ipv6ULA, "fd7a:115c:a1e0::10")

        let peers = try await discovery.peers()
        XCTAssertEqual(Set(peers.map(\.dnsName)), Set(["my-phone.tailnet.ts.net", "build-box.local"]))
        XCTAssertEqual(runner.lastArguments, ["status", "--json"])
        XCTAssertEqual(runner.lastExecutable?.path, "/opt/homebrew/bin/tailscale")
    }

    func testMissingCLIThrowsNotInstalled() async {
        let discovery = TailscaleCLIDiscovery(
            executableURL: nil,
            commandRunner: StubTailscaleCommandRunner(json: DiscoveryFixtures.runningStatusJSON),
            cliLocator: StaticTailscaleCLILocator(executableURL: nil)
        )

        do {
            _ = try await discovery.selfStatus()
            XCTFail("expected tailscaleNotInstalled")
        } catch {
            XCTAssertEqual(error as? DiscoveryError, .tailscaleNotInstalled)
        }
    }

    func testLocatorSearchesWellKnownPathsThenPATH() {
        XCTAssertEqual(
            FileSystemTailscaleCLILocator.wellKnownPaths,
            [
                "/Applications/Tailscale.app/Contents/MacOS/Tailscale",
                "/usr/local/bin/tailscale",
                "/opt/homebrew/bin/tailscale"
            ]
        )
    }

    func testProcessRunnerDrainsStdoutLargerThanPipeBuffer() async throws {
        let runner = ProcessTailscaleCommandRunner(timeout: 10)
        let data = try await runner.run(
            executable: URL(fileURLWithPath: "/bin/dd"),
            arguments: ["if=/dev/zero", "bs=1024", "count=80"]
        )
        XCTAssertGreaterThan(data.count, 64 * 1024)
        XCTAssertEqual(data.count, 80 * 1024)
    }

    func testProcessRunnerTimesOutHungCLI() async {
        let runner = ProcessTailscaleCommandRunner(timeout: 0.4)
        do {
            _ = try await runner.run(
                executable: URL(fileURLWithPath: "/bin/sleep"),
                arguments: ["8"]
            )
            XCTFail("expected hung CLI to time out")
        } catch {
            XCTAssertEqual(error as? DiscoveryError, .tailscaleNotRunning)
        }
    }

    func testCLIEnvironmentForcesTailscaleCLIMode() {
        let environment = ProcessTailscaleCommandRunner.cliEnvironment(base: [
            "HOME": "/Users/macroid",
            "PATH": "/usr/bin"
        ])
        XCTAssertEqual(environment["TAILSCALE_BE_CLI"], "1")
        XCTAssertEqual(environment["TERM"], "dumb")
        XCTAssertEqual(environment["HOME"], "/Users/macroid")
    }

    func testCLIEnvironmentKeepsExistingTERM() {
        let environment = ProcessTailscaleCommandRunner.cliEnvironment(base: [
            "TERM": "xterm-256color"
        ])
        XCTAssertEqual(environment["TERM"], "xterm-256color")
        XCTAssertEqual(environment["TAILSCALE_BE_CLI"], "1")
    }

    func testProcessRunnerSetsCLIEnvironmentForChild() async throws {
        let runner = ProcessTailscaleCommandRunner(timeout: 5)
        let data = try await runner.run(
            executable: URL(fileURLWithPath: "/usr/bin/printenv"),
            arguments: ["TAILSCALE_BE_CLI"]
        )
        XCTAssertEqual(String(data: data, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines), "1")
    }

    func testGUIErrorStdoutIsRejectedAsUnreadableStatus() async {
        let runner = StubTailscaleCommandRunner(
            json: "The Tailscale GUI failed to start: The operation couldn’t be completed. (Tailscale.CLIError error 3.)\n"
        )
        let discovery = TailscaleCLIDiscovery(
            executableURL: URL(fileURLWithPath: "/Applications/Tailscale.app/Contents/MacOS/Tailscale"),
            commandRunner: runner,
            cliLocator: StaticTailscaleCLILocator(executableURL: nil)
        )

        do {
            _ = try await discovery.selfStatus()
            XCTFail("expected jsonDecodeFailed")
        } catch {
            XCTAssertEqual(error as? DiscoveryError, .jsonDecodeFailed)
        }
    }

    func testCLIFailureMapsToNotRunning() async {
        let runner = StubTailscaleCommandRunner(error: DiscoveryError.tailscaleNotRunning)
        let discovery = TailscaleCLIDiscovery(
            executableURL: URL(fileURLWithPath: "/usr/local/bin/tailscale"),
            commandRunner: runner,
            cliLocator: StaticTailscaleCLILocator(executableURL: nil)
        )

        do {
            _ = try await discovery.peers()
            XCTFail("expected tailscaleNotRunning")
        } catch {
            XCTAssertEqual(error as? DiscoveryError, .tailscaleNotRunning)
        }
    }
}

private final class StubTailscaleCommandRunner: TailscaleCommandRunning, @unchecked Sendable {
    var json: String?
    var error: Error?
    private(set) var lastExecutable: URL?
    private(set) var lastArguments: [String] = []

    init(json: String) {
        self.json = json
    }

    init(error: Error) {
        self.error = error
    }

    func run(executable: URL, arguments: [String]) async throws -> Data {
        lastExecutable = executable
        lastArguments = arguments
        if let error { throw error }
        return Data((json ?? "").utf8)
    }
}
