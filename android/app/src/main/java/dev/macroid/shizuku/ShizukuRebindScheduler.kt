package dev.macroid.shizuku

/**
 * Schedules automatic UserService rebinds. Production posts onto the main
 * looper with backoff; JVM tests can run tasks immediately or hold them.
 */
fun interface ShizukuRebindScheduler {
    /**
     * @return a cancel callback for the scheduled action.
     */
    fun schedule(delayMs: Long, action: () -> Unit): () -> Unit
}

object ImmediateShizukuRebindScheduler : ShizukuRebindScheduler {
    override fun schedule(delayMs: Long, action: () -> Unit): () -> Unit {
        action()
        return {}
    }
}
