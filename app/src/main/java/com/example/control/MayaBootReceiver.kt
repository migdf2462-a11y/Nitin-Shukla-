package com.example.control

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.data.prefs.MayaPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val TAG = "MayaBootReceiver"

/**
 * Restarts Maya's 24/7 background control + wake-word service automatically after device reboot
 * or app update if the user has Background Control enabled.
 */
class MayaBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (
            action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != "android.intent.action.QUICKBOOT_POWERON"
        ) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = MayaPreferencesRepository(appContext).settings.first()
                if (settings.backgroundControlEnabled) {
                    MayaBackgroundService.start(appContext)
                    Log.i(TAG, "Restarted MayaBackgroundService on $action")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed checking preferences on $action", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
