package dev.macroid.shizuku

/**
 * Opt-in Shizuku clipboard session. Starts only after the user enables the
 * setting. Binder death, permission loss, and disable all tear the UserService
 * down; a later binder-received event rebinds automatically.
 */
class ShizukuClipboardSession(
    private val gateway: ShizukuGateway,
    private val userService: ShizukuUserServiceClient,
    private val onClip: (text: String?, sensitive: Boolean, itemCount: Int) -> Unit,
    private val onStatus: (ShizukuAutoSyncStatus) -> Unit = {},
) {
    var enabled: Boolean = false
        private set

    var status: ShizukuAutoSyncStatus = ShizukuAutoSyncStatus.DISABLED
        private set

    private var binding: Boolean = false
    private var started: Boolean = false

    fun start() {
        if (started) return
        started = true
        gateway.addBinderReceivedListener { onBinderReceived() }
        gateway.addBinderDeadListener { onBinderDead() }
        gateway.addPermissionResultListener { onPermissionResult() }
        evaluate()
    }

    fun stop() {
        if (!started) return
        started = false
        teardown(unbind = true)
        gateway.removeListeners()
        enabled = false
        publish(ShizukuAutoSyncStatus.DISABLED)
    }

    fun setEnabled(value: Boolean) {
        enabled = value
        if (!started) start()
        if (!value) {
            teardown(unbind = true)
            publish(ShizukuAutoSyncStatus.DISABLED)
            return
        }
        evaluate()
    }

    fun requestPermission(requestCode: Int = PERMISSION_REQUEST_CODE) {
        if (!enabled) return
        val availability = gateway.availability()
        if (!availability.binderAlive || availability.permissionGranted) {
            evaluate()
            return
        }
        runCatching { gateway.requestPermission(requestCode) }
        publishStatus()
    }

    fun onUserServiceConnected() {
        binding = false
        if (!enabled) {
            teardown(unbind = true)
            publish(ShizukuAutoSyncStatus.DISABLED)
            return
        }
        runCatching { userService.startWatching(onClip) }
        publishStatus()
    }

    fun onUserServiceDisconnected() {
        binding = false
        runCatching { userService.stopWatching() }
        if (!enabled) {
            publish(ShizukuAutoSyncStatus.DISABLED)
            return
        }
        publishStatus()
        evaluate()
    }

    fun evaluate() {
        if (!started) return
        if (!enabled) {
            teardown(unbind = true)
            publish(ShizukuAutoSyncStatus.DISABLED)
            return
        }
        val availability = runCatching { gateway.availability() }.getOrElse {
            ShizukuAvailability(
                installed = false,
                binderAlive = false,
                preV11 = false,
                permissionGranted = false,
            )
        }
        val next = ShizukuStatusResolver.resolve(
            enabled = true,
            availability = availability,
            userServiceBound = userService.isBound,
            binding = binding,
        )
        when (next) {
            ShizukuAutoSyncStatus.ACTIVE,
            ShizukuAutoSyncStatus.CONNECTING,
            -> publish(next)
            ShizukuAutoSyncStatus.DISCONNECTED -> {
                bindIfPossible(availability)
            }
            else -> {
                teardown(unbind = userService.isBound || binding)
                publish(next)
            }
        }
    }

    private fun bindIfPossible(availability: ShizukuAvailability) {
        if (!availability.binderAlive || !availability.permissionGranted || availability.preV11) {
            publishStatus()
            return
        }
        if (userService.isBound || binding) {
            publishStatus()
            return
        }
        binding = true
        publish(ShizukuAutoSyncStatus.CONNECTING)
        val bound = runCatching { gateway.bindUserService() }.isSuccess
        if (!bound) {
            binding = false
            publish(ShizukuAutoSyncStatus.DISCONNECTED)
        }
    }

    private fun onBinderReceived() {
        evaluate()
    }

    private fun onBinderDead() {
        binding = false
        runCatching { userService.stopWatching() }
        publishStatus()
    }

    private fun onPermissionResult() {
        evaluate()
    }

    private fun teardown(unbind: Boolean) {
        binding = false
        runCatching { userService.stopWatching() }
        if (unbind) {
            runCatching { gateway.unbindUserService() }
        }
    }

    private fun publishStatus() {
        val availability = runCatching { gateway.availability() }.getOrElse {
            ShizukuAvailability(false, false, false, false)
        }
        publish(
            ShizukuStatusResolver.resolve(
                enabled = enabled,
                availability = availability,
                userServiceBound = userService.isBound,
                binding = binding,
            )
        )
    }

    private fun publish(next: ShizukuAutoSyncStatus) {
        status = next
        onStatus(next)
    }

    companion object {
        const val PERMISSION_REQUEST_CODE = 1001
    }
}
