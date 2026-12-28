package app.magen.lock

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * Asking Android to exclude Magen from battery optimisation. The direct request names Magen and shows one small
 * dialog; the general list of every app is only a fallback for a phone that cannot show the dialog. The list is a page
 * full of app names, which Magen's own protection of the Settings screens (it closes pages that show Magen's name)
 * treats as an attempt to reach Magen's entry, so the direct request is the one to use.
 */
object BatteryExemption {
    fun requestIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun listIntent(): Intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Starts the direct request, or the list when the request cannot be shown. Returns false when neither could start. */
    fun open(ctx: Context): Boolean {
        try { ctx.startActivity(requestIntent(ctx)); return true } catch (_: Exception) { }
        return try { ctx.startActivity(listIntent()); true } catch (_: Exception) { false }
    }
}
