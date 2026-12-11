package app.fuelbuddy.extension

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.fuelbuddy.FuelBuddyApp
import app.fuelbuddy.engine.FuelAction

/** Empfängt Tipps auf die Datenfelder (PendingIntent aus den RemoteViews). */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = FuelAction.fromId(intent.action?.removePrefix(ACTION_PREFIX)) ?: return
        FuelBuddyApp.instance.engine.handle(action)
    }

    companion object {
        const val ACTION_PREFIX = "app.fuelbuddy.action."
    }
}
