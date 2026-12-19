package dev.macroid.service

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import dev.macroid.protocol.QuickActions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Brief activity launched by the Lock Mac Quick Settings tile so the process
 * can start the sync service and send `action.invoke`.
 */
class QuickActionActivity : Activity() {
    private var started = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MacroidRuntime.ensureInitialized(this)
        MacroidRuntime.startSyncService()
    }

    override fun onResume() {
        super.onResume()
        if (started) return
        started = true
        CoroutineScope(Dispatchers.Main.immediate).launch {
            val message = MacroidRuntime.invokeQuickActionNow(QuickActions.LOCK_MAC)
            Toast.makeText(this@QuickActionActivity, message, Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
