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

    func testPendingFileDropOverridesMenuBarSymbol() {
        XCTAssertEqual(SyncStatus.connected.menuBarSymbol(pendingFileDrop: false), "rectangle.on.rectangle.fill")
        XCTAssertEqual(SyncStatus.connected.menuBarSymbol(pendingFileDrop: true), SyncStatus.pendingFileDropMenuBarSymbol)
        XCTAssertEqual(SyncStatus.waiting.menuBarSymbol(pendingFileDrop: true), "arrow.down.circle.fill")
        XCTAssertEqual(SyncStatus.paused.menuBarSymbol(pendingFileDrop: true), "arrow.down.circle.fill")
        XCTAssertEqual(SyncStatus.tailscaleOffline.menuBarSymbol(pendingFileDrop: true), "arrow.down.circle.fill")
    }
}
