package dev.macroid.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku

/**
 * Production [ShizukuGateway] plus UserService bind/unbind. All Shizuku calls
 * are guarded so a missing or dead binder never crashes the app process.
 */
class AndroidShizukuGateway(
    private val context: Context,
    private val onConnected: () -> Unit,
    private val onDisconnected: () -> Unit,
) : ShizukuGateway, ShizukuUserServiceClient {
    private val binderReceived = Shizuku.OnBinderReceivedListener { binderReceivedSink?.invoke() }
    private val binderDead = Shizuku.OnBinderDeadListener {
        clearBoundState()
        binderDeadSink?.invoke()
    }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { code, grant ->
        if (code == ShizukuClipboardSession.PERMISSION_REQUEST_CODE) {
            permissionSink?.invoke(grant == PackageManager.PERMISSION_GRANTED)
        }
    }

    private var binderReceivedSink: (() -> Unit)? = null
    private var binderDeadSink: (() -> Unit)? = null
    private var permissionSink: ((Boolean) -> Unit)? = null

    @Volatile
    private var remote: IClipboardUserService? = null

    @Volatile
    private var callback: IClipboardClipCallback? = null

    override val isBound: Boolean
        get() = remote?.asBinder()?.isBinderAlive == true

    private val serviceArgs: Shizuku.UserServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(context.packageName, ClipboardUserService::class.java.name),
        )
            .daemon(false)
            .processNameSuffix("clipboard")
            .debuggable(false)
            .version(USER_SERVICE_VERSION)
            .tag("macroid-clipboard")
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (service == null || !service.pingBinder()) {
                clearBoundState()
                onDisconnected()
                return
            }
            remote = IClipboardUserService.Stub.asInterface(service)
            if (!isBound) {
                clearBoundState()
                onDisconnected()
                return
            }
            onConnected()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            clearBoundState()
            onDisconnected()
        }

        override fun onBindingDied(name: ComponentName?) {
            clearBoundState()
            onDisconnected()
        }
    }

    override fun availability(): ShizukuAvailability {
        val installed = isInstalled()
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val preV11 = alive && runCatching { Shizuku.isPreV11() }.getOrDefault(false)
        val granted = alive && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return ShizukuAvailability(
            installed = installed || alive,
            binderAlive = alive,
            preV11 = preV11,
            permissionGranted = granted,
        )
    }

    override fun requestPermission(requestCode: Int) {
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return
        if (runCatching { Shizuku.isPreV11() }.getOrDefault(false)) return
        runCatching { Shizuku.requestPermission(requestCode) }
    }

    override fun bindUserService() {
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) {
            throw IllegalStateException("Shizuku binder is not running")
        }
        Shizuku.bindUserService(serviceArgs, connection)
    }

    override fun unbindUserService() {
        val wasBound = remote != null || isBound
        runCatching { remote?.setCallback(null) }
        runCatching { remote?.stopWatching() }
        clearBoundState()
        if (!wasBound) return
        if (runCatching { Shizuku.pingBinder() }.getOrDefault(false)) {
            runCatching { Shizuku.unbindUserService(serviceArgs, connection, true) }
        }
    }

    override fun addBinderReceivedListener(listener: () -> Unit) {
        binderReceivedSink = listener
        runCatching { Shizuku.addBinderReceivedListenerSticky(binderReceived) }
    }

    override fun addBinderDeadListener(listener: () -> Unit) {
        binderDeadSink = listener
        runCatching { Shizuku.addBinderDeadListener(binderDead) }
    }

    override fun addPermissionResultListener(listener: (granted: Boolean) -> Unit) {
        permissionSink = listener
        runCatching { Shizuku.addRequestPermissionResultListener(permissionResult) }
    }

    override fun removeListeners() {
        binderReceivedSink = null
        binderDeadSink = null
        permissionSink = null
        runCatching { Shizuku.removeBinderReceivedListener(binderReceived) }
        runCatching { Shizuku.removeBinderDeadListener(binderDead) }
        runCatching { Shizuku.removeRequestPermissionResultListener(permissionResult) }
    }

    override fun startWatching(onClip: (text: String?, sensitive: Boolean, itemCount: Int) -> Unit): Boolean {
        val service = remote ?: return false
        val next = object : IClipboardClipCallback.Stub() {
            override fun onPrimaryClip(text: String?, sensitive: Boolean, itemCount: Int) {
                onClip(text, sensitive, itemCount)
            }
        }
        callback = next
        return runCatching {
            service.setCallback(next)
            service.startWatching()
        }.getOrDefault(false)
    }

    override fun stopWatching() {
        runCatching { remote?.setCallback(null) }
        runCatching { remote?.stopWatching() }
        callback = null
    }

    private fun clearBoundState() {
        remote = null
        callback = null
    }

    private fun isInstalled(): Boolean {
        return try {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val USER_SERVICE_VERSION = 2
    }
}
