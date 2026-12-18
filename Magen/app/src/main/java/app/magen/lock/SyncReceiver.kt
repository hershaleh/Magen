package app.magen.lock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Alarm target: re-syncs app suspension even when the accessibility service is not running. See [AppSuspender.schedule]. */
class SyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        AppSuspender.requestSync(context) { pending.finish() }
    }
}
