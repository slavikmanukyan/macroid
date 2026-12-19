package dev.macroid.ui

/**
 * Transfer copy and timing helpers that stay free of Compose so unit tests
 * can cover formatting math and the completion-chip dismiss window.
 */
object TransferUi {
    const val COMPLETION_DISMISS_MS = 8_000L

    fun percent(fraction: Float): Int =
        (fraction.coerceIn(0f, 1f) * 100f).toInt()

    fun percent(transferred: Int, total: Int): Int {
        if (total <= 0) return 100
        return percent(transferred.toFloat() / total.toFloat())
    }

    fun isInbound(direction: String?, label: String? = null): Boolean {
        if (direction == "in") return true
        if (direction == "out") return false
        return label?.contains("Receiv", ignoreCase = true) == true
    }

    fun shouldClearCompletion(shownAtMs: Long, nowMs: Long, dismissAfterMs: Long = COMPLETION_DISMISS_MS): Boolean {
        if (shownAtMs <= 0L) return false
        return nowMs - shownAtMs >= dismissAfterMs
    }
}
