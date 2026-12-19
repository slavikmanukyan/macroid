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
    }
}
