package dev.macroid.shizuku

/**
 * Injectable Shizuku process / permission / UserService seam. Production talks
 * to the real Shizuku binder; JVM tests supply a fake so install, permission,
 * bind, death, and reconnect can be asserted without a device.
 */
interface ShizukuGateway {
    fun availability(): ShizukuAvailability
    fun requestPermission(requestCode: Int)
    fun bindUserService()
    fun unbindUserService()
    fun addBinderReceivedListener(listener: () -> Unit)
    fun addBinderDeadListener(listener: () -> Unit)
    fun addPermissionResultListener(listener: (granted: Boolean) -> Unit)
    fun removeListeners()
}

interface ShizukuUserServiceClient {
    val isBound: Boolean
    fun startWatching(onClip: (text: String?, sensitive: Boolean, itemCount: Int) -> Unit): Boolean
    fun stopWatching()
}
