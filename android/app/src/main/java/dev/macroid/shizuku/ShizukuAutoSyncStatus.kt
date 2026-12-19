package dev.macroid.shizuku

/**
 * Live status of the opt-in Shizuku background clipboard watcher.
 * Disabled is the default so zero-setup users are never prompted.
 */
enum class ShizukuAutoSyncStatus {
    DISABLED,
    NOT_INSTALLED,
    NOT_RUNNING,
    UNSUPPORTED,
    PERMISSION_REQUIRED,
    CONNECTING,
    ACTIVE,
    DISCONNECTED,
}

data class ShizukuAvailability(
    val installed: Boolean,
    val binderAlive: Boolean,
    val preV11: Boolean,
    val permissionGranted: Boolean,
)

/**
 * Pure status mapping so unit tests can cover install / binder / permission
 * transitions without the Shizuku process.
 */
object ShizukuStatusResolver {
    fun resolve(
        enabled: Boolean,
        availability: ShizukuAvailability,
        userServiceBound: Boolean,
        binding: Boolean,
    ): ShizukuAutoSyncStatus {
        if (!enabled) return ShizukuAutoSyncStatus.DISABLED
        if (availability.binderAlive) {
            if (availability.preV11) return ShizukuAutoSyncStatus.UNSUPPORTED
            if (!availability.permissionGranted) return ShizukuAutoSyncStatus.PERMISSION_REQUIRED
            if (userServiceBound) return ShizukuAutoSyncStatus.ACTIVE
            if (binding) return ShizukuAutoSyncStatus.CONNECTING
            return ShizukuAutoSyncStatus.DISCONNECTED
        }
        if (!availability.installed) return ShizukuAutoSyncStatus.NOT_INSTALLED
        return ShizukuAutoSyncStatus.NOT_RUNNING
    }
}
