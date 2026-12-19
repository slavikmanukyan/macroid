import XCTest
@testable import MacroidProtocol

final class MessageRouterTests: XCTestCase {
    func testNamespaceParsing() {
        XCTAssertEqual(MessageRouter.namespace(of: "clipboard.update"), "clipboard")
        XCTAssertEqual(MessageRouter.namespace(of: "file.drop.offer"), "file")
        XCTAssertEqual(MessageRouter.namespace(of: "ping"), "ping")
        XCTAssertEqual(MessageRouter.namespace(of: MessageType.deviceHello), "device")
    }

    func testUnknownNamespaceIsIgnored() async {
        let router = MessageRouter()
        let envelope = AnyEnvelope(
            type: .custom("notification.post"),
            sourceDeviceId: LowercaseUUID(),
            payload: .object([:])
        )
        await router.dispatch(envelope)
        let names = await router.registeredNamespaces()
        XCTAssertTrue(names.isEmpty)
    }
}
