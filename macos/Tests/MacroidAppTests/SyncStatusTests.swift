import XCTest
@testable import MacroidApp

final class SyncStatusTests: XCTestCase {
    func testOfflineBeatsOtherFlags() {
        let status = SyncStatus.derive(
            tailscaleOnline: false,
            autoSync: true,
            hasPairedPeer: true,
            peerSessionActive: true
        )
        XCTAssertEqual(status, .tailscaleOffline)
    }

    func testPausedWhenAutoSyncOff() {
        let status = SyncStatus.derive(
            tailscaleOnline: true,
            autoSync: false,
            hasPairedPeer: true,
            peerSessionActive: true
        )
        XCTAssertEqual(status, .paused)
    }

    func testConnectedRequiresPairedActivePeer() {
        XCTAssertEqual(
            SyncStatus.derive(
                tailscaleOnline: true,
                autoSync: true,
                hasPairedPeer: true,
                peerSessionActive: true
            ),
            .connected
        )
        XCTAssertEqual(
            SyncStatus.derive(
                tailscaleOnline: true,
                autoSync: true,
                hasPairedPeer: false,
                peerSessionActive: false
            ),
            .waiting
        )
    }
}
