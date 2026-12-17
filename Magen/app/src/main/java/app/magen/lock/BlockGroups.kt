package app.magen.lock

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.magen.lock.core.AppRule
import app.magen.lock.core.BlockSchedule
import app.magen.lock.core.SelfGuard
import app.magen.lock.core.RuleCodec
import org.json.JSONArray
import org.json.JSONObject

/**
 * Named blocking groups: one group bundles apps, system-settings parts, keywords and install blocks, plus the
 * times when it works. Groups are the only thing the screens edit; the enforcement layer is unchanged.
 *
 * The groups are saved in their own preferences file. After every change [sync] writes the union of the
 * enabled groups into the existing stores ([Store] and [RuleStore]) through their normal setters, and removes
 * only what an earlier sync added. Nothing in [Policy] or in the keys of [Store] changes.
 */
object BlockGroups {
    private const val FILE = "magen_groups"
    private lateinit var sp: SharedPreferences

    data class Group(
        val id: String,
        val name: String,
        val enabled: Boolean = true,
        val apps: Set<String> = emptySet(),
        val settings: Set<String> = emptySet(),
        val keywords: Set<String> = emptySet(),
        val blockPlay: Boolean = false,
        val blockApk: Boolean = false,
        /** When the group blocks. Null means always. Applies to the group's apps. */
        val schedule: BlockSchedule? = null,
        /** Tools from the research list that are chosen but not enforced yet ("בפיתוח"). Saved only. */
        val planned: Set<String> = emptySet(),
    ) {
        val itemCount: Int get() = apps.size + settings.size + keywords.size + (if (blockPlay) 1 else 0) + (if (blockApk) 1 else 0)
    }

    var groups by mutableStateOf<List<Group>>(emptyList())
        private set

    /** What earlier syncs wrote, so a sync removes only its own additions. */
    private var managedLocked: Set<String> = emptySet()
    private var managedTimed: Set<String> = emptySet()
    private var managedSettings: Set<String> = emptySet()
    private var managedKeywords: Set<String> = emptySet()
    private var managedPlay = false
    private var managedApk = false

    fun init(ctx: Context) {
        sp = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        if (!sp.contains("groups")) {
            // First run with groups: what is already blocked becomes the first group, so nothing changes.
            val existing = Group(
                id = "g0", name = "כללי",
                apps = Store.locked.keys, settings = Store.blockedSettings, keywords = Store.customKeywords,
                blockPlay = Store.blockPlay, blockApk = Store.blockApk,
            )
            groups = if (existing.itemCount > 0) listOf(existing) else emptyList()
            managedLocked = existing.apps; managedSettings = existing.settings; managedKeywords = existing.keywords
            managedPlay = existing.blockPlay; managedApk = existing.blockApk
            save()
            return
        }
        groups = decodeGroups(sp.getString("groups", "") ?: "")
        managedLocked = sp.getStringSet("m.locked", emptySet()) ?: emptySet()
        managedTimed = sp.getStringSet("m.timed", emptySet()) ?: emptySet()
        managedSettings = sp.getStringSet("m.settings", emptySet()) ?: emptySet()
        managedKeywords = sp.getStringSet("m.keywords", emptySet()) ?: emptySet()
        managedPlay = sp.getBoolean("m.play", false)
        managedApk = sp.getBoolean("m.apk", false)
        sync()
    }

    fun newId(): String = "g" + System.currentTimeMillis()

    fun upsert(g: Group) {
        groups = if (groups.any { it.id == g.id }) groups.map { if (it.id == g.id) g else it } else groups + g
        sync()
    }

    fun delete(id: String) {
        groups = groups.filterNot { it.id == id }
        sync()
    }

    fun setEnabled(id: String, on: Boolean) {
        groups = groups.map { if (it.id == id) it.copy(enabled = on) else it }
        sync()
    }

