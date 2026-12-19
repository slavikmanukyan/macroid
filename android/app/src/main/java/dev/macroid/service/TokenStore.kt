package dev.macroid.service

/**
 * Persistence seam for the paired-device Bearer token.
 *
 * Production will later back this with Android Keystore / EncryptedSharedPreferences.
 * Until that integration pass, the default is process-local memory so `deviceToken`
 * is never written to plaintext [android.content.SharedPreferences].
 */
interface TokenStore {
    fun read(): String?
    fun write(token: String)
    fun clear()
}

class InMemoryTokenStore : TokenStore {
    @Volatile
    private var token: String? = null

    override fun read(): String? = token

    override fun write(token: String) {
        this.token = token
    }

    override fun clear() {
        token = null
    }
}
