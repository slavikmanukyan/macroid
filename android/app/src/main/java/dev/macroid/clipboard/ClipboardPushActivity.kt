package dev.macroid.clipboard

import android.app.Activity
import android.os.Bundle
import dev.macroid.protocol.ClipboardDigest

/**
 * Brief transparent activity that gains focus, reads the clipboard, and finishes.
 * Used by the Quick Settings tile and the notification "Push Clipboard" action
 * because Android 10+ blocks clipboard reads unless the app is focused or is
 * the default IME.
 */
class ClipboardPushActivity : Activity() {
    private var pushed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || pushed) return
        pushed = true
        val reason = reasonFromIntent()
        val trigger = ClipboardPushBus.trigger
        if (trigger != null) {
            ClipboardPushBus.requestPush(reason)
        } else {
            val observed = AndroidClipboardAccess(this).read()
            if (observed.itemCount > 0 && !observed.sensitive) {
                val text = observed.text
                if (!text.isNullOrEmpty()) {
                    ClipboardPushBus.publish(
                        ClipboardDigest.snapshot(text),
                        reason
                    )
                }
            }
        }
        finish()
    }

    private fun reasonFromIntent(): ClipboardPushReason {
        val raw = intent?.getStringExtra(EXTRA_REASON) ?: return ClipboardPushReason.APP_FOCUS
        return runCatching { ClipboardPushReason.valueOf(raw) }.getOrDefault(ClipboardPushReason.APP_FOCUS)
    }

    companion object {
        const val EXTRA_REASON = "dev.macroid.clipboard.PUSH_REASON"
    }
}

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

    fun publish(snapshot: dev.macroid.protocol.ClipboardSnapshot, reason: ClipboardPushReason) {
        val bound = engine
        if (bound != null) {
            if (!bound.tryAcceptCapturedText(snapshot.text, reason)) return
        }
        listener?.invoke(snapshot, reason)
    }
}
