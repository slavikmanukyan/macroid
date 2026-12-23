import XCTest
import MacroidProtocol
@testable import MacroidTransport

final class FixedPortListenTests: XCTestCase {
    func testLoopbackListenerBindsConfiguredFixedPort() async throws {
        let configuration = TransportConfiguration.loopbackForTesting(port: 17_490)
        let server = try MacroidServer(configuration: configuration)
        try await server.start()
        XCTAssertEqual(server.boundPort, 17_490)

        let (status, data) = try await TestSupport.http(
            port: 17_490,
            method: "GET",
            path: MacroidConstants.healthPath
        )
        XCTAssertEqual(status, 200)
        let health = try MacroidJSON.decode(HealthResponse.self, from: data)
        XCTAssertEqual(health.status, "ok")
        try await server.stop()
    }
}
