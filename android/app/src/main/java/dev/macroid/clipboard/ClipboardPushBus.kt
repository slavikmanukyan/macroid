package dev.macroid.clipboard

/**
 * In-process bus so the service agent can subscribe without UI coupling.
 *
 * When [engine] is bound, captured publishes (app-focus resume, share sheet)
 * run through the same loop-guard, size-cap, sensitive skip, and no-restamp
 * path as [ClipboardPushTrigger.requestPush].
 */
object ClipboardPushBus {
    @Volatile
    var listener: ((dev.macroid.protocol.ClipboardSnapshot, ClipboardPushReason) -> Unit)? = null

    @Volatile
    var trigger: ClipboardPushTrigger? = null

    @Volatile
    var engine: ClipboardEngine? = null

    fun bind(engine: ClipboardEngine) {
        this.engine = engine
        this.trigger = engine
    }

    fun unbind() {
        engine = null
        trigger = null
    }

    fun requestPush(reason: ClipboardPushReason) {
        val boundEngine = engine
        if (boundEngine != null) {
            if (!boundEngine.tryRequestPush(reason)) return
            val outbound = boundEngine.lastOutbound ?: return
            listener?.invoke(
                dev.macroid.protocol.ClipboardSnapshot(
                    text = outbound.update.text,
                    sha256 = outbound.update.sha256,
                    byteLength = outbound.update.byteLength,
                ),
                reason,
            )
            return
        }
        trigger?.requestPush(reason)
    }

    fun publish(
        snapshot: dev.macroid.protocol.ClipboardSnapshot,
        reason: ClipboardPushReason,
        sensitive: Boolean = false,
    ) {
        val bound = engine
        if (bound != null) {
            if (!bound.tryAcceptCapturedText(snapshot.text, reason, sensitive = sensitive)) return
        }
        listener?.invoke(snapshot, reason)
    }
}
