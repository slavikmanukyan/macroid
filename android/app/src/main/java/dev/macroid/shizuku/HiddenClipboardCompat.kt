package dev.macroid.shizuku

/**
 * Version-tolerant argument lists for hidden [android.content.IClipboard]
 * methods. Android 10–13 typically use `(pkg, userId)`; Android 14–16 add
 * `attributionTag` and `deviceId`. Samsung One UI sometimes ships a mixed
 * overload, so callers try each candidate until one succeeds.
 */
object HiddenClipboardCompat {
    const val SHELL_PACKAGE = "com.android.shell"
    const val DEFAULT_USER_ID = 0
    const val DEFAULT_DEVICE_ID = 0
    const val API_ATTRIBUTION_AND_DEVICE = 34

    fun listenerArgumentSets(
        sdkInt: Int,
        callingPackage: String = SHELL_PACKAGE,
        userId: Int = DEFAULT_USER_ID,
        deviceId: Int = DEFAULT_DEVICE_ID,
    ): List<List<Any?>> {
        val modern = listOf(
            listOf(callingPackage, null, userId, deviceId),
            listOf(callingPackage, "", userId, deviceId),
        )
        val userOnly = listOf(
            listOf(callingPackage, userId),
        )
        val attributionUser = listOf(
            listOf(callingPackage, null, userId),
            listOf(callingPackage, "", userId),
        )
        val pkgOnly = listOf(
            listOf(callingPackage),
        )
        val bare = listOf(
            emptyList<Any?>(),
        )
        return if (sdkInt >= API_ATTRIBUTION_AND_DEVICE) {
            modern + userOnly + attributionUser + pkgOnly + bare
        } else {
            userOnly + modern + attributionUser + pkgOnly + bare
        }
    }

    fun clipReadArgumentSets(
        sdkInt: Int,
        callingPackage: String = SHELL_PACKAGE,
        userId: Int = DEFAULT_USER_ID,
        deviceId: Int = DEFAULT_DEVICE_ID,
    ): List<List<Any?>> = listenerArgumentSets(sdkInt, callingPackage, userId, deviceId)

    /**
     * Match a hidden method's parameter types to one candidate argument list.
     * The first parameter of listener registration is the callback binder and
     * is supplied separately by the caller.
     */
    fun matchesArity(parameterCount: Int, extraArgumentCount: Int, hasListener: Boolean): Boolean {
        val expected = extraArgumentCount + if (hasListener) 1 else 0
        return parameterCount == expected
    }
}
