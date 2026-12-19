package dev.macroid.i18n

import android.content.Context
import androidx.annotation.StringRes

/**
 * Resolves user-facing copy without forcing JVM unit tests to construct a
 * [Context]. Production code uses [ContextStringResolver]; tests supply a
 * catalog loaded from `strings.xml`.
 */
fun interface StringResolver {
    fun get(@StringRes id: Int, vararg formatArgs: Any): String
}

class ContextStringResolver(private val context: Context) : StringResolver {
    override fun get(id: Int, vararg formatArgs: Any): String {
        return if (formatArgs.isEmpty()) {
            context.getString(id)
        } else {
            context.getString(id, *formatArgs)
        }
    }
}
