package app.magen.lock

import android.content.Intent
import android.os.Bundle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.magen.lock.ui.BlockContent
import app.magen.lock.ui.MagenTheme
import app.magen.lock.ui.SpecUiPreferences

/** Small "Blocked by Magen" notice shown after [GuardService] closes a forbidden screen. */
class BlockActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_REASON = "reason"
        const val EXTRA_PACKAGE = "package"
        const val EXTRA_SOURCES = "sources"
    }

    private var reason by mutableIntStateOf(R.string.blocked_settings)
    private var blockedPackage by mutableStateOf<String?>(null)
    private var sources by mutableStateOf<List<app.magen.lock.core.BlockSource>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        SpecUiPreferences.load(this)
        // The block screen cannot be dismissed with Back; its Home button is the way out (UI_SPEC_AUDIT).
        onBackPressedDispatcher.addCallback(this) { /* Back cannot dismiss a blocking screen. */ }
        reason = intent.getIntExtra(EXTRA_REASON, R.string.blocked_settings)
        blockedPackage = intent.getStringExtra(EXTRA_PACKAGE)
        sources = parseSources(intent.getStringExtra(EXTRA_SOURCES))
        setContent { MagenTheme { BlockContent(reason, blockedPackage, sources) { goHome() } } }
    }

    private fun goHome() {
        startActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
        finish()
    }


    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        reason = intent.getIntExtra(EXTRA_REASON, R.string.blocked_settings)
        blockedPackage = intent.getStringExtra(EXTRA_PACKAGE)
        sources = parseSources(intent.getStringExtra(EXTRA_SOURCES))
    }

    private fun parseSources(raw: String?): List<app.magen.lock.core.BlockSource> =
        raw.orEmpty().split(",").mapNotNull { runCatching { app.magen.lock.core.BlockSource.valueOf(it) }.getOrNull() }
}
