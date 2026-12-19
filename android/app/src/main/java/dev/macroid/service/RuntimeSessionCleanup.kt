package dev.macroid.service

import dev.macroid.filedrop.FileDropEngine
import dev.macroid.protocol.DeviceHello
import dev.macroid.protocol.FileDropCancel

/**
 * Local teardown and capability helpers used by [MacroidRuntime] so unpair
 * and media-sync renegotiation can be asserted without an Android process.
 */
internal object RuntimeSessionCleanup {
    fun cancelFileDrops(engine: FileDropEngine, reason: String = "unpaired"): List<FileDropCancel> {
        val cancels = mutableListOf<FileDropCancel>()
        engine.cancelOutbound(reason)?.let(cancels::add)
        engine.cancelInbound(reason)?.let(cancels::add)
        return cancels
    }

    fun unpairLocalResources(
        engine: FileDropEngine?,
        reason: String = "unpaired",
        stopShizuku: () -> Unit,
    ): List<FileDropCancel> {
        val cancels = engine?.let { cancelFileDrops(it, reason) }.orEmpty()
        stopShizuku()
        return cancels
    }

    fun localCapabilities(syncMedia: Boolean): List<String> =
        if (syncMedia) DeviceHello.V11_CAPABILITIES else DeviceHello.V1_CAPABILITIES

    fun shouldRenegotiateHello(
        paired: Boolean,
        syncEnabled: Boolean,
        paused: Boolean,
        previousSyncMedia: Boolean,
        nextSyncMedia: Boolean,
    ): Boolean {
        if (previousSyncMedia == nextSyncMedia) return false
        return paired && syncEnabled && !paused
    }

    suspend fun renegotiateHello(orchestrator: SyncOrchestrator) {
        if (orchestrator.session == null) return
        if (!orchestrator.syncEnabled || orchestrator.paused) return
        orchestrator.disconnect()
        orchestrator.connect()
    }
}
