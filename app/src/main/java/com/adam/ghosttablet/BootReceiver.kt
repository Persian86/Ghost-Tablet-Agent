package com.adam.ghosttablet

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Reconnects to Ghost Server after a restart or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Prefs.isPaired(context)) GhostService.start(context)
        LocalAlarms.check(context)         // Android forgets alarms on restart
    }
}
