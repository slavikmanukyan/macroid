import Foundation

/// Feature module that handles one envelope namespace (`clipboard`, `file`, …).
public protocol MessageHandling: Sendable {
    /// Namespace without a trailing dot. `ping` / `pong` use namespace `ping` / `pong`.
    var namespace: String { get }
    func handle(_ envelope: AnyEnvelope) async
}

/// Namespace-keyed registry so parallel feature agents do not share one callback.
public actor MessageRouter {
    private var handlers: [String: any MessageHandling] = [:]

    public init() {}

    public func register(_ handler: any MessageHandling) {
        handlers[handler.namespace] = handler
    }

    public func unregister(namespace: String) {
        handlers.removeValue(forKey: namespace)
    }

    public func registeredNamespaces() -> [String] {
        handlers.keys.sorted()
    }

    /// Dispatch by namespace. Unknown namespaces are ignored (PROTOCOL.md §4).
    public func dispatch(_ envelope: AnyEnvelope) async {
        let namespace = Self.namespace(of: envelope.type)
        guard let handler = handlers[namespace] else { return }
        await handler.handle(envelope)
    }

    public static func namespace(of type: MessageType) -> String {
        namespace(of: type.rawValue)
    }

    public static func namespace(of rawType: String) -> String {
        if rawType == "ping" || rawType == "pong" {
            return rawType
        }
        if let dot = rawType.firstIndex(of: ".") {
            return String(rawType[..<dot])
        }
        return rawType
    }
}
