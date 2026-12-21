package app.magen.lock

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The one switch for reading the screen as a picture (OCR). Off by default (spec: OCR is opt-in). Turning it off while
 * the rules are read-only (Shabbat) is refused like any other weakening of protection.
 */
object OcrSettings {
    private const val FILE = "magen_ocr"
    private lateinit var sp: SharedPreferences

    var enabled by mutableStateOf(false)
        private set

    /** Taking a screenshot from an accessibility service exists from Android 11 (API 30). */
    val supported: Boolean get() = Build.VERSION.SDK_INT >= 30

    fun init(ctx: Context) {
        sp = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        enabled = sp.getBoolean("enabled", false)
    }

    @Synchronized
    fun setEnabled(on: Boolean): Boolean {
        if (on == enabled) return true
        if (!on && RuleStore.readOnly) return false
        if (on && !supported) return false
        sp.edit().putBoolean("enabled", on).commit()
        enabled = on
        return true
    }
}
