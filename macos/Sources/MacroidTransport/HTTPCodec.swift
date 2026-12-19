import Foundation

struct HTTPRequest: Sendable {
    var method: String
    var path: String
    var query: [String: String]
    var hasQueryString: Bool
    var headers: [String: String]
    var body: Data

    func header(_ name: String) -> String? {
        headers[name.lowercased()]
    }

    var authorization: String? { header("authorization") }

    var wantsWebSocketUpgrade: Bool {
        let upgrade = header("upgrade")?.lowercased() ?? ""
        let connection = header("connection")?.lowercased() ?? ""
        return upgrade == "websocket" && connection.split(separator: ",").contains { $0.trimmingCharacters(in: .whitespaces) == "upgrade" }
    }
}

struct HTTPResponse: Sendable {
    var status: Int
    var reason: String
    var headers: [String: String]
    var body: Data

    static func json(status: Int, reason: String, body: Data) -> HTTPResponse {
        HTTPResponse(
            status: status,
            reason: reason,
            headers: [
                "Content-Type": "application/json",
                "Content-Length": String(body.count),
                "Connection": "close"
            ],
            body: body
        )
    }

    static func empty(status: Int, reason: String) -> HTTPResponse {
        HTTPResponse(
            status: status,
            reason: reason,
            headers: [
                "Content-Length": "0",
                "Connection": "close"
            ],
            body: Data()
        )
    }

    static func error(status: Int, reason: String, code: String, headers extra: [String: String] = [:]) -> HTTPResponse {
        let payload = #"{"error":"\#(code)"}"#
        var response = json(status: status, reason: reason, body: Data(payload.utf8))
        for (name, value) in extra {
            response.headers[name] = value
        }
        return response
    }

    static func rateLimited(retryAfterSeconds: Int) -> HTTPResponse {
        error(
            status: 429,
            reason: "Too Many Requests",
            code: "pairing_rate_limited",
            headers: ["Retry-After": String(max(1, retryAfterSeconds))]
        )
    }

    func serialize() -> Data {
        var lines = ["HTTP/1.1 \(status) \(reason)"]
        for (name, value) in headers.sorted(by: { $0.key < $1.key }) {
            lines.append("\(name): \(value)")
        }
        lines.append("")
        lines.append("")
        var data = Data(lines.joined(separator: "\r\n").utf8)
        data.append(body)
        return data
    }
}

enum HTTPParseError: Error {
    case incomplete
    case malformed
    case headerTooLarge
    case bodyTooLarge
}

enum HTTPCodec {
    static func parseRequest(
        from buffer: Data,
        maxHeaderBytes: Int,
        maxBodyBytes: Int
    ) throws -> (HTTPRequest, Int)? {
        let bytes = [UInt8](buffer)
        guard let headerEnd = indexOfHeaderTerminator(in: bytes) else {
            if bytes.count > maxHeaderBytes {
                throw HTTPParseError.headerTooLarge
            }
            return nil
        }
        if headerEnd > maxHeaderBytes {
            throw HTTPParseError.headerTooLarge
        }
        guard let headerText = String(bytes: bytes[0..<headerEnd], encoding: .utf8) else {
            throw HTTPParseError.malformed
        }
        let lines = headerText.split(separator: "\r\n", omittingEmptySubsequences: false).map(String.init)
        guard let requestLine = lines.first else { throw HTTPParseError.malformed }
        let parts = requestLine.split(separator: " ")
        guard parts.count == 3 else { throw HTTPParseError.malformed }
        let method = String(parts[0]).uppercased()
        let target = String(parts[1])
        let (path, query, hasQueryString) = splitTarget(target)

        var headers: [String: String] = [:]
        for line in lines.dropFirst() where !line.isEmpty {
            guard let colon = line.firstIndex(of: ":") else { throw HTTPParseError.malformed }
            let name = line[..<colon].trimmingCharacters(in: .whitespaces).lowercased()
            let value = line[line.index(after: colon)...].trimmingCharacters(in: .whitespaces)
            if let existing = headers[name] {
                headers[name] = existing + ", " + value
            } else {
                headers[name] = value
            }
        }

        let bodyStart = headerEnd + 4
        let contentLength = Int(headers["content-length"] ?? "0") ?? -1
        guard contentLength >= 0 else { throw HTTPParseError.malformed }
        if contentLength > maxBodyBytes {
            throw HTTPParseError.bodyTooLarge
        }
        if bytes.count < bodyStart + contentLength {
            return nil
        }
        let body = Data(bytes[bodyStart..<(bodyStart + contentLength)])
        let request = HTTPRequest(
            method: method,
            path: path,
            query: query,
            hasQueryString: hasQueryString,
            headers: headers,
            body: body
        )
        return (request, bodyStart + contentLength)
    }

    static func switchingProtocols(accept: String) -> Data {
        let text = [
            "HTTP/1.1 101 Switching Protocols",
            "Upgrade: websocket",
            "Connection: Upgrade",
            "Sec-WebSocket-Accept: \(accept)",
            "",
            ""
        ].joined(separator: "\r\n")
        return Data(text.utf8)
    }

    private static func indexOfHeaderTerminator(in bytes: [UInt8]) -> Int? {
        guard bytes.count >= 4 else { return nil }
        for index in 0...(bytes.count - 4) {
            if bytes[index] == 13,
               bytes[index + 1] == 10,
               bytes[index + 2] == 13,
               bytes[index + 3] == 10 {
                return index
            }
        }
        return nil
    }

    private static func splitTarget(_ target: String) -> (String, [String: String], Bool) {
        let pieces = target.split(separator: "?", maxSplits: 1, omittingEmptySubsequences: false)
        let path = String(pieces[0])
        var query: [String: String] = [:]
        let hasQueryString = pieces.count == 2
        if hasQueryString {
            for pair in pieces[1].split(separator: "&") {
                let kv = pair.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
                let key = String(kv[0]).removingPercentEncoding ?? String(kv[0])
                let value = kv.count == 2 ? (String(kv[1]).removingPercentEncoding ?? String(kv[1])) : ""
                query[key] = value
            }
        }
        return (path, query, hasQueryString)
    }
}
