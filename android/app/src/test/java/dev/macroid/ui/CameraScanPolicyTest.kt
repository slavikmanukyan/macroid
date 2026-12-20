package dev.macroid.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraScanPolicyTest {
    @Test
    fun readyWhenCameraExistsAndPermissionGranted() {
        val availability = CameraScanPolicy.availability(
            hasCameraHardware = true,
            permissionGranted = true
        )
        assertEquals(CameraScanAvailability.READY, availability)
        assertTrue(CameraScanPolicy.canOpenScanner(availability))
        assertFalse(CameraScanPolicy.shouldRequestPermission(availability))
    }

    @Test
    fun requestsPermissionWhenCameraExistsButGrantIsMissing() {
        val availability = CameraScanPolicy.availability(
            hasCameraHardware = true,
            permissionGranted = false
        )
        assertEquals(CameraScanAvailability.NEEDS_PERMISSION, availability)
        assertFalse(CameraScanPolicy.canOpenScanner(availability))
        assertTrue(CameraScanPolicy.shouldRequestPermission(availability))
    }

    @Test
    fun missingCameraDoesNotRequestPermission() {
        val availability = CameraScanPolicy.availability(
            hasCameraHardware = false,
            permissionGranted = false
        )
        assertEquals(CameraScanAvailability.NO_CAMERA, availability)
        assertFalse(CameraScanPolicy.canOpenScanner(availability))
        assertFalse(CameraScanPolicy.shouldRequestPermission(availability))
    }
}
