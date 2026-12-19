import Foundation
import MacroidTransport

/// Persistence seam for device tokens used by unit tests and metadata reload.
/// Production pairing tokens live in `MacroidTransport.KeychainTokenStore`
/// (`dev.macroid.tokens`) as JSON `PairedDevice` records.
protocol TokenStoring: Sendable {
    func save(token: DeviceToken, for deviceId: String) throws
    func token(for deviceId: String) throws -> DeviceToken?
    func delete(deviceId: String) throws
    func allDeviceIds() throws -> [String]
}
