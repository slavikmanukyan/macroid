import XCTest
@testable import MacroidProtocol

final class ScreenMessageTests: XCTestCase {
    func testScreenViewIsAdvertised() {
        XCTAssertTrue(DeviceHello.v1Capabilities.contains(DeviceHello.screenView))
        XCTAssertTrue(DeviceHello.v11Capabilities.contains("screen.view"))
        XCTAssertTrue(DeviceHello.v1Capabilities.contains(DeviceHello.screenControl))
        XCTAssertEqual(MessageType.screenStart.rawValue, "screen.start")
        XCTAssertEqual(MessageType.screenControl.rawValue, "screen.control")
        XCTAssertEqual(MessageType.screenControlStatus.rawValue, "screen.control.status")
        XCTAssertEqual(MessageRouter.namespace(of: "screen.frame"), "screen")
        XCTAssertEqual(MessageRouter.namespace(of: "screen.pointer"), "screen")
    }

    func testScreenStartClampsOutOfRangeRequests() {
        let start = ScreenStart(maxWidth: 10, maxHeight: 9_000, maxFps: 30, quality: 5)
        XCTAssertEqual(start.resolvedMaxWidth, MacroidConstants.minScreenDimension)
        XCTAssertEqual(start.resolvedMaxHeight, MacroidConstants.maxScreenDimension)
        XCTAssertEqual(start.resolvedMaxFps, MacroidConstants.maxScreenFps)
        XCTAssertEqual(start.resolvedQuality, 20)
    }

    func testScreenFrameRoundTripAndRejectsBadHash() throws {
        let jpeg = Data([0xFF, 0xD8, 0xFF, 0xD9])
        let frame = try ScreenFrame.jpeg(data: jpeg, width: 1, height: 1)
        XCTAssertEqual(try frame.decodedJPEG(), jpeg)

        var broken = frame
        broken.sha256 = String(repeating: "0", count: 64)
        XCTAssertThrowsError(try broken.decodedJPEG())
    }
}
