import Foundation
import Network

enum ConnectionIOError: Error {
    case closed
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

    func readHTTPRequest(maxHeaderBytes: Int, maxBodyBytes: Int) async throws -> HTTPRequest {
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
            try await fill()
        }
    }

    func readWebSocketFrame(maxFrameBytes: Int) async throws -> WebSocketFrame {
        while true {
            if let parsed = try WebSocketCodec.parseFrame(
                from: buffer,
                maxFrameBytes: maxFrameBytes,
                requireMask: true
            ) {
                buffer = Data(buffer.dropFirst(parsed.1))
                return parsed.0
            }
            try await fill()
        }
    }

    private func fill() async throws {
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
        buffer.append(chunk)
    }
}
