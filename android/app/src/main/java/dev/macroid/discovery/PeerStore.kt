package dev.macroid.discovery

import android.content.SharedPreferences
import dev.macroid.protocol.DEFAULT_PORT
import dev.macroid.protocol.MacroidJson
import dev.macroid.transport.PeerEndpoint
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * A Mac peer the phone has configured or paired with.
 *
 * Pairing codes and device tokens are intentionally absent: tokens belong in
 * the platform keystore, and codes expire after use.
 */
@Serializable
data class PairedPeer(
    val id: String,
    val name: String,
    val host: String,
    val port: Int = DEFAULT_PORT,
    val deviceId: String? = null,
    val requiresTls: Boolean = DiscoveryHosts.requiresTlsOnAndroid(host)
) {
    fun toEndpoint(): PeerEndpoint = PeerEndpoint(host, port)
}

interface PeerStore {
    fun save(peer: PairedPeer)
    fun all(): List<PairedPeer>
    fun get(id: String): PairedPeer?
    fun select(id: String): Boolean
    fun selected(): PairedPeer?
    fun remove(id: String)
    fun clearSelection()
}

/** Minimal string store so the repository can sit on memory or SharedPreferences. */
interface StringStore {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}

class InMemoryStringStore : StringStore {
    private val values = linkedMapOf<String, String>()

    override fun get(key: String): String? = values[key]

    override fun put(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}

class SharedPreferencesStringStore(
    private val prefs: SharedPreferences
) : StringStore {
    override fun get(key: String): String? = prefs.getString(key, null)

    override fun put(key: String, value: String?) {
        prefs.edit().apply {
            if (value == null) remove(key) else putString(key, value)
        }.apply()
    }
}

/**
 * JSON-backed [PeerStore] that works with [InMemoryStringStore] in tests and
 * [SharedPreferencesStringStore] on device.
 */
class PersistentPeerStore(
    private val store: StringStore
) : PeerStore {
    private val lock = Any()

    override fun save(peer: PairedPeer) {
        synchronized(lock) {
            val normalized = normalize(peer)
            val peers = allUnlocked().filterNot { it.id == normalized.id } + normalized
            writePeers(peers)
            if (selectedUnlocked() == null) {
                store.put(KEY_SELECTED, normalized.id)
            }
        }
    }

    override fun all(): List<PairedPeer> = synchronized(lock) { allUnlocked() }

    override fun get(id: String): PairedPeer? = synchronized(lock) {
        allUnlocked().firstOrNull { it.id == id }
    }

    override fun select(id: String): Boolean = synchronized(lock) {
        if (allUnlocked().none { it.id == id }) return false
        store.put(KEY_SELECTED, id)
        true
    }

    override fun selected(): PairedPeer? = synchronized(lock) { selectedUnlocked() }

    override fun remove(id: String) {
        synchronized(lock) {
            writePeers(allUnlocked().filterNot { it.id == id })
            if (store.get(KEY_SELECTED) == id) {
                val next = allUnlocked().firstOrNull()?.id
                store.put(KEY_SELECTED, next)
            }
        }
    }

    override fun clearSelection() {
        synchronized(lock) {
            store.put(KEY_SELECTED, null)
        }
    }

    private fun allUnlocked(): List<PairedPeer> {
        val raw = store.get(KEY_PEERS) ?: return emptyList()
        return try {
            MacroidJson.format.decodeFromString(ListSerializer(PairedPeer.serializer()), raw)
                .mapNotNull { peer -> runCatching { normalize(peer) }.getOrNull() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun selectedUnlocked(): PairedPeer? {
        val peers = allUnlocked()
        val id = store.get(KEY_SELECTED) ?: return peers.firstOrNull()
        return peers.firstOrNull { it.id == id } ?: peers.firstOrNull()
    }

    private fun writePeers(peers: List<PairedPeer>) {
        store.put(
            KEY_PEERS,
            MacroidJson.format.encodeToString(ListSerializer(PairedPeer.serializer()), peers)
        )
    }

    private fun normalize(peer: PairedPeer): PairedPeer {
        val host = DiscoveryHosts.requireTailscaleHost(peer.host)
        require(DiscoveryHosts.isValidPort(peer.port)) { "Peer port is invalid" }
        val name = peer.name.trim().ifEmpty { host }
        require(name.length <= 64) { "Peer name is invalid" }
        val id = peer.id.trim().ifEmpty { host }
        return peer.copy(
            id = id,
            name = name,
            host = host,
            requiresTls = peer.requiresTls || DiscoveryHosts.requiresTlsOnAndroid(host)
        )
    }

    companion object {
        const val KEY_PEERS = "macroid.discovery.peers"
        const val KEY_SELECTED = "macroid.discovery.selectedPeerId"

        fun inMemory(): PersistentPeerStore = PersistentPeerStore(InMemoryStringStore())

        fun sharedPreferences(prefs: SharedPreferences): PersistentPeerStore =
            PersistentPeerStore(SharedPreferencesStringStore(prefs))
    }
}

class InMemoryPeerStore(
    private val delegate: PersistentPeerStore = PersistentPeerStore.inMemory()
) : PeerStore by delegate

class StoredManualHostConfig(
    private val store: StringStore
) : ManualHostConfig {
    override fun save(endpoint: PeerEndpoint) {
        val host = DiscoveryHosts.requireTailscaleHost(endpoint.host)
        require(DiscoveryHosts.isValidPort(endpoint.port)) { "Manual host port is invalid" }
        store.put(KEY_HOST, host)
        store.put(KEY_PORT, endpoint.port.toString())
    }

    override fun load(): PeerEndpoint? {
        val host = store.get(KEY_HOST) ?: return null
        val normalized = DiscoveryHosts.normalizeHost(host)
        if (!DiscoveryHosts.isTailscaleHost(normalized)) return null
        val port = store.get(KEY_PORT)?.toIntOrNull() ?: DEFAULT_PORT
        if (!DiscoveryHosts.isValidPort(port)) return null
        return PeerEndpoint(normalized, port)
    }

    companion object {
        const val KEY_HOST = "macroid.discovery.manualHost"
        const val KEY_PORT = "macroid.discovery.manualPort"

        fun inMemory(): StoredManualHostConfig = StoredManualHostConfig(InMemoryStringStore())
    }
}
