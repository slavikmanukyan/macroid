package dev.macroid.ui

/**
 * Camera availability for pairing QR scan. Paste and manual entry stay
 * available when the camera is missing or permission is denied.
 */
enum class CameraScanAvailability {
    READY,
    NEEDS_PERMISSION,
    NO_CAMERA
}

object CameraScanPolicy {
    fun availability(
        hasCameraHardware: Boolean,
        permissionGranted: Boolean
    ): CameraScanAvailability = when {
        !hasCameraHardware -> CameraScanAvailability.NO_CAMERA
        !permissionGranted -> CameraScanAvailability.NEEDS_PERMISSION
        else -> CameraScanAvailability.READY
    }

    fun canOpenScanner(availability: CameraScanAvailability): Boolean =
        availability == CameraScanAvailability.READY

    fun shouldRequestPermission(availability: CameraScanAvailability): Boolean =
        availability == CameraScanAvailability.NEEDS_PERMISSION
}
