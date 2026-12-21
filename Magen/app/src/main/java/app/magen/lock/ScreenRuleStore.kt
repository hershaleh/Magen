package app.magen.lock

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.magen.lock.core.ScreenRule
import app.magen.lock.core.ScreenRuleCodec
import app.magen.lock.core.ScreenRuleSet

/**
 * Where screen and component rules are kept. Saved before they take effect; refused while the rules are read-only
 * (Shabbat); damaged text is kept for diagnosis and never guessed at. Rules for Magen or its Keeper cannot be stored.
 */
object ScreenRuleStore {
    private const val FILE = "magen_screen_rules"
    private lateinit var sp: SharedPreferences

    var rules by mutableStateOf<List<ScreenRule>>(emptyList())
        private set

    fun init(ctx: Context) {
        sp = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val raw = sp.getString("rules", "") ?: ""
        val decoded = ScreenRuleCodec.decode(raw)
        rules = decoded ?: emptyList()
        if (decoded == null) {
            sp.edit().putString("rules.unreadable", raw).apply()
            runCatching { RuleStore.record("settings_corrupt", "screen_rules", System.currentTimeMillis(), "Saved screen rules could not be read and were reset.", "length=${raw.length}") }
        }
    }

    private fun save(next: List<ScreenRule>) {
        val clean = ScreenRuleSet.sanitize(next)
        sp.edit().putString("rules", ScreenRuleCodec.encode(clean)).commit()
        rules = clean
    }

    /** Adds a rule. False when read-only, when the rule has problems, or when it targets Magen. */
    @Synchronized
    fun add(rule: ScreenRule): Boolean {
        if (RuleStore.readOnly || rule.problems().isNotEmpty()) return false
        if (ScreenRuleSet.sanitize(listOf(rule)).isEmpty() || rules.any { it.id == rule.id }) return false
        save(rules + rule)
        return true
    }

    /**
     * Turns a rule on or off. Weakening protection is refused while read-only, like every other rule change; the engine
     * can still switch off a rule that keeps failing ([force]), because that protects the person from a broken rule.
     */
    @Synchronized
    fun setEnabled(id: String, enabled: Boolean, force: Boolean = false): Boolean {
        if (RuleStore.readOnly && !force) return false
        val r = rules.firstOrNull { it.id == id } ?: return false
        save(rules.map { if (it.id == id) r.copy(enabled = enabled) else it })
        return true
    }

    @Synchronized
    fun remove(id: String): Boolean {
        if (RuleStore.readOnly) return false
        if (rules.none { it.id == id }) return false
        save(rules.filter { it.id != id })
        return true
    }

    /**
     * Sets the OCR conditions of a screen rule. The rule needs the person's confirmation again afterwards. Refused while
     * read-only (it narrows what the rule blocks), when the result would have problems, or when OCR is not available.
     */
    @Synchronized
    fun setVisual(id: String, visual: List<app.magen.lock.core.VisualAnchor>): Boolean {
        if (RuleStore.readOnly) return false
        val r = rules.firstOrNull { it.id == id } ?: return false
        val next = r.withVisual(visual)
        if (next.problems().isNotEmpty()) return false
        save(rules.map { if (it.id == id) next else it })
        return true
    }

    /** The person confirmed the rule against the real screen. A rule with problems cannot be confirmed. */
    @Synchronized
    fun confirm(id: String): Boolean {
        if (RuleStore.readOnly) return false
        val r = rules.firstOrNull { it.id == id } ?: return false
        if (r.problems().isNotEmpty()) return false
        save(rules.map { if (it.id == id) r.copy(verified = true) else it })
        return true
    }
}
