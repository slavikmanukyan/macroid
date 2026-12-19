package dev.macroid.shizuku

import android.annotation.SuppressLint
import android.content.ClipData
import android.os.Build
import android.os.IBinder
import android.os.IInterface
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/**
 * Privileged clipboard access used only inside the Shizuku UserService
 * (shell UID 2000, which holds READ_CLIPBOARD_IN_BACKGROUND). Hidden
 * IClipboard overloads are selected defensively so Android 10–16 and
 * Samsung One UI mixed signatures keep working.
 */
class HiddenClipboardBinder(
    private val sdkInt: Int = Build.VERSION.SDK_INT,
    private val callingPackage: String = HiddenClipboardCompat.SHELL_PACKAGE,
    private val userId: Int = HiddenClipboardCompat.DEFAULT_USER_ID,
    private val deviceId: Int = HiddenClipboardCompat.DEFAULT_DEVICE_ID,
) {
    private val clipboard: Any
    private val addCandidates: List<Method>
    private val removeCandidates: List<Method>
    private val getCandidates: List<Method>
    private var addListenerMethod: Method? = null
    private var removeListenerMethod: Method? = null
    private var getPrimaryClipMethod: Method? = null
    private var addArgs: Array<Any?> = emptyArray()
    private var removeArgs: Array<Any?> = emptyArray()
    private var getArgs: Array<Any?> = emptyArray()

    init {
        val binder = obtainClipboardBinder()
        clipboard = asInterface(binder)
        val methods = clipboard.javaClass.methods.toList()
        addCandidates = methods.filter { it.name == "addPrimaryClipChangedListener" }
        removeCandidates = methods.filter { it.name == "removePrimaryClipChangedListener" }
        getCandidates = methods.filter { it.name == "getPrimaryClip" }
        if (addCandidates.isEmpty() || getCandidates.isEmpty()) {
            throw IllegalStateException("IClipboard methods are unavailable")
        }
    }

    fun addListener(listener: IInterface) {
        val matched = invokeFirst(addCandidates, listener, HiddenClipboardCompat.listenerArgumentSets(
            sdkInt, callingPackage, userId, deviceId,
        ))
        addListenerMethod = matched.first
        addArgs = matched.second
    }

    fun removeListener(listener: IInterface) {
        val stored = removeListenerMethod
        if (stored != null) {
            runCatching { invoke(stored, listener, removeArgs) }
            return
        }
        if (removeCandidates.isEmpty()) return
        runCatching {
            val matched = invokeFirst(
                removeCandidates,
                listener,
                HiddenClipboardCompat.listenerArgumentSets(sdkInt, callingPackage, userId, deviceId),
            )
            removeListenerMethod = matched.first
            removeArgs = matched.second
        }
    }

    fun getPrimaryClip(): ClipData? {
        val preferred = getPrimaryClipMethod
        if (preferred != null) {
            return invokeGet(preferred, getArgs)
        }
        for (args in HiddenClipboardCompat.clipReadArgumentSets(sdkInt, callingPackage, userId, deviceId)) {
            val packed = args.toTypedArray()
            for (method in getCandidates.filter {
                HiddenClipboardCompat.matchesArity(it.parameterCount, args.size, hasListener = false)
            }) {
                val result = runCatching { invokeGet(method, packed) }
                if (result.isSuccess) {
                    getPrimaryClipMethod = method
                    getArgs = packed
                    return result.getOrNull()
                }
            }
        }
        return null
    }

    private fun invokeFirst(
        methods: List<Method>,
        listener: IInterface,
        argumentSets: List<List<Any?>>,
    ): Pair<Method, Array<Any?>> {
        var lastError: Throwable? = null
        for (args in argumentSets) {
            val packed = args.toTypedArray()
            for (method in methods.filter {
                HiddenClipboardCompat.matchesArity(it.parameterCount, args.size, hasListener = true)
            }) {
                val outcome = runCatching { invoke(method, listener, packed) }
                if (outcome.isSuccess) {
                    return method to packed
                }
                lastError = outcome.exceptionOrNull()
            }
        }
        throw lastError ?: IllegalStateException("No matching IClipboard listener overload")
    }

    private fun invoke(method: Method, listener: IInterface, extra: Array<Any?>) {
        try {
            method.invoke(clipboard, listener, *extra)
        } catch (error: InvocationTargetException) {
            throw error.targetException ?: error
        }
    }

    private fun invokeGet(method: Method, extra: Array<Any?>): ClipData? {
        return try {
            method.invoke(clipboard, *extra) as? ClipData
        } catch (error: InvocationTargetException) {
            throw error.targetException ?: error
        }
    }

    companion object {
        @SuppressLint("PrivateApi")
        fun obtainClipboardBinder(): IBinder {
            val serviceManager = Class.forName("android.os.ServiceManager")
            val binder = serviceManager
                .getMethod("getService", String::class.java)
                .invoke(null, "clipboard") as? IBinder
            return binder ?: throw IllegalStateException("clipboard binder missing")
        }

        @SuppressLint("PrivateApi")
        fun asInterface(binder: IBinder): Any {
            val stub = Class.forName("android.content.IClipboard\$Stub")
            return stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
                ?: throw IllegalStateException("IClipboard.Stub.asInterface failed")
        }
    }
}
