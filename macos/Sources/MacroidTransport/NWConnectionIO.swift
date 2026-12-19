import Foundation
import Network

enum ConnectionIOError: Error {
    case closed
    case timedOut
    case failed(Error)
}

/// Async helpers around `NWConnection` for the HTTP/WS host.
final class NWConnectionIO: @unchecked Sendable {
    let connection: NWConnection
    private let queue: DispatchQueue
    private var buffer = Data()

    init(connection: NWConnection, queue: DispatchQueue) {
        self.connection = connection
        self.queue = queue
    }

    var remoteHost: String? {
        switch connection.endpoint {
        case .hostPort(let host, _):
            switch host {
            case .ipv4(let address):
                return address.debugDescription
            case .ipv6(let address):
                return address.debugDescription
            case .name(let name, _):
                return name
            @unknown default:
                return nil
            }
        default:
            return nil
        }
    }

    func start() {
        connection.start(queue: queue)
    }

    func cancel() {
        connection.cancel()
    }

    func send(_ data: Data) async throws {
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            connection.send(content: data, completion: .contentProcessed { error in
                if let error {
                    continuation.resume(throwing: ConnectionIOError.failed(error))
                } else {
                    continuation.resume()
                }
            })
        }
    }

    func readHTTPRequest(
        maxHeaderBytes: Int,
        maxBodyBytes: Int,
        timeout: TimeInterval
    ) async throws -> HTTPRequest {
        try await withThrowingTaskGroup(of: HTTPRequest.self) { group in
            group.addTask {
                try await self.readHTTPRequestBody(
                    maxHeaderBytes: maxHeaderBytes,
                    maxBodyBytes: maxBodyBytes
                )
            }
            group.addTask {
                let nanoseconds = UInt64(max(timeout, 0.05) * 1_000_000_000)
                do {
                    try await Task.sleep(nanoseconds: nanoseconds)
                } catch {
                    throw error
                }
                self.cancel()
                throw ConnectionIOError.timedOut
            }
            guard let request = try await group.next() else {
                throw ConnectionIOError.closed
            }
            group.cancelAll()
            return request
        }
    }

    private func readHTTPRequestBody(maxHeaderBytes: Int, maxBodyBytes: Int) async throws -> HTTPRequest {
        let maxBufferBytes = maxHeaderBytes + maxBodyBytes + 1_024
        while true {
            do {
                if let parsed = try HTTPCodec.parseRequest(
                    from: buffer,
                    maxHeaderBytes: maxHeaderBytes,
                    maxBodyBytes: maxBodyBytes
                ) {
                    buffer = Data(buffer.dropFirst(parsed.1))
                    return parsed.0
                }
            } catch HTTPParseError.incomplete {
                // keep reading
            }
            try await fill(maxBufferBytes: maxBufferBytes)
        }
    }

    func readWebSocketFrame(maxFrameBytes: Int) async throws -> WebSocketFrame {
        let maxBufferBytes = maxFrameBytes + 32
        while true {
            if let parsed = try WebSocketCodec.parseFrame(
                from: buffer,
                maxFrameBytes: maxFrameBytes,
                requireMask: true
            ) {
                buffer = Data(buffer.dropFirst(parsed.1))
                return parsed.0
            }
            try await fill(maxBufferBytes: maxBufferBytes)
        }
    }

    private func fill(maxBufferBytes: Int) async throws {
        let chunk: Data = try await withCheckedThrowingContinuation { continuation in
            connection.receive(minimumIncompleteLength: 1, maximumLength: 64 * 1024) { data, _, isComplete, error in
                if let error {
                    continuation.resume(throwing: ConnectionIOError.failed(error))
                    return
                }
                if let data, !data.isEmpty {
                    continuation.resume(returning: data)
                    return
                }
                if isComplete {
                    continuation.resume(throwing: ConnectionIOError.closed)
                    return
                }
                continuation.resume(returning: Data())
            }
        }
        if chunk.isEmpty {
            throw ConnectionIOError.closed
        }
        if buffer.count + chunk.count > maxBufferBytes {
            throw ConnectionIOError.failed(TransportError.frameTooLarge)
        }
        buffer.append(chunk)
    }
}
