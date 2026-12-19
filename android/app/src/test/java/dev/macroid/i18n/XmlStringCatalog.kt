package dev.macroid.i18n

import dev.macroid.R
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * Loads `strings.xml` into a [StringResolver] so JVM tests can assert copy
 * without Robolectric or an Android [android.content.Context].
 */
object XmlStringCatalog {
    fun resolver(): StringResolver {
        val byId = load()
        return StringResolver { id, formatArgs ->
            val template = byId[id] ?: error("Missing string resource id=$id")
            if (formatArgs.isEmpty()) template else String.format(template, *formatArgs)
        }
    }

    fun load(): Map<Int, String> {
        val file = locateStringsXml()
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = document.getElementsByTagName("string")
        val byName = mutableMapOf<String, String>()
        for (index in 0 until nodes.length) {
            val element = nodes.item(index) as Element
            val name = element.getAttribute("name")
            byName[name] = unescapeAndroid(element.textContent)
        }
        val byId = mutableMapOf<Int, String>()
        for (field in R.string::class.java.fields) {
            val value = byName[field.name] ?: continue
            byId[field.getInt(null)] = value
        }
        return byId
    }

    private fun locateStringsXml(): File {
        val relative = listOf(
            "src/main/res/values/strings.xml",
            "app/src/main/res/values/strings.xml",
            "android/app/src/main/res/values/strings.xml",
        )
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            for (path in relative) {
                val candidate = File(dir, path)
                if (candidate.isFile) return candidate
            }
            dir = dir.parentFile ?: return@repeat
        }
        error("Could not find strings.xml from ${System.getProperty("user.dir")}")
    }

    private fun unescapeAndroid(raw: String): String =
        raw.replace("\\'", "'")
            .replace("\\\"", "\"")
            .replace("\\n", "\n")
}
