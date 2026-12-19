package dev.macroid.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShizukuClipboardSessionTest {
    @Test
    fun enablingWithoutInstallReportsNotInstalledAndDoesNotBind() {
        val fake = FakeShizuku()
        fake.installed = false
        fake.binderAlive = false
        val session = fake.session()
        session.start()
        session.setEnabled(true)
        assertEquals(ShizukuAutoSyncStatus.NOT_INSTALLED, session.status)
        assertEquals(0, fake.bindCount)
    }

    @Test
    fun installedButStoppedReportsNotRunning() {
        val fake = FakeShizuku()
        fake.installed = true
        fake.binderAlive = false
        val session = fake.session()
        session.start()
        session.setEnabled(true)
        assertEquals(ShizukuAutoSyncStatus.NOT_RUNNING, session.status)
        assertEquals(0, fake.bindCount)
    }

    @Test
    fun permissionRequiredDoesNotBindUntilGranted() {
        val fake = FakeShizuku()
        fake.installed = true
        fake.binderAlive = true
        fake.permissionGranted = false
        val session = fake.session()
        session.start()
        session.setEnabled(true)
        assertEquals(ShizukuAutoSyncStatus.PERMISSION_REQUIRED, session.status)
        assertEquals(0, fake.bindCount)

        session.requestPermission()
        assertEquals(1, fake.permissionRequests)
        fake.permissionGranted = true
        fake.grantPermission()
        assertEquals(1, fake.bindCount)
        fake.completeBind()
        session.onUserServiceConnected()
        assertEquals(ShizukuAutoSyncStatus.ACTIVE, session.status)
        assertTrue(fake.watching)
    }

    @Test
    fun clipForwardingReachesTheAppCallback() {
        val fake = FakeShizuku()
        fake.ready()
        val received = mutableListOf<String>()
        val session = fake.session { text, _, _ -> if (text != null) received += text }
        session.start()
        session.setEnabled(true)
        fake.completeBind()
        session.onUserServiceConnected()
        fake.emit("hello", sensitive = false)
        assertEquals(listOf("hello"), received)
    }

    @Test
    fun binderDeathCleansUpAndReconnectsWhenShizukuReturns() {
        val fake = FakeShizuku()
        fake.ready()
        val session = fake.session()
        session.start()
        session.setEnabled(true)
        fake.completeBind()
        session.onUserServiceConnected()
        assertEquals(ShizukuAutoSyncStatus.ACTIVE, session.status)

        fake.binderAlive = false
        fake.killBinder()
        session.onUserServiceDisconnected()
        assertEquals(ShizukuAutoSyncStatus.NOT_RUNNING, session.status)
        assertFalse(fake.watching)

        fake.binderAlive = true
        fake.restoreBinder()
        assertEquals(2, fake.bindCount)
        fake.completeBind()
        session.onUserServiceConnected()
        assertEquals(ShizukuAutoSyncStatus.ACTIVE, session.status)
        assertTrue(fake.watching)
    }

    @Test
    fun disablingUnbindsAndStopsWatching() {
        val fake = FakeShizuku()
        fake.ready()
        val session = fake.session()
        session.start()
        session.setEnabled(true)
        fake.completeBind()
        session.onUserServiceConnected()
        session.setEnabled(false)
        assertEquals(ShizukuAutoSyncStatus.DISABLED, session.status)
        assertFalse(fake.watching)
        assertTrue(fake.unbindCount >= 1)
        assertFalse(fake.userServiceBound)
    }

    @Test
    fun permissionRevokedTearsDownTheUserService() {
        val fake = FakeShizuku()
        fake.ready()
        val session = fake.session()
        session.start()
        session.setEnabled(true)
        fake.completeBind()
        session.onUserServiceConnected()
        fake.permissionGranted = false
        session.evaluate()
        assertEquals(ShizukuAutoSyncStatus.PERMISSION_REQUIRED, session.status)
        assertFalse(fake.watching)
    }

    private class FakeShizuku : ShizukuGateway, ShizukuUserServiceClient {
        var installed = false
        var binderAlive = false
        var permissionGranted = false
        var bindCount = 0
        var unbindCount = 0
        var permissionRequests = 0
        var watching = false
        var userServiceBound = false
        private var binderReceived: (() -> Unit)? = null
        private var binderDead: (() -> Unit)? = null
        private var permissionSink: ((Boolean) -> Unit)? = null
        private var clipSink: ((String?, Boolean, Int) -> Unit)? = null

        override val isBound: Boolean
            get() = userServiceBound

        fun ready() {
            installed = true
            binderAlive = true
            permissionGranted = true
        }

        fun session(
            onClip: (String?, Boolean, Int) -> Unit = { _, _, _ -> },
        ): ShizukuClipboardSession = ShizukuClipboardSession(this, this, onClip)

        override fun availability(): ShizukuAvailability = ShizukuAvailability(
            installed = installed,
            binderAlive = binderAlive,
            preV11 = false,
            permissionGranted = permissionGranted,
        )

        override fun requestPermission(requestCode: Int) {
            permissionRequests += 1
        }

        override fun bindUserService() {
            bindCount += 1
        }

        override fun unbindUserService() {
            unbindCount += 1
            userServiceBound = false
            watching = false
        }

        override fun addBinderReceivedListener(listener: () -> Unit) {
            binderReceived = listener
        }

        override fun addBinderDeadListener(listener: () -> Unit) {
            binderDead = listener
        }

        override fun addPermissionResultListener(listener: (granted: Boolean) -> Unit) {
            permissionSink = listener
        }

        override fun removeListeners() {
            binderReceived = null
            binderDead = null
            permissionSink = null
        }

        override fun startWatching(onClip: (text: String?, sensitive: Boolean, itemCount: Int) -> Unit) {
            watching = true
            clipSink = onClip
        }

        override fun stopWatching() {
            watching = false
            clipSink = null
        }

        fun completeBind() {
            userServiceBound = true
        }

        fun grantPermission() {
            permissionSink?.invoke(true)
        }

        fun killBinder() {
            userServiceBound = false
            watching = false
            binderDead?.invoke()
        }

        fun restoreBinder() {
            binderReceived?.invoke()
        }

        fun emit(text: String, sensitive: Boolean) {
            clipSink?.invoke(text, sensitive, 1)
        }
    }
}
