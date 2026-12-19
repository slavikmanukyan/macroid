import Foundation

/// Splits and reassembles `clipboard.image` chunks. Binary WebSocket frames stay reserved.
public enum ClipboardImageChunks: Sendable {
    public static func chunkCount(for byteLength: Int, chunkSize: Int = MacroidConstants.maxImageChunkBytes) -> Int {
        max(1, Int(ceil(Double(byteLength) / Double(chunkSize))))
    }

    public static func split(
        data: Data,
        mimeType: String,
        width: Int,
        height: Int,
        transferId: LowercaseUUID = LowercaseUUID(),
        originApp: String? = nil,
        sensitive: Bool? = nil,
        chunkSize: Int = MacroidConstants.maxImageChunkBytes
    ) throws -> [ClipboardImage] {
        guard !data.isEmpty else { throw MacroidProtocolError.payloadTooLarge }
        guard data.count <= MacroidConstants.maxClipboardImageBytes else {
            throw MacroidProtocolError.payloadTooLarge
        }
        let digest = ClipboardDigest.sha256(of: data)
        let count = chunkCount(for: data.count, chunkSize: chunkSize)
        var chunks: [ClipboardImage] = []
        chunks.reserveCapacity(count)
        for index in 0..<count {
            let start = index * chunkSize
            let end = min(data.count, start + chunkSize)
            let slice = data.subdata(in: start..<end)
            chunks.append(
                ClipboardImage(
                    transferId: transferId,
                    mimeType: mimeType,
                    width: width,
                    height: height,
                    sha256: digest,
                    byteLength: data.count,
                    chunkIndex: index,
                    chunkCount: count,
                    chunkSha256: ClipboardDigest.sha256(of: slice),
                    chunkByteLength: slice.count,
                    data: slice.base64EncodedString(),
                    originApp: originApp,
                    sensitive: sensitive
                )
            )
        }
        return chunks
    }
}

/// In-memory reassembly of inbound image chunks keyed by `transferId`.
public struct ClipboardImageAssembler: Sendable {
    public static let maxInFlightTransfers = 4
    public struct Transfer: Sendable {
        public var mimeType: String
        public var width: Int
        public var height: Int
        public var sha256: String
        public var byteLength: Int
        public var chunkCount: Int
        public var originApp: String?
        public var sensitive: Bool?
        public var chunks: [Int: Data]
        public var timestamp: Date
        public var sourceDeviceId: String

        public var receivedCount: Int { chunks.count }
        public var isComplete: Bool { chunks.count == chunkCount }

        public func assembled() throws -> Data {
            var output = Data()
            output.reserveCapacity(byteLength)
            for index in 0..<chunkCount {
                guard let chunk = chunks[index] else {
                    throw MacroidProtocolError.byteLengthMismatch
                }
                output.append(chunk)
            }
            guard output.count == byteLength else {
                throw MacroidProtocolError.byteLengthMismatch
            }
            guard ClipboardDigest.sha256(of: output) == sha256 else {
                throw MacroidProtocolError.hashMismatch
            }
            return output
        }
    }

    private var transfers: [String: Transfer] = [:]
    private var order: [String] = []

    public init() {}

    public var inFlightCount: Int { transfers.count }

    public mutating func ingest(
        _ image: ClipboardImage,
        timestamp: Date,
        sourceDeviceId: String
    ) throws -> Transfer {
        try image.validateChunkInvariants()
        let decoded = try image.decodedChunk()
        let key = image.transferId.description
        if transfers[key] == nil {
            evictOldestIfNeeded()
        }
        var transfer = transfers[key] ?? Transfer(
            mimeType: image.mimeType,
            width: image.width,
            height: image.height,
            sha256: image.sha256,
            byteLength: image.byteLength,
            chunkCount: image.chunkCount,
            originApp: image.originApp,
            sensitive: image.sensitive,
            chunks: [:],
            timestamp: timestamp,
            sourceDeviceId: sourceDeviceId
        )
        if transfer.sha256 != image.sha256 || transfer.chunkCount != image.chunkCount {
            remove(key)
            throw MacroidProtocolError.hashMismatch
        }
        transfer.chunks[image.chunkIndex] = decoded
        transfers[key] = transfer
        if transfers[key] != nil, !order.contains(key) {
            order.append(key)
        }
        if transfer.isComplete {
            remove(key)
        }
        return transfer
    }

    public mutating func cancel(_ transferId: LowercaseUUID) {
        remove(transferId.description)
    }

    public func progress(for transferId: LowercaseUUID) -> (received: Int, total: Int)? {
        guard let transfer = transfers[transferId.description] else { return nil }
        return (transfer.receivedCount, transfer.chunkCount)
    }

    private mutating func evictOldestIfNeeded() {
        while transfers.count >= Self.maxInFlightTransfers, let oldest = order.first {
            remove(oldest)
        }
    }

    private mutating func remove(_ key: String) {
        transfers.removeValue(forKey: key)
        order.removeAll { $0 == key }
    }
}
