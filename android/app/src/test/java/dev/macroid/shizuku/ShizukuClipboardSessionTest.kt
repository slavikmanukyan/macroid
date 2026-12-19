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
    fun binderDeathWithoutServiceDisconnectedStillRebindsOnRestore() {
        val fake = FakeShizuku()
        fake.ready()
        val session = fake.session()
        session.start()
        session.setEnabled(true)
        fake.completeBind()
        session.onUserServiceConnected()
        assertEquals(1, fake.bindCount)
        assertTrue(fake.isBound)

        fake.binderAlive = false
        fake.killBinderKeepingStaleBoundFlag()
        assertFalse(fake.isBound)
        assertEquals(ShizukuAutoSyncStatus.NOT_RUNNING, session.status)

        fake.binderAlive = true
        fake.restoreBinder()
        assertEquals(2, fake.bindCount)
        fake.completeBind()
        session.onUserServiceConnected()
        assertEquals(ShizukuAutoSyncStatus.ACTIVE, session.status)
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
    fun disablingWithoutABindDoesNotUnbind() {
        val fake = FakeShizuku()
        fake.installed = false
        fake.binderAlive = false
        val session = fake.session()
        session.start()
        session.setEnabled(false)
        assertEquals(0, fake.unbindCount)
        assertEquals(ShizukuAutoSyncStatus.DISABLED, session.status)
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

    @Test
    fun failedListenerRegistrationSurfacesUnsupportedInsteadOfActive() {
        val fake = FakeShizuku()
        fake.ready()
        fake.watchSucceeds = false
        val session = fake.session()
        session.start()
        session.setEnabled(true)
        fake.completeBind()
        session.onUserServiceConnected()
        assertEquals(ShizukuAutoSyncStatus.UNSUPPORTED, session.status)
        assertFalse(fake.watching)
        assertFalse(fake.isBound)
    }

    @Test
    fun automaticRebindWaitsForBackoffAndStopsAtTheFailureCap() {
        val fake = FakeShizuku()
        fake.ready()
        val scheduler = ManualScheduler()
        val session = fake.session(scheduler = scheduler)
        session.start()
        session.setEnabled(true)
        fake.completeBind()
        session.onUserServiceConnected()
        assertEquals(1, fake.bindCount)

        fake.dropUserService()
        session.onUserServiceDisconnected()
        assertEquals(1, fake.bindCount)
        assertEquals(listOf(250L), scheduler.delays)
        assertEquals(ShizukuAutoSyncStatus.DISCONNECTED, session.status)

        scheduler.runPending()
        assertEquals(2, fake.bindCount)

        repeat(ShizukuClipboardSession.MAX_CONSECUTIVE_REBINDS - 1) {
            fake.dropUserService()
            session.onUserServiceDisconnected()
            scheduler.runPending()
        }
        val bindsAtCap = fake.bindCount
        fake.dropUserService()
        session.onUserServiceDisconnected()
        scheduler.runPending()
        assertEquals(bindsAtCap, fake.bindCount)
        assertEquals(ShizukuAutoSyncStatus.DISCONNECTED, session.status)

        session.refresh()
        assertEquals(bindsAtCap + 1, fake.bindCount)
    }

    @Test
    fun successfulReconnectResetsTheFailureCap() {
        val fake = FakeShizuku()
        fake.ready()
        val scheduler = ManualScheduler()
        val session = fake.session(scheduler = scheduler)
        session.start()
        session.setEnabled(true)
        fake.completeBind()
        session.onUserServiceConnected()

        fake.dropUserService()
        session.onUserServiceDisconnected()
        scheduler.runPending()
        fake.completeBind()
        session.onUserServiceConnected()
        assertEquals(ShizukuAutoSyncStatus.ACTIVE, session.status)

        fake.dropUserService()
        session.onUserServiceDisconnected()
        assertEquals(1, scheduler.pendingCount)
        scheduler.runPending()
        assertEquals(3, fake.bindCount)
    }

    @Test
    fun binderReceivedResetsBackoffAndRebindsImmediately() {
        val fake = FakeShizuku()
        fake.ready()
        val scheduler = ManualScheduler()
        val session = fake.session(scheduler = scheduler)
        session.start()
        session.setEnabled(true)
        fake.completeBind()
        session.onUserServiceConnected()

        repeat(ShizukuClipboardSession.MAX_CONSECUTIVE_REBINDS) {
            fake.dropUserService()
            session.onUserServiceDisconnected()
            scheduler.runPending()
        }
        val bindsAtCap = fake.bindCount
        fake.dropUserService()
        session.onUserServiceDisconnected()
        scheduler.runPending()
        assertEquals(bindsAtCap, fake.bindCount)

        fake.restoreBinder()
        assertEquals(bindsAtCap + 1, fake.bindCount)
    }

    private class ManualScheduler : ShizukuRebindScheduler {
        val delays = mutableListOf<Long>()
        private val pending = mutableListOf<() -> Unit>()
        val pendingCount: Int get() = pending.size

        override fun schedule(delayMs: Long, action: () -> Unit): () -> Unit {
            delays += delayMs
            pending += action
            return { pending.remove(action) }
        }

        fun runPending() {
            val copy = pending.toList()
            pending.clear()
            copy.forEach { it() }
        }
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
        var watchSucceeds = true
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
            scheduler: ShizukuRebindScheduler = ImmediateShizukuRebindScheduler,
            onClip: (String?, Boolean, Int) -> Unit = { _, _, _ -> },
        ): ShizukuClipboardSession = ShizukuClipboardSession(
            gateway = this,
            userService = this,
            onClip = onClip,
            scheduler = scheduler,
        )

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

        override fun startWatching(onClip: (text: String?, sensitive: Boolean, itemCount: Int) -> Unit): Boolean {
            if (!watchSucceeds) {
                watching = false
                clipSink = null
                return false
            }
            watching = true
            clipSink = onClip
            return true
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
            watching = false
            binderDead?.invoke()
        }

        fun killBinderKeepingStaleBoundFlag() {
            watching = false
            binderDead?.invoke()
        }

        fun dropUserService() {
            userServiceBound = false
            watching = false
        }

        fun restoreBinder() {
            binderReceived?.invoke()
        }

        fun emit(text: String, sensitive: Boolean) {
            clipSink?.invoke(text, sensitive, 1)
        }
    }
}
