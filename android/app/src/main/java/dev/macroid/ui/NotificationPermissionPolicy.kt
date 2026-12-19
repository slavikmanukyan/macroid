package dev.macroid.ui

/**
 * Android 13+ notification permission should be explained in-app before the
 * system prompt. Pre-Tiramisu devices do not need the runtime grant.
 */
object NotificationPermissionPolicy {
    const val TIRAMISU = 33

    fun shouldShowRationale(
        sdkInt: Int,
        permissionGranted: Boolean,
        rationaleHandled: Boolean
    ): Boolean = sdkInt >= TIRAMISU && !permissionGranted && !rationaleHandled
}
