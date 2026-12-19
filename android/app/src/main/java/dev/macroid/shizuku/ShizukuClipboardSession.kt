package dev.macroid.shizuku

/**
 * Opt-in Shizuku clipboard session. Starts only after the user enables the
 * setting. Binder death, permission loss, and disable all tear the UserService
 * down; a later binder-received event rebinds automatically.
 *
 * State transitions are serialized so Shizuku binder-thread callbacks cannot
 * race Main-thread enable / refresh calls.
 */
class ShizukuClipboardSession(
    private val gateway: ShizukuGateway,
    private val userService: ShizukuUserServiceClient,
    private val onClip: (text: String?, sensitive: Boolean, itemCount: Int) -> Unit,
    private val onStatus: (ShizukuAutoSyncStatus) -> Unit = {},
    private val scheduler: ShizukuRebindScheduler = ImmediateShizukuRebindScheduler,
    private val maxConsecutiveRebinds: Int = MAX_CONSECUTIVE_REBINDS,
    private val backoffMs: (attempt: Int) -> Long = ::defaultBackoffMs,
) {
    private val lock = Any()

    var enabled: Boolean = false
        private set

    var status: ShizukuAutoSyncStatus = ShizukuAutoSyncStatus.DISABLED
        private set

    private var binding: Boolean = false
    private var started: Boolean = false
    private var consecutiveRebindFailures: Int = 0
    private var listenerRegistrationFailed: Boolean = false
    private var cancelPendingRebind: (() -> Unit)? = null

    fun start() {
        synchronized(lock) {
            if (started) return
            started = true
            gateway.addBinderReceivedListener { onBinderReceived() }
            gateway.addBinderDeadListener { onBinderDead() }
            gateway.addPermissionResultListener { onPermissionResult() }
            evaluateLocked()
        }
    }

    fun stop() {
        synchronized(lock) {
            if (!started) return
            started = false
            cancelScheduledRebindLocked()
            teardownLocked(unbind = true)
            gateway.removeListeners()
            enabled = false
            consecutiveRebindFailures = 0
            listenerRegistrationFailed = false
            publishLocked(ShizukuAutoSyncStatus.DISABLED)
        }
    }

    fun setEnabled(value: Boolean) {
        synchronized(lock) {
            enabled = value
            if (!started) {
                started = true
                gateway.addBinderReceivedListener { onBinderReceived() }
                gateway.addBinderDeadListener { onBinderDead() }
                gateway.addPermissionResultListener { onPermissionResult() }
            }
            if (!value) {
                cancelScheduledRebindLocked()
                teardownLocked(unbind = true)
                consecutiveRebindFailures = 0
                listenerRegistrationFailed = false
                publishLocked(ShizukuAutoSyncStatus.DISABLED)
                return
            }
            consecutiveRebindFailures = 0
            listenerRegistrationFailed = false
            evaluateLocked()
        }
    }

    fun requestPermission(requestCode: Int = PERMISSION_REQUEST_CODE) {
        synchronized(lock) {
            if (!enabled) return
            val availability = gateway.availability()
            if (!availability.binderAlive || availability.permissionGranted) {
                evaluateLocked()
                return
            }
            runCatching { gateway.requestPermission(requestCode) }
            publishStatusLocked()
        }
    }

    fun refresh() {
        synchronized(lock) {
            consecutiveRebindFailures = 0
            listenerRegistrationFailed = false
            cancelScheduledRebindLocked()
            evaluateLocked()
        }
    }

    fun onUserServiceConnected() {
        synchronized(lock) {
            binding = false
            cancelScheduledRebindLocked()
            if (!enabled) {
                teardownLocked(unbind = true)
                publishLocked(ShizukuAutoSyncStatus.DISABLED)
                return
            }
            val watching = runCatching { userService.startWatching(onClip) }.getOrDefault(false)
            if (!watching) {
                listenerRegistrationFailed = true
                teardownLocked(unbind = true)
                publishLocked(ShizukuAutoSyncStatus.UNSUPPORTED)
                return
            }
            consecutiveRebindFailures = 0
            listenerRegistrationFailed = false
            publishStatusLocked()
        }
    }

    fun onUserServiceDisconnected() {
        synchronized(lock) {
            binding = false
            runCatching { userService.stopWatching() }
            if (userService.isBound) {
                runCatching { gateway.unbindUserService() }
            }
            if (!enabled) {
                publishLocked(ShizukuAutoSyncStatus.DISABLED)
                return
            }
            consecutiveRebindFailures += 1
            publishStatusLocked()
            scheduleRebindLocked()
        }
    }

    fun evaluate() {
        synchronized(lock) {
            evaluateLocked()
        }
    }

    private fun evaluateLocked() {
        if (!started) return
        if (!enabled) {
            cancelScheduledRebindLocked()
            teardownLocked(unbind = true)
            publishLocked(ShizukuAutoSyncStatus.DISABLED)
            return
        }
        if (listenerRegistrationFailed) {
            publishLocked(ShizukuAutoSyncStatus.UNSUPPORTED)
            return
        }
        val availability = availabilityLocked()
        val next = ShizukuStatusResolver.resolve(
            enabled = true,
            availability = availability,
            userServiceBound = userService.isBound,
            binding = binding,
        )
        when (next) {
            ShizukuAutoSyncStatus.ACTIVE,
            ShizukuAutoSyncStatus.CONNECTING,
            -> publishLocked(next)
            ShizukuAutoSyncStatus.DISCONNECTED -> bindIfPossibleLocked(availability)
            else -> {
                cancelScheduledRebindLocked()
                teardownLocked(unbind = userService.isBound || binding)
                publishLocked(next)
            }
        }
    }

    private fun bindIfPossibleLocked(availability: ShizukuAvailability) {
        if (!availability.binderAlive || !availability.permissionGranted || availability.preV11) {
            publishStatusLocked()
            return
        }
        if (userService.isBound || binding) {
            publishStatusLocked()
            return
        }
        if (consecutiveRebindFailures >= maxConsecutiveRebinds) {
            publishLocked(ShizukuAutoSyncStatus.DISCONNECTED)
            return
        }
        binding = true
        publishLocked(ShizukuAutoSyncStatus.CONNECTING)
        val bound = runCatching { gateway.bindUserService() }.isSuccess
        if (!bound) {
            binding = false
            consecutiveRebindFailures += 1
            publishLocked(ShizukuAutoSyncStatus.DISCONNECTED)
            scheduleRebindLocked()
        }
    }

    private fun scheduleRebindLocked() {
        if (!started || !enabled) return
        if (listenerRegistrationFailed) return
        if (consecutiveRebindFailures >= maxConsecutiveRebinds) {
            publishLocked(ShizukuAutoSyncStatus.DISCONNECTED)
            return
        }
        val availability = availabilityLocked()
        if (!availability.binderAlive || !availability.permissionGranted || availability.preV11) {
            return
        }
        cancelScheduledRebindLocked()
        val delay = backoffMs(consecutiveRebindFailures.coerceAtLeast(1))
        cancelPendingRebind = scheduler.schedule(delay) {
            synchronized(lock) {
                cancelPendingRebind = null
                if (!started || !enabled) return@synchronized
                evaluateLocked()
            }
        }
    }

    private fun onBinderReceived() {
        synchronized(lock) {
            consecutiveRebindFailures = 0
            listenerRegistrationFailed = false
            cancelScheduledRebindLocked()
            evaluateLocked()
        }
    }

    private fun onBinderDead() {
        synchronized(lock) {
            cancelScheduledRebindLocked()
            teardownLocked(unbind = true)
            publishStatusLocked()
        }
    }

    private fun onPermissionResult() {
        synchronized(lock) {
            consecutiveRebindFailures = 0
            listenerRegistrationFailed = false
            cancelScheduledRebindLocked()
            evaluateLocked()
        }
    }

    private fun teardownLocked(unbind: Boolean) {
        val shouldUnbind = unbind && (userService.isBound || binding)
        binding = false
        runCatching { userService.stopWatching() }
        if (shouldUnbind) {
            runCatching { gateway.unbindUserService() }
        }
    }

    private fun cancelScheduledRebindLocked() {
        cancelPendingRebind?.invoke()
        cancelPendingRebind = null
    }

    private fun availabilityLocked(): ShizukuAvailability {
        return runCatching { gateway.availability() }.getOrElse {
            ShizukuAvailability(
                installed = false,
                binderAlive = false,
                preV11 = false,
                permissionGranted = false,
            )
        }
    }

    private fun publishStatusLocked() {
        publishLocked(
            ShizukuStatusResolver.resolve(
                enabled = enabled,
                availability = availabilityLocked(),
                userServiceBound = userService.isBound,
                binding = binding,
            )
        )
    }

    private fun publishLocked(next: ShizukuAutoSyncStatus) {
        status = next
        onStatus(next)
    }

    companion object {
        const val PERMISSION_REQUEST_CODE = 1001
        const val MAX_CONSECUTIVE_REBINDS = 5

        fun defaultBackoffMs(attempt: Int): Long {
            val shift = (attempt - 1).coerceIn(0, 4)
            return (250L shl shift).coerceAtMost(4_000L)
        }
    }
}
