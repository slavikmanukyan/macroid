import XCTest
import MacroidProtocol
@testable import MacroidTransport

final class PairingManagerTests: XCTestCase {
    func testSuccessfulPairIssuesPrefixedTokenAndConsumesCode() async throws {
        let clock = ManualTransportClock(Date(timeIntervalSince1970: 1_700_000_000))
        let store = InMemoryTokenStore()
        let manager = PairingManager(
            tokenStore: store,
            identity: TestSupport.identity(),
            advertisedHost: "my-mac.tailnet.ts.net",
            clock: clock
        )
        let qr = await manager.beginPairing(port: 17490)
        XCTAssertEqual(qr.pairingCode.count, 6)
        XCTAssertTrue(qr.pairingCode.allSatisfy(\.isNumber))

        let response = try await manager.completePairing(
            TestSupport.pairingRequest(code: qr.pairingCode),
            wsPort: 17490
        )
        XCTAssertTrue(response.deviceToken.hasPrefix("macroid_"))
        XCTAssertTrue(TokenFormat.isWellFormed(response.deviceToken))
        XCTAssertEqual(response.wsUrl, "ws://my-mac.tailnet.ts.net:17490/v1/ws")
        XCTAssertEqual(response.peerDeviceId, TestSupport.hostId)
        let storedCode = await manager.currentCode()
        XCTAssertNil(storedCode)

        do {
            _ = try await manager.completePairing(
                TestSupport.pairingRequest(code: qr.pairingCode),
                wsPort: 17490
            )
            XCTFail("consumed code must not pair again")
        } catch PairingFailure.invalidCode {
            // expected
        }
    }

    func testExpiredCodeIsRejected() async throws {
        let clock = ManualTransportClock(Date(timeIntervalSince1970: 1_700_000_000))
        let manager = PairingManager(
            tokenStore: InMemoryTokenStore(),
            identity: TestSupport.identity(),
            advertisedHost: "my-mac.tailnet.ts.net",
            clock: clock,
            codeTTL: MacroidConstants.pairingTTLSeconds
        )
        let qr = await manager.beginPairing(port: 17490)
        clock.advance(by: MacroidConstants.pairingTTLSeconds + 1)
        do {
            _ = try await manager.completePairing(
                TestSupport.pairingRequest(code: qr.pairingCode),
                wsPort: 17490
            )
            XCTFail("expired code must fail")
        } catch PairingFailure.invalidCode {
            // expected
        }
    }

    func testWrongCodeInvalidatesActiveCode() async throws {
        let manager = PairingManager(
            tokenStore: InMemoryTokenStore(),
            identity: TestSupport.identity(),
            advertisedHost: "my-mac.tailnet.ts.net"
        )
        let qr = await manager.beginPairing(port: 17490)
        let wrong = qr.pairingCode == "000000" ? "000001" : "000000"
        do {
            _ = try await manager.completePairing(
                TestSupport.pairingRequest(code: wrong),
                wsPort: 17490
            )
            XCTFail("wrong code must fail")
        } catch PairingFailure.invalidCode {
            // expected
        }
        let storedCode = await manager.currentCode()
        XCTAssertNil(storedCode)
        do {
            _ = try await manager.completePairing(
                TestSupport.pairingRequest(code: qr.pairingCode),
                wsPort: 17490
            )
            XCTFail("invalidated code must fail")
        } catch PairingFailure.invalidCode {
            // expected
        }
    }

    func testGlobalLockoutAfterFiveFailuresInWindow() async throws {
        let clock = ManualTransportClock(Date(timeIntervalSince1970: 1_700_000_000))
        let manager = PairingManager(
            tokenStore: InMemoryTokenStore(),
            identity: TestSupport.identity(),
            advertisedHost: "my-mac.tailnet.ts.net",
            clock: clock
        )
        for _ in 0..<MacroidConstants.pairingMaxAttempts {
            let qr = await manager.beginPairing(port: 17490)
            let wrong = qr.pairingCode == "000000" ? "000001" : "000000"
            do {
                _ = try await manager.completePairing(
                    TestSupport.pairingRequest(code: wrong),
                    wsPort: 17490
                )
                XCTFail("expected failure for \(qr.pairingCode)")
            } catch PairingFailure.invalidCode {
                // expected
            }
        }
        let limited = await manager.isRateLimited()
        XCTAssertTrue(limited)
        let retryAfter = await manager.retryAfterSeconds()
        XCTAssertGreaterThanOrEqual(retryAfter, 1)
        XCTAssertLessThanOrEqual(retryAfter, Int(MacroidConstants.pairingTTLSeconds))
        let qr = await manager.beginPairing(port: 17490)
        do {
            _ = try await manager.completePairing(
                TestSupport.pairingRequest(code: qr.pairingCode),
                wsPort: 17490
            )
            XCTFail("lockout must reject even a fresh valid code")
        } catch PairingFailure.rateLimited {
            // expected
        }
        let storedCode = await manager.currentCode()
        XCTAssertNil(storedCode)

        clock.advance(by: MacroidConstants.pairingTTLSeconds + 1)
        let unlocked = await manager.isRateLimited()
        XCTAssertFalse(unlocked)
        let fresh = await manager.beginPairing(port: 17490)
        let response = try await manager.completePairing(
            TestSupport.pairingRequest(code: fresh.pairingCode),
            wsPort: 17490
        )
        XCTAssertTrue(response.deviceToken.hasPrefix("macroid_"))
    }

