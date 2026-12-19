import XCTest
@testable import MacroidProtocol

final class ISO8601CodingTests: XCTestCase {
    func testParsesFractionalZ() {
        XCTAssertNotNil(MacroidJSON.parseISO8601("2026-12-19T13:00:00.000Z"))
    }

    func testParsesWholeSecondsZ() {
        XCTAssertNotNil(MacroidJSON.parseISO8601("2026-12-19T13:00:00Z"))
    }

    func testParsesPlusZeroOffset() {
        XCTAssertNotNil(MacroidJSON.parseISO8601("2026-12-19T13:00:00.000+00:00"))
        XCTAssertNotNil(MacroidJSON.parseISO8601("2026-12-19T13:00:00+00:00"))
    }

    func testEncodesUTCZ() {
        let date = MacroidJSON.parseISO8601("2026-12-19T13:00:00.000Z")!
        let encoded = MacroidJSON.formatISO8601(date)
        XCTAssertTrue(encoded.hasSuffix("Z"), encoded)
        XCTAssertFalse(encoded.contains("+00:00"), encoded)
    }

    func testDecodesGoldenEnvelopeVectors() throws {
        let dir = try vectorsDirectory()
        let files = try FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil)
            .filter { $0.lastPathComponent.hasPrefix("envelope.") && $0.pathExtension == "json" }
        XCTAssertFalse(files.isEmpty, "expected envelope.*.json golden vectors")

        for file in files {
            let data = try Data(contentsOf: file)
            let vector = try JSONSerialization.jsonObject(with: data) as! [String: Any]
            let document = vector["document"] as! [String: Any]
            let payload = try JSONSerialization.data(withJSONObject: document)
            let envelope = try MacroidJSON.decode(AnyEnvelope.self, from: payload)
            XCTAssertEqual(envelope.version, 1, file.lastPathComponent)
            XCTAssertFalse(envelope.sourceDeviceId.description.isEmpty)
        }
    }

    private func vectorsDirectory() throws -> URL {
        var url = URL(fileURLWithPath: #filePath)
        for _ in 0..<8 {
            url.deleteLastPathComponent()
            let candidate = url.appendingPathComponent("tests/protocol/vectors/valid")
            if FileManager.default.fileExists(atPath: candidate.path) {
                return candidate
            }
        }
        XCTFail("golden vectors not found relative to \(#filePath)")
        struct MissingGoldenVectors: Error {}
        throw MissingGoldenVectors()
    }
}
