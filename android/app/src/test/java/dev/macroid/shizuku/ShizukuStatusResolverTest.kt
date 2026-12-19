package dev.macroid.shizuku

import org.junit.Assert.assertEquals
import org.junit.Test

class ShizukuStatusResolverTest {
    @Test
    fun disabledIgnoresEveryOtherSignal() {
        val status = ShizukuStatusResolver.resolve(
            enabled = false,
            availability = ShizukuAvailability(
                installed = true,
                binderAlive = true,
                preV11 = false,
                permissionGranted = true,
            ),
            userServiceBound = true,
            binding = false,
        )
        assertEquals(ShizukuAutoSyncStatus.DISABLED, status)
    }

    @Test
    fun notInstalledWhenBinderIsDeadAndPackageMissing() {
        assertEquals(
            ShizukuAutoSyncStatus.NOT_INSTALLED,
            ShizukuStatusResolver.resolve(
                enabled = true,
                availability = ShizukuAvailability(false, false, false, false),
                userServiceBound = false,
                binding = false,
            ),
        )
    }

    @Test
    fun notRunningWhenInstalledButBinderIsDead() {
        assertEquals(
            ShizukuAutoSyncStatus.NOT_RUNNING,
            ShizukuStatusResolver.resolve(
                enabled = true,
                availability = ShizukuAvailability(true, false, false, false),
                userServiceBound = false,
                binding = false,
            ),
        )
    }

    @Test
    fun permissionRequiredWhenBinderIsAliveWithoutGrant() {
        assertEquals(
            ShizukuAutoSyncStatus.PERMISSION_REQUIRED,
            ShizukuStatusResolver.resolve(
                enabled = true,
                availability = ShizukuAvailability(true, true, false, false),
                userServiceBound = false,
                binding = false,
            ),
        )
    }

    @Test
    fun activeWhenBoundAndGranted() {
        assertEquals(
            ShizukuAutoSyncStatus.ACTIVE,
            ShizukuStatusResolver.resolve(
                enabled = true,
                availability = ShizukuAvailability(true, true, false, true),
                userServiceBound = true,
                binding = false,
            ),
        )
    }

    @Test
    fun connectingThenDisconnectedWhenGrantedButNotBound() {
        val granted = ShizukuAvailability(true, true, false, true)
        assertEquals(
            ShizukuAutoSyncStatus.CONNECTING,
            ShizukuStatusResolver.resolve(true, granted, userServiceBound = false, binding = true),
        )
        assertEquals(
            ShizukuAutoSyncStatus.DISCONNECTED,
            ShizukuStatusResolver.resolve(true, granted, userServiceBound = false, binding = false),
        )
    }

    @Test
    fun unsupportedPreV11Binder() {
        assertEquals(
            ShizukuAutoSyncStatus.UNSUPPORTED,
            ShizukuStatusResolver.resolve(
                enabled = true,
                availability = ShizukuAvailability(true, true, true, true),
                userServiceBound = false,
                binding = false,
            ),
        )
    }
}
