package dev.macroid.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPermissionPolicyTest {
    @Test
    fun rationaleShowsOnTiramisuUntilHandled() {
        assertTrue(
            NotificationPermissionPolicy.shouldShowRationale(
                sdkInt = 33,
                permissionGranted = false,
                rationaleHandled = false
            )
        )
        assertFalse(
            NotificationPermissionPolicy.shouldShowRationale(
                sdkInt = 33,
                permissionGranted = true,
                rationaleHandled = false
            )
        )
        assertFalse(
            NotificationPermissionPolicy.shouldShowRationale(
                sdkInt = 33,
                permissionGranted = false,
                rationaleHandled = true
            )
        )
    }

    @Test
    fun rationaleSkippedBeforeTiramisu() {
        assertFalse(
            NotificationPermissionPolicy.shouldShowRationale(
                sdkInt = 32,
                permissionGranted = false,
                rationaleHandled = false
            )
        )
    }
}
