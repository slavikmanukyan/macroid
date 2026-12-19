package dev.macroid.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class FileDropActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        MacroidRuntime.ensureInitialized(context)
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                when (intent?.action) {
                    ACTION_ACCEPT -> MacroidRuntime.acceptIncomingFileDrop()
                    ACTION_DECLINE -> MacroidRuntime.declineIncomingFileDrop()
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_ACCEPT = "dev.macroid.filedrop.ACCEPT"
        const val ACTION_DECLINE = "dev.macroid.filedrop.DECLINE"
    }
}
