package dev.macroid.ui

import dev.macroid.service.ConnectionStatus

enum class ConnectionTone {
    CONNECTED,
    CONNECTING,
    ERROR,
    DISCONNECTED
}

fun connectionTone(
    status: ConnectionStatus,
    syncEnabled: Boolean,
    paused: Boolean
): ConnectionTone {
    if (!syncEnabled || paused || status == ConnectionStatus.PAUSED) {
        return ConnectionTone.DISCONNECTED
    }
    return when (status) {
        ConnectionStatus.CONNECTED -> ConnectionTone.CONNECTED
        ConnectionStatus.CONNECTING -> ConnectionTone.CONNECTING
        ConnectionStatus.UNREACHABLE -> ConnectionTone.ERROR
        ConnectionStatus.DISCONNECTED,
        ConnectionStatus.UNPAIRED,
        ConnectionStatus.PAUSED -> ConnectionTone.DISCONNECTED
    }
}

fun canRetryConnection(
    status: ConnectionStatus,
    isPaired: Boolean,
    syncEnabled: Boolean,
    paused: Boolean
): Boolean = isPaired && syncEnabled && !paused && status == ConnectionStatus.UNREACHABLE