    /** Writes the union of the enabled groups into the existing stores and removes what a group no longer asks for. */
    @Synchronized
    fun sync() {
        val on = groups.filter { it.enabled }
        val wantLocked = on.filter { it.schedule == null }.flatMap { it.apps }.toSet()
        val timedGroups = on.filter { it.schedule != null }
        val wantTimed: Map<String, BlockSchedule> = timedGroups.flatMap { g -> g.apps.map { it to g.schedule!! } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, list) -> BlockSchedule(list.flatMap { it.windows }, list.flatMap { it.exceptions }) }
        val wantSettings = on.flatMap { it.settings }.toSet()
        val wantKeywords = on.flatMap { it.keywords }.toSet()
        val wantPlay = on.any { it.blockPlay }
        val wantApk = on.any { it.blockApk }

        for (p in SelfGuard.withoutProtected(wantLocked)) if (p !in Store.locked) Store.setMode(p, LockMode.PIN)
        for (p in managedLocked - wantLocked) Store.setMode(p, null)
        for (s in wantSettings) if (s !in Store.blockedSettings) Store.setBlockedSetting(s, true)
        for (s in managedSettings - wantSettings) Store.setBlockedSetting(s, false)
        for (k in wantKeywords) if (k !in Store.customKeywords) Store.addKeyword(k)
        for (k in managedKeywords - wantKeywords) Store.removeKeyword(k)
        if (wantPlay != Store.blockPlay && (wantPlay || managedPlay)) Store.setBlockPlay(wantPlay)
        if (wantApk != Store.blockApk && (wantApk || managedApk)) Store.setBlockApk(wantApk)
        if (wantTimed.isNotEmpty() || managedTimed.isNotEmpty()) {
            RuleStore.updateConfig { cfg ->
                var c = cfg
                for ((p, s) in wantTimed) {
                    val old = c.apps[p] ?: AppRule()
                    c = c.withApp(p, AppRule(s, old.quota, old.groupId))
                }
                for (p in managedTimed - wantTimed.keys) {
                    val old = c.apps[p] ?: continue
                    c = c.withApp(p, AppRule(null, old.quota, old.groupId))
                }
                c
            }
        }
        // Anything a refused removal left in place (for example during commitment mode) stays managed.
        managedLocked = wantLocked + (managedLocked.filter { it in Store.locked })
        managedTimed = wantTimed.keys
        managedSettings = wantSettings + (managedSettings.filter { it in Store.blockedSettings })
        managedKeywords = wantKeywords + (managedKeywords.filter { it in Store.customKeywords })
        managedPlay = wantPlay || (managedPlay && Store.blockPlay)
        managedApk = wantApk || (managedApk && Store.blockApk)
        save()
    }

    private fun save() {
        sp.edit()
            .putString("groups", encodeGroups(groups))
            .putStringSet("m.locked", managedLocked).putStringSet("m.timed", managedTimed)
            .putStringSet("m.settings", managedSettings).putStringSet("m.keywords", managedKeywords)
            .putBoolean("m.play", managedPlay).putBoolean("m.apk", managedApk)
            .commit()
    }

    private fun encodeGroups(list: List<Group>): String {
        val arr = JSONArray()
        for (g in list) arr.put(
            JSONObject()
                .put("id", g.id).put("name", g.name).put("on", g.enabled)
                .put("apps", JSONArray(g.apps.toList())).put("settings", JSONArray(g.settings.toList()))
                .put("keywords", JSONArray(g.keywords.toList()))
                .put("play", g.blockPlay).put("apk", g.blockApk)
                .put("sched", g.schedule?.let { RuleCodec.encodeSchedule(it) } ?: "")
                .put("planned", JSONArray(g.planned.toList())),
        )
        return arr.toString()
    }

    private fun strings(a: JSONArray?): Set<String> = if (a == null) emptySet() else (0 until a.length()).map { a.getString(it) }.toSet()

    private fun decodeGroups(text: String): List<Group> = runCatching {
        val arr = JSONArray(text)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Group(
                id = o.getString("id"), name = o.optString("name", ""), enabled = o.optBoolean("on", true),
                apps = strings(o.optJSONArray("apps")), settings = strings(o.optJSONArray("settings")),
                keywords = strings(o.optJSONArray("keywords")),
                blockPlay = o.optBoolean("play", false), blockApk = o.optBoolean("apk", false),
                schedule = o.optString("sched", "").takeIf { it.isNotEmpty() }?.let { RuleCodec.decodeSchedule(it) },
                planned = strings(o.optJSONArray("planned")),
            )
        }
    }.getOrDefault(emptyList())
}
