import XCTest
@testable import MacroidActions
import MacroidProtocol

final class ActionDispatcherTests: XCTestCase {
    func testDefaultDenyDoesNotExecute() {
        let executor = FakeActionExecutor()
        let dispatcher = ActionDispatcher(allowlist: .denyAll, executor: executor)
        let result = dispatcher.handle(
            ActionInvoke(action: .lockMac),
            messageId: LowercaseUUID()
        )
        XCTAssertEqual(result.status, .denied)
        XCTAssertEqual(result.error, "not_allowlisted")
        XCTAssertTrue(executor.executed.isEmpty)
    }

    func testPerActionToggleAllowsOnlyGrantedAction() {
        var allowlist = ActionAllowlist.denyAll
        allowlist.setAllowed(.pauseMedia, true)
        let executor = FakeActionExecutor()
        let dispatcher = ActionDispatcher(allowlist: allowlist, executor: executor)

        let denied = dispatcher.handle(ActionInvoke(action: .lockMac), messageId: LowercaseUUID())
        XCTAssertEqual(denied.status, .denied)
        XCTAssertTrue(executor.executed.isEmpty)

        let allowed = dispatcher.handle(ActionInvoke(action: .pauseMedia), messageId: LowercaseUUID())
        XCTAssertEqual(allowed.status, .ok)
        XCTAssertEqual(executor.executed.map(\.0), [.pauseMedia])
    }

    func testUnknownActionIsUnsupportedAndNeverExecuted() {
        var allowlist = ActionAllowlist.denyAll
        allowlist.setAllowed(.lockMac, true)
        let executor = FakeActionExecutor()
        let dispatcher = ActionDispatcher(allowlist: allowlist, executor: executor)
        let result = dispatcher.handle(
            ActionInvoke(action: "run_shell"),
            messageId: LowercaseUUID()
        )
        XCTAssertEqual(result.status, .unsupported)
        XCTAssertEqual(result.error, "unknown_action")
        XCTAssertTrue(executor.executed.isEmpty)
    }

    func testOpenURLRejectsNonHTTPSchemesBeforeAllowlist() {
        var allowlist = ActionAllowlist.denyAll
        allowlist.setAllowed(.openUrl, true)
        let executor = FakeActionExecutor()
        let dispatcher = ActionDispatcher(allowlist: allowlist, executor: executor)
        let rejected = [
            "file:///tmp/notes.txt",
            "javascript:alert(1)",
            "ssh://example.com",
            "macroid://pair",
            "ftp://example.com"
        ]
        for url in rejected {
            let result = dispatcher.handle(
                ActionInvoke(action: .openUrl, args: ActionArgs(url: url)),
                messageId: LowercaseUUID()
            )
            XCTAssertEqual(result.status, .invalidArgument, url)
            XCTAssertEqual(result.error, "invalid_url", url)
        }
        XCTAssertTrue(executor.executed.isEmpty)
    }

    func testOpenURLAcceptsHTTPAndHTTPSWhenAllowlisted() {
        var allowlist = ActionAllowlist.denyAll
        allowlist.setAllowed(.openUrl, true)
        let executor = FakeActionExecutor()
        let dispatcher = ActionDispatcher(allowlist: allowlist, executor: executor)
        let https = dispatcher.handle(
            ActionInvoke(action: .openUrl, args: ActionArgs(url: "https://example.com/docs")),
            messageId: LowercaseUUID()
        )
        XCTAssertEqual(https.status, .ok)
        let http = dispatcher.handle(
            ActionInvoke(action: .openUrl, args: ActionArgs(url: "http://example.com")),
            messageId: LowercaseUUID()
        )
        XCTAssertEqual(http.status, .ok)
        XCTAssertEqual(executor.executed.count, 2)
    }

    func testInvokeResultRoundTripPreservesMessageId() throws {
        var allowlist = ActionAllowlist.denyAll
        allowlist.setAllowed(.toggleMute, true)
        let dispatcher = ActionDispatcher(allowlist: allowlist, executor: FakeActionExecutor())
        let messageId = LowercaseUUID(string: "550e8400-e29b-41d4-a716-446655440210")!
        let invoke = ActionInvoke(action: .toggleMute)
        let encoded = try MacroidJSON.encode(invoke)
        let decoded = try MacroidJSON.decode(ActionInvoke.self, from: encoded)
        let result = dispatcher.handle(decoded, messageId: messageId)
        XCTAssertEqual(result.messageId, messageId)
        XCTAssertEqual(result.action, "toggle_mute")
        XCTAssertEqual(result.status, .ok)

        let resultData = try MacroidJSON.encode(result)
        let decodedResult = try MacroidJSON.decode(ActionResult.self, from: resultData)
        XCTAssertEqual(decodedResult, result)
    }

    func testHandlerFailureSurfacesFailedStatus() {
        var allowlist = ActionAllowlist.denyAll
        allowlist.setAllowed(.lockMac, true)
        let executor = FakeActionExecutor()
        executor.error = ActionExecutionError.handlerFailed
        let dispatcher = ActionDispatcher(allowlist: allowlist, executor: executor)
        let result = dispatcher.handle(ActionInvoke(action: .lockMac), messageId: LowercaseUUID())
        XCTAssertEqual(result.status, .failed)
        XCTAssertEqual(result.error, "handler_failed")
    }
}
