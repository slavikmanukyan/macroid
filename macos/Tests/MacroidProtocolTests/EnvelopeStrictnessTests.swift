import XCTest
@testable import MacroidProtocol

final class EnvelopeStrictnessTests: XCTestCase {
    private let pingJSON = """
        {"version":1,"id":"550e8400-e29b-41d4-a716-446655440000","type":"ping",\
        "timestamp":"2026-12-19T13:00:00.000Z",\
        "sourceDeviceId":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",\
        "payload":{"nonce":"33333333-3333-4333-8333-333333333333"}}
        """

    func testGenericEnvelopeRejectsUnknownTopLevelKeys() {
        let raw = """
            {"version":1,"id":"550e8400-e29b-41d4-a716-446655440000","type":"ping",
             "timestamp":"2026-12-19T13:00:00.000Z",
             "sourceDeviceId":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
             "payload":{"nonce":"33333333-3333-4333-8333-333333333333"},
             "debug":true}
            """
        XCTAssertThrowsError(
            try MacroidJSON.decode(Envelope<Heartbeat>.self, from: Data(raw.utf8))
        )
    }

    func testGenericEnvelopeAcceptsKnownKeys() throws {
        let envelope = try MacroidJSON.decode(Envelope<Heartbeat>.self, from: Data(pingJSON.utf8))
        XCTAssertEqual(envelope.version, 1)
        XCTAssertEqual(envelope.type, .ping)
    }

    func testAnyEnvelopeRequiresObjectPayload() {
        let arrayPayload = """
            {"version":1,"id":"550e8400-e29b-41d4-a716-446655440000","type":"ping",
             "timestamp":"2026-12-19T13:00:00.000Z",
             "sourceDeviceId":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
             "payload":[]}
            """
        XCTAssertThrowsError(
            try MacroidJSON.decode(AnyEnvelope.self, from: Data(arrayPayload.utf8))
        )

        let primitivePayload = """
            {"version":1,"id":"550e8400-e29b-41d4-a716-446655440000","type":"ping",
             "timestamp":"2026-12-19T13:00:00.000Z",
             "sourceDeviceId":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
             "payload":"nope"}
            """
        XCTAssertThrowsError(
            try MacroidJSON.decode(AnyEnvelope.self, from: Data(primitivePayload.utf8))
        )
    }

    func testAnyEnvelopeAcceptsObjectPayload() throws {
        let envelope = try MacroidJSON.decode(AnyEnvelope.self, from: Data(pingJSON.utf8))
        guard case .object = envelope.payload else {
            return XCTFail("payload should decode as a JSON object")
        }
    }

    func testAnyEnvelopeRejectsUnknownTopLevelKeys() {
        let raw = """
            {"version":1,"id":"550e8400-e29b-41d4-a716-446655440000","type":"ping",
             "timestamp":"2026-12-19T13:00:00.000Z",
             "sourceDeviceId":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
             "payload":{"nonce":"33333333-3333-4333-8333-333333333333"},
             "extra":1}
            """
        XCTAssertThrowsError(
            try MacroidJSON.decode(AnyEnvelope.self, from: Data(raw.utf8))
        )
    }
}
