package dev.macroid.protocol

/**
 * Feature module that handles one envelope namespace (`clipboard`, `file`, …).
 */
interface MessageHandling {
    val namespace: String
    suspend fun handle(envelope: Envelope)
}

/**
 * Namespace-keyed registry so parallel feature agents do not share one callback.
 */
class MessageRouter {
    private val handlers = linkedMapOf<String, MessageHandling>()

    fun register(handler: MessageHandling) {
        handlers[handler.namespace] = handler
    }

    fun unregister(namespace: String) {
        handlers.remove(namespace)
    }

    fun registeredNamespaces(): List<String> = handlers.keys.sorted()

    /** Unknown namespaces are ignored (PROTOCOL.md §4). */
    suspend fun dispatch(envelope: Envelope) {
        val handler = handlers[namespaceOf(envelope.type)] ?: return
        handler.handle(envelope)
    }

    companion object {
        fun namespaceOf(type: String): String {
            if (type == MessageTypes.PING || type == MessageTypes.PONG) return type
            val dot = type.indexOf('.')
            return if (dot <= 0) type else type.substring(0, dot)
        }
    }
}
