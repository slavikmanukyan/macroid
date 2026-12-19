package dev.macroid.ui

import dev.macroid.shizuku.ShizukuAutoSyncStatus

enum class ChecklistMark {
    COMPLETE,
    CURRENT,
    PENDING,
}

data class SetupChecklistStep(
    val key: String,
    val mark: ChecklistMark,
)

enum class ShizukuSetupAction {
    NONE,
    OPEN_SHIZUKU,
    GRANT_PERMISSION,
}

/**
 * Maps live Shizuku status onto the four setup steps shown in Settings:
 * Installed → Running → Permission granted → Active.
 */
object ShizukuSetupChecklist {
    const val INSTALLED = "installed"
    const val RUNNING = "running"
    const val PERMISSION = "permission"
    const val ACTIVE = "active"

    val keys: List<String> = listOf(INSTALLED, RUNNING, PERMISSION, ACTIVE)

    fun steps(status: ShizukuAutoSyncStatus): List<SetupChecklistStep> {
        val currentIndex = when (status) {
            ShizukuAutoSyncStatus.DISABLED -> -1
            ShizukuAutoSyncStatus.NOT_INSTALLED -> 0
            ShizukuAutoSyncStatus.NOT_RUNNING,
            ShizukuAutoSyncStatus.UNSUPPORTED,
            -> 1
            ShizukuAutoSyncStatus.PERMISSION_REQUIRED -> 2
            ShizukuAutoSyncStatus.CONNECTING,
            ShizukuAutoSyncStatus.DISCONNECTED,
            -> 3
            ShizukuAutoSyncStatus.ACTIVE -> keys.size
        }
        return keys.mapIndexed { index, key ->
            val mark = when {
                currentIndex < 0 -> ChecklistMark.PENDING
                index < currentIndex -> ChecklistMark.COMPLETE
                index == currentIndex -> ChecklistMark.CURRENT
                currentIndex >= keys.size -> ChecklistMark.COMPLETE
                else -> ChecklistMark.PENDING
            }
            SetupChecklistStep(key, mark)
        }
    }

    fun action(status: ShizukuAutoSyncStatus): ShizukuSetupAction = when (status) {
        ShizukuAutoSyncStatus.NOT_INSTALLED,
        ShizukuAutoSyncStatus.NOT_RUNNING,
        ShizukuAutoSyncStatus.UNSUPPORTED,
        ShizukuAutoSyncStatus.DISCONNECTED,
        -> ShizukuSetupAction.OPEN_SHIZUKU
        ShizukuAutoSyncStatus.PERMISSION_REQUIRED -> ShizukuSetupAction.GRANT_PERMISSION
        ShizukuAutoSyncStatus.DISABLED,
        ShizukuAutoSyncStatus.CONNECTING,
        ShizukuAutoSyncStatus.ACTIVE,
        -> ShizukuSetupAction.NONE
    }
}

/**
 * Maps notification mirroring + Notification Access onto the three setup steps:
 * Toggle on → Grant access → Granted.
 */
object NotificationSetupChecklist {
    const val TOGGLE = "toggle"
    const val GRANT = "grant"
    const val GRANTED = "granted"

    val keys: List<String> = listOf(TOGGLE, GRANT, GRANTED)

    fun steps(mirroringEnabled: Boolean, accessGranted: Boolean): List<SetupChecklistStep> {
        val currentIndex = when {
            !mirroringEnabled -> 0
            !accessGranted -> 1
            else -> keys.size
        }
        return keys.mapIndexed { index, key ->
            val mark = when {
                index < currentIndex -> ChecklistMark.COMPLETE
                index == currentIndex -> ChecklistMark.CURRENT
                currentIndex >= keys.size -> ChecklistMark.COMPLETE
                else -> ChecklistMark.PENDING
            }
            SetupChecklistStep(key, mark)
        }
    }
}