    func testConstantTimeCompare() {
        XCTAssertTrue(ConstantTime.equals("482917", "482917"))
        XCTAssertFalse(ConstantTime.equals("482917", "482918"))
        XCTAssertFalse(ConstantTime.equals("482917", "48291"))
    }

    func testConstantTimeTokenCompare() {
        let token = "macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"
        XCTAssertTrue(ConstantTime.equals(token, token))
        XCTAssertFalse(ConstantTime.equals(token, token + "x"))
        XCTAssertFalse(ConstantTime.equals(token, "macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldB"))
        XCTAssertFalse(ConstantTime.equals(token, ""))
    }

    func testDeviceTokenDescriptionNeverLeaksRawValue() {
        let token = SecureRandom.deviceToken()
        XCTAssertEqual(String(describing: token), "DeviceToken(***)")
        XCTAssertFalse(String(describing: token).contains(token.raw))
        XCTAssertFalse("\(token)".contains("macroid_"))
    }

    func testPairingEventsEmitInvalidationAlreadyPairedAndLockout() async throws {
        let clock = ManualTransportClock(Date(timeIntervalSince1970: 1_700_000_000))
        let store = InMemoryTokenStore()
        let manager = PairingManager(
            tokenStore: store,
            identity: TestSupport.identity(),
            advertisedHost: "my-mac.tailnet.ts.net",
            clock: clock,
            maxAttempts: 2
        )
        let stream = await manager.events()
        var iterator = stream.makeAsyncIterator()

        let deviceId = LowercaseUUID(string: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")!
        let first = await manager.beginPairing(port: 17490)
        _ = try await manager.completePairing(
            TestSupport.pairingRequest(code: first.pairingCode, deviceId: deviceId),
            wsPort: 17490
        )

        let second = await manager.beginPairing(port: 17490)
        do {
            _ = try await manager.completePairing(
                TestSupport.pairingRequest(code: second.pairingCode, deviceId: deviceId),
                wsPort: 17490
            )
            XCTFail("expected alreadyPaired")
        } catch PairingFailure.alreadyPaired {
            // expected
        }
        let alreadyPairedEvent = await iterator.next()
        XCTAssertEqual(alreadyPairedEvent, .codeInvalidated(reason: .alreadyPaired))

        let third = await manager.beginPairing(port: 17490)
        let wrong = third.pairingCode == "000000" ? "000001" : "000000"
        do {
            _ = try await manager.completePairing(
                TestSupport.pairingRequest(code: wrong, deviceId: LowercaseUUID()),
                wsPort: 17490
            )
            XCTFail("expected invalidCode")
        } catch PairingFailure.invalidCode {
            // expected
        }
        let invalidCodeEvent = await iterator.next()
        XCTAssertEqual(invalidCodeEvent, .codeInvalidated(reason: .invalidCode))

        let fourth = await manager.beginPairing(port: 17490)
        let wrong2 = fourth.pairingCode == "000000" ? "000001" : "000000"
        do {
            _ = try await manager.completePairing(
                TestSupport.pairingRequest(code: wrong2, deviceId: LowercaseUUID()),
                wsPort: 17490
            )
            XCTFail("expected invalidCode on lockout-triggering failure")
        } catch PairingFailure.invalidCode {
            // expected
        }
        let rateLimitedEvent = await iterator.next()
        guard case .rateLimited(let retryAfter) = rateLimitedEvent else {
            return XCTFail("expected rateLimited event, got \(String(describing: rateLimitedEvent))")
        }
        XCTAssertGreaterThanOrEqual(retryAfter, 1)
    }
}
