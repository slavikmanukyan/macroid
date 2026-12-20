import XCTest
@testable import MacroidProtocol

final class TerminalMessageTests: XCTestCase {
    func testTerminalShellIsAdvertised() {
        XCTAssertTrue(DeviceHello.v1Capabilities.contains(DeviceHello.terminalShell))
        XCTAssertTrue(DeviceHello.v11Capabilities.contains("terminal.shell"))
        XCTAssertEqual(MessageType.terminalRun.rawValue, "terminal.run")
        XCTAssertEqual(MessageRouter.namespace(of: "terminal.output"), "terminal")
    }

    func testSanitizedCommandRejectsBlankAndNul() {
        let id = LowercaseUUID(string: "550e8400-e29b-41d4-a716-446655440401")!
        XCTAssertNil(TerminalRun(commandId: id, command: "   ").sanitizedCommand)
        XCTAssertNil(TerminalRun(commandId: id, command: "echo\0hi").sanitizedCommand)
        XCTAssertEqual(TerminalRun(commandId: id, command: " uname -a ").sanitizedCommand, "uname -a")
    }
}
