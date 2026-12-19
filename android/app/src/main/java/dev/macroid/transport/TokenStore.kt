package dev.macroid.transport

/**
 * Persistence seam for the paired [DeviceToken]. Production wiring should
 * back this with the Android Keystore; tests use [InMemoryTokenStore].
 *
 * Implementations MUST NOT log [DeviceToken.raw].
 */
interface TokenStore {
    fun save(token: DeviceToken)
    fun load(): DeviceToken?
    fun clear()
}

class InMemoryTokenStore : TokenStore {
    @Volatile
    private var token: DeviceToken? = null

    override fun save(token: DeviceToken) {
        this.token = token
    }

    override fun load(): DeviceToken? = token

    override fun clear() {
        token = null
    }

    override fun toString(): String = "InMemoryTokenStore(token=${if (token == null) "none" else "DeviceToken(***)"})"
}
