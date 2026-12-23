import XCTest
@testable import MacroidApp
import MacroidProtocol

/// App UI tests will live here once the menu bar flow is implemented.
/// This smoke test keeps the target compiling and pins the shared port.
final class ConstantsSmokeTests: XCTestCase {
    func testDefaultPortMatchesProtocol() {
        XCTAssertEqual(MacroidConstants.defaultPort, 17_490)
        XCTAssertEqual(MacroidConstants.protocolVersion, 1)
        XCTAssertEqual(MacroidConstants.maxFrameBytes, 2_621_440)
        XCTAssertEqual(MacroidConstants.maxFileDropBytes, 268_435_456)
        XCTAssertTrue(DeviceHello.v1Capabilities.contains("file.drop"))
        XCTAssertTrue(DeviceHello.v1Capabilities.contains("file.browse"))
        XCTAssertTrue(DeviceHello.v1Capabilities.contains("file.manage"))
        XCTAssertTrue(DeviceHello.v1Capabilities.contains("notification.mirror"))
        XCTAssertTrue(DeviceHello.v1Capabilities.contains("action.invoke"))
        XCTAssertTrue(DeviceHello.v1Capabilities.contains("screen.view"))
        XCTAssertTrue(DeviceHello.v1Capabilities.contains("terminal.shell"))
        XCTAssertTrue(DeviceHello.v1Capabilities.contains("screen.control"))
    }
}
