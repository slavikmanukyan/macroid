package dev.macroid.clipboard

/**
 * In-memory [ClipboardAccess] for JVM tests. Records whether item 0 was
 * requested so `itemCount == 0` can assert the guarded path.
 */
class FakeClipboardAccess(
    var itemCount: Int = 0,
    var text: String? = null,
    var sensitive: Boolean = false,
    var originPackage: String? = null,
    var html: String? = null,
    var image: LocalClipboardImage? = null,
) : ClipboardAccess {
    var itemZeroReads: Int = 0
        private set
    var writes: Int = 0
        private set
    private val listeners = mutableListOf<() -> Unit>()

    override suspend fun readSnapshot(): LocalClipboardState = read()

    override fun read(): LocalClipboardState {
        val coerced = ClipboardText.coercePrimaryText(itemCount) {
            itemZeroReads += 1
            text
        }
        return LocalClipboardState(
            itemCount = itemCount,
            text = coerced,
            sensitive = sensitive,
            originPackage = originPackage,
            html = html,
            image = image,
        )
    }

    override fun writeText(text: String, sensitive: Boolean, html: String?) {
        writes += 1
        this.text = text
        this.html = html
        this.image = null
        this.itemCount = 1
        this.sensitive = sensitive
        listeners.toList().forEach { it.invoke() }
    }

    override fun writeImage(bytes: ByteArray, mimeType: String, sensitive: Boolean) {
        writes += 1
        this.image = LocalClipboardImage(bytes, mimeType, 1, 1)
        this.text = null
        this.html = null
        this.itemCount = 1
        this.sensitive = sensitive
        listeners.toList().forEach { it.invoke() }
    }

    override fun addChangeListener(listener: () -> Unit) {
        listeners += listener
    }

    override fun removeChangeListener(listener: () -> Unit) {
        listeners -= listener
    }

    fun setLocal(text: String?, itemCount: Int = if (text == null) 0 else 1) {
        this.text = text
        this.itemCount = itemCount
        listeners.toList().forEach { it.invoke() }
    }
}
