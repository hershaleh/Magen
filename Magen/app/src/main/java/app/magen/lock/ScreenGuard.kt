package app.magen.lock

import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.magen.lock.core.ActivityNames
import app.magen.lock.core.Candidate
import app.magen.lock.core.MatchKind
import app.magen.lock.core.RuleStatus
import app.magen.lock.core.ScreenAction
import app.magen.lock.core.ScreenRule
import app.magen.lock.core.ScreenRuleEngine
import app.magen.lock.core.ScreenSnapshot
import app.magen.lock.core.SelfGuard
import app.magen.lock.core.Signature
import app.magen.lock.core.SignatureBuilder
import app.magen.lock.core.UiNode

/**
 * Screen and component blocking inside the one accessibility service ([GuardService] owns this object; there is no
 * second service). It reads the accessibility tree of the app in front, hands the snapshot to the pure
 * [ScreenRuleEngine], and carries out what the engine decides: go back, or place a touch-blocking cover over one
 * component. All calls arrive on the main thread.
 *
 * Limits (also in docs): only what the app exposes can be recognised; a cover is not proof that an action is blocked;
 * nothing here suspends or blocks a whole app.
 */
class ScreenGuard(private val svc: GuardService) {
    private val engine = ScreenRuleEngine { svc.isEssentialPackage(it) }
    private val covers = HashMap<String, View>()
    private var lastScanAt = 0L
    private var lastPkg = ""
    private var activity: String? = null

    /** Reads the screen as a picture for rules with an OCR condition (see [VisualReader]). Off unless the person opted in. */
    val reader by lazy { VisualReader(svc) }

    /** Counts events that mean the screen changed, so a picture taken before them is never used afterwards. */
    private var generation = 0L

    /** Recent events and actions, newest last. Diagnostics only (shown when a test fails): no logic reads it. */
    private val trace = java.util.ArrayDeque<String>()
    private fun trace(s: String) = synchronized(trace) { if (trace.size >= 80) trace.removeFirst(); trace.addLast("${SystemClock.uptimeMillis() % 1_000_000} $s") }
    fun traceSnapshot(): List<String> = synchronized(trace) { trace.toList() }

    /** Status of every rule as the engine last saw it. Compose state, so the rules screen follows it. */
    var statuses by mutableStateOf<Map<String, RuleStatus>>(emptyMap())
        private set

    // ---- enforcement -------------------------------------------------------------------------------------

    /** Called for every accessibility event of an app other than Magen. */
    fun onEvent(pkg: String, className: String?, isStateChange: Boolean, eventTimeMs: Long? = null, force: Boolean = false) {
        if (SelfGuard.isProtectedLoose(pkg)) return
        trace("ev $pkg/${className?.substringAfterLast('.')} sc=$isStateChange transient=${svc.isTransientPackage(pkg)}")
        // A keyboard or a system popup over the app is not "leaving" it, and says nothing about the app's screen.
        if (svc.isTransientPackage(pkg)) return
        if (pkg != lastPkg) {
            trace("left $lastPkg for $pkg")
            apply(engine.onPackageLeft(lastPkg, ScreenRuleStore.rules))
            lastPkg = pkg
            activity = null
            screenChanged()
        }
        if (isStateChange) screenChanged()
        if (isStateChange && ActivityNames.accepts(className, pkg)) activity = className
        val rules = ScreenRuleStore.rules
        val mine = rules.filter { it.pkg == pkg }
        if (mine.isEmpty()) {
            apply(engine.retain(rules.map { it.id }.toSet()))
            publish()
            return
        }
        val now = SystemClock.uptimeMillis()
        if (!isStateChange && !force && now - lastScanAt < SCAN_GAP_MS) return
        lastScanAt = now
        val snap = snapshot(pkg, now, eventTimeMs) ?: return
        apply(engine.retain(rules.map { it.id }.toSet()))
        apply(engine.evaluate(rules, snap, now))
        publish()
        requestVisualIfNeeded(mine, snap)
    }

    /** The picture of the screen is no longer of the screen in front: a window change, a scroll or an action of ours. */
    private fun screenChanged() { generation++ }

    /** A scroll raises no state change but moves the content; the picture taken before it must not be used after. */
    fun onScroll(pkg: String) { if (pkg == lastPkg) screenChanged() }

    /**
     * A picture is taken only when OCR is on and a rule with an OCR condition already matches the screen by its
     * structure (view ids and activity): a screen that cannot be one of the rules is never read.
     */
    private fun requestVisualIfNeeded(mine: List<ScreenRule>, snap: ScreenSnapshot) {
        if (!OcrSettings.enabled) return
        val wanted = mine.filter { r ->
            r.enabled && r.verified && r.signature.visual.isNotEmpty() && r.problems().isEmpty() &&
                Signature(r.signature.anchors, r.signature.activity).evaluate(snap).kind == MatchKind.MATCH
        }
        if (wanted.isNotEmpty()) reader.maybeCapture(snap, generation, fast = wanted.any { r -> r.signature.visual.any { it.isSequence } }) { reevaluate() }
    }

    /** A new picture arrived: look at the screen again, now with it. */
    private fun reevaluate() {
        if (!Store.blockingEnabled) return
        val front = svc.frontPackage()?.takeUnless { svc.isTransientPackage(it) } ?: return
        if (front != svc.packageName) onEvent(front, null, false, force = true)
    }

    /**
     * Called from the rule tick. Removes covers that belong to an app that is no longer in front, and re-reads the screen
     * of the app in front: a rule that was just added, or a change that raised no accessibility event (a scroll, a
     * view moved by an animation), is then picked up without waiting for the next event.
     */
    fun onTick(currentPkg: String) {
        // A keyboard or a system window (the notification shade) over the app is not the app being left.
        val front = svc.frontPackage()?.takeUnless { svc.isTransientPackage(it) }
        if (covers.isNotEmpty() && front != null && front != lastPkg) {
            trace("tick-left $lastPkg for $front")
            apply(engine.onPackageLeft(lastPkg, ScreenRuleStore.rules))
            lastPkg = front
            publish()
        }
        if (front != null && front != svc.packageName && ScreenRuleStore.rules.any { it.pkg == front }) onEvent(front, null, false)
        reader.idleCheck()
    }

    /** Blocking is paused or the service is stopping: every cover goes and nothing is enforced. */
    fun clear() {
        covers.keys.toList().forEach { removeCover(it) }
        removeCapture()
        statuses = emptyMap()
        reader.stop()
    }

    /** The service is going away: free the OCR engine too. */
    fun shutdown() { clear(); reader.shutdown() }

    private fun publish() {
        val s = engine.statuses
        if (s != statuses) { trace("status " + s.mapValues { it.value.state.name }); statuses = s }
    }

    private fun apply(actions: List<ScreenAction>) {
        for (a in actions) trace("act ${a::class.simpleName} ${a.ruleId}")
        for (a in actions) when (a) {
            is ScreenAction.GoBack -> { screenChanged(); reader.forget(); svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); note("screen_rule_back", a.ruleId) }
            is ScreenAction.GoHome -> { screenChanged(); reader.forget(); svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME); note("screen_rule_home", a.ruleId) }
            is ScreenAction.Cover -> engine.onCoverResult(a.ruleId, placeCover(a.ruleId, a.left, a.top, a.right, a.bottom))
            is ScreenAction.Uncover -> removeCover(a.ruleId)
            is ScreenAction.AutoDisable -> {
                ScreenRuleStore.setEnabled(a.ruleId, false, force = true)
                note("screen_rule_autodisabled", a.ruleId, a.reason)
            }
        }
    }

    private fun note(type: String, ruleId: String, extra: String = "") {
        runCatching { RuleStore.record(type, ruleId, System.currentTimeMillis(), "Screen rule action", extra) }
    }

    // ---- reading the screen ----------------------------------------------------------------------------------

    /** The real size of the display in its current rotation (what node bounds are measured in). */
    private fun screenSize(): Pair<Int, Int> {
        val dm = DisplayMetrics()
        val display = svc.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        @Suppress("DEPRECATION")
        display.getRealMetrics(dm)
        return dm.widthPixels to dm.heightPixels
    }

    /**
     * Reads the active window now. Returns null when the window is gone or belongs to another package than the event,
     * which is exactly the stale-event case: such a read must not drive any enforcement.
     */
    fun snapshot(eventPkg: String?, nowMs: Long, eventTimeMs: Long? = null): ScreenSnapshot? {
        val root = svc.rootInActiveWindow ?: return null
        return try { snapshot(root, eventPkg, nowMs, eventTimeMs) } finally { svc.releaseNode(root) }
    }

    private fun snapshot(root: AccessibilityNodeInfo, eventPkg: String?, nowMs: Long, eventTimeMs: Long?): ScreenSnapshot? {
        val rootPkg = root.packageName?.toString() ?: return null
        if (eventPkg != null && eventPkg != rootPkg) return null
        val nodes = ArrayList<UiNode>()
        val r = Rect()
        fun walk(n: AccessibilityNodeInfo, parent: Int, depth: Int) {
            if (nodes.size >= MAX_NODES || depth > MAX_DEPTH) return
            val idx = nodes.size
            runCatching {
                n.getBoundsInScreen(r)
                nodes += UiNode(
                    idx, parent, depth, n.viewIdResourceName, n.className?.toString(),
                    n.text?.toString() ?: "", n.contentDescription?.toString() ?: "",
                    n.isClickable, n.isEnabled, n.isVisibleToUser, r.left, r.top, r.right, r.bottom,
                )
            }.onFailure { return } // a node that became invalid mid-read: give up this node, not the app
            for (i in 0 until n.childCount) {
                val c = runCatching { n.getChild(i) }.getOrNull() ?: continue
                try { walk(c, idx, depth + 1) } finally { svc.releaseNode(c) }
            }
        }
        runCatching { walk(root, -1, 0) }
        if (nodes.isEmpty()) return null
        val (w, h) = screenSize()
        return ScreenSnapshot(rootPkg, eventPkg, activity, nodes, w, h, nowMs, eventTimeMs ?: nowMs, generation, if (OcrSettings.enabled) reader.latest else null, if (OcrSettings.enabled) reader.recent else emptyList())
    }

    // ---- covers --------------------------------------------------------------------------------------------------

    private fun placeCover(id: String, l: Int, t: Int, r: Int, b: Int): Boolean {
        val wanted = Rect(l, t, r, b)
        // The same place again: leave the window alone. Removing and re-adding it on every read would leave short gaps
        // in which a touch reaches the component, and would flicker.
        if (covers.containsKey(id) && placed[id] == wanted) return true
        covers[id]?.let { existing ->
            val lp0 = existing.layoutParams as? WindowManager.LayoutParams
            if (lp0 != null) {
                lp0.width = r - l; lp0.height = b - t; lp0.x = l; lp0.y = t
                if (svc.updateOverlayView(existing, lp0)) { placed[id] = wanted; return true }
            }
        }
        removeCover(id)
        val v = FrameLayout(svc).apply {
            setBackgroundColor(0xE6222222.toInt())
            addView(
                TextView(context).apply { text = "חסום"; setTextColor(Color.WHITE); textSize = 11f; gravity = Gravity.CENTER },
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
            )
        }
        val lp = svc.overlayParams(r - l, b - t, Gravity.TOP or Gravity.LEFT, t).also {
            it.x = l
            it.title = "MagenCover-$id" // a stable name: tests and `dumpsys` can tell this window from others
            // Without this a display cutout shifts the cover in landscape and it no longer sits on the component.
            if (Build.VERSION.SDK_INT >= 30) it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else if (Build.VERSION.SDK_INT >= 28) it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        placed[id] = Rect(l, t, r, b)
        // Diagnostics/tests only: when this cover drew its first frame (until then the window is not on the screen yet).
        v.viewTreeObserver.addOnDrawListener(object : android.view.ViewTreeObserver.OnDrawListener {
            override fun onDraw() { if (covers[id] === v && !drawnAt.containsKey(id)) { drawnAt[id] = SystemClock.uptimeMillis(); trace("drawn $id") } }
        })
        return if (svc.addOverlayView(v, lp)) { covers[id] = v; true } else { placed.remove(id); false }
    }

    /** Where each cover was asked to sit, by rule id (for diagnostics and tests). */
    private val placed = HashMap<String, Rect>()

    fun coverBounds(): Map<String, Rect> = placed.mapValues { Rect(it.value) }

    /** Where the cover windows really are on the screen right now (main thread). For tests and diagnostics. */
    fun coverWindowBounds(): Map<String, Rect> = covers.mapValues { (_, v) ->
        val loc = IntArray(2); v.getLocationOnScreen(loc)
        Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
    }

    /** When each cover drew its first frame, by rule id. For tests and diagnostics; nothing reads it to decide anything. */
    private val drawnAt = HashMap<String, Long>()
    fun coverDrawn(): Set<String> = drawnAt.keys.toSet()

    private fun removeCover(id: String) {
        drawnAt.remove(id)
        placed.remove(id)
        covers.remove(id)?.let { svc.removeOverlayView(it) }
    }

    // ---- creating a rule from the screen ---------------------------------------------------------------------------

    private var captureButton: View? = null
    private var capturePanel: View? = null
    private var armedAt = 0L

    /** Arms "pick from screen": while armed, a button floats over any ordinary app. */
    fun armCapture() { armedAt = SystemClock.uptimeMillis(); removeCapture() }

    private fun armed() = armedAt != 0L && SystemClock.uptimeMillis() - armedAt < CAPTURE_WINDOW_MS

    /** Shows or hides the floating button for the app now in front. */
    fun updateCapture(pkg: String) {
        if (!armed()) { if (armedAt != 0L) { armedAt = 0L; removeCapture() }; return }
        if (svc.isEssentialPackage(pkg) || SelfGuard.isProtectedLoose(pkg)) { if (capturePanel == null) removeCapture(); return }
        if (captureButton != null || capturePanel != null) return
        val v = TextView(svc).apply {
            text = "חסום מסך או רכיב כאן"
            setTextColor(Color.WHITE); textSize = 15f
            setPadding(svc.dp(20), svc.dp(12), svc.dp(20), svc.dp(12))
            background = GradientDrawable().apply { setColor(0xFF4F46E5.toInt()); cornerRadius = svc.dp(28).toFloat() }
            setOnClickListener { showPanel() }
        }
        val lp = svc.overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, svc.dp(110))
        if (svc.addOverlayView(v, lp)) captureButton = v
    }

    private fun showPanel() {
        val pkg = svc.frontPackage()
        val snap = if (pkg != null) snapshot(pkg, SystemClock.uptimeMillis()) else null
        if (snap == null || snap.pkg == null || svc.isEssentialPackage(snap.pkg) || SelfGuard.isProtectedLoose(snap.pkg)) {
            Toast.makeText(svc, "לא ניתן לקרוא את המסך הזה", Toast.LENGTH_LONG).show(); return
        }
        removeOverlayOnly(captureButton); captureButton = null
        val cands = SignatureBuilder.candidates(snap)
        val usable = cands.filter { it.usable }
        val unusable = cands.size - usable.size
        val screenRule = SignatureBuilder.screenRule(newId(), snap, "מסך ב-${snap.pkg}")
        val panel = LinearLayout(svc).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(svc.dp(20), svc.dp(18), svc.dp(20), svc.dp(10))
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = svc.dp(24).toFloat() }
            addView(label("מה לחסום? האפליקציה עצמה תישאר שמישה.", 16f))
            if (screenRule != null) {
                addView(Button(svc).apply {
                    text = "חסום את המסך הנוכחי"; isAllCaps = false
                    setOnClickListener { finish(screenRule) }
                })
            } else {
                addView(label("אי אפשר לזהות את המסך הזה באופן אמין (האפליקציה לא חושפת מספיק מזהים).", 13f))
            }
            usable.take(MAX_SHOWN).forEach { c -> addView(Button(svc).apply {
                text = "חסום רכיב: ${c.label.take(28)}"; isAllCaps = false
                setOnClickListener { createComponent(snap, c) }
            }) }
            if (unusable > 0) addView(label("$unusable רכיבים אינם ניתנים לזיהוי אמין (אין מזהה, או שאינו ייחודי), ולכן לא מוצעים.", 12f))
            addView(Button(svc).apply { text = "ביטול"; isAllCaps = false; setOnClickListener { armedAt = 0L; removeCapture() } })
        }
        val scroll = android.widget.ScrollView(svc).apply { addView(panel) }
        if (svc.addOverlayView(scroll, svc.overlayParams(svc.dp(300), WindowManager.LayoutParams.WRAP_CONTENT, Gravity.CENTER))) capturePanel = scroll
    }

    private fun label(t: String, size: Float) = TextView(svc).apply {
        text = t; setTextColor(0xFF1B1B2F.toInt()); textSize = size; setPadding(0, 0, 0, svc.dp(8))
    }

    private fun newId() = "sr" + java.lang.Long.toString(System.currentTimeMillis(), 36) + (0..999).random()

    private fun createComponent(snap: ScreenSnapshot, c: Candidate) {
        val rule = SignatureBuilder.componentRule(newId(), snap, c, c.label.take(40))
        if (rule == null) { Toast.makeText(svc, "לא ניתן ליצור כלל אמין לרכיב הזה", Toast.LENGTH_LONG).show(); return }
        finish(rule)
    }

    /**
     * The person picked this on the real screen and the builder checked the proposal against that same screen, so the
     * rule is marked verified. Rules that arrive any other way (import, restore) are not.
     */
    private fun finish(rule: ScreenRule) {
        val ok = ScreenRuleStore.add(rule.copy(verified = true))
        armedAt = 0L
        removeCapture()
        Toast.makeText(svc, if (ok) "הכלל נוסף. אפשר לראות את מצב האכיפה במסך \"חסימת מסכים ורכיבים\"" else "הכלל לא נוסף (השינויים נעולים כעת, או שהכלל אינו תקין)", Toast.LENGTH_LONG).show()
    }

    private fun removeOverlayOnly(v: View?) { if (v != null) svc.removeOverlayView(v) }

    private fun removeCapture() {
        removeOverlayOnly(captureButton); removeOverlayOnly(capturePanel)
        captureButton = null; capturePanel = null
    }

    companion object {
        private const val SCAN_GAP_MS = 200L
        private const val MAX_NODES = 800
        private const val MAX_DEPTH = 30
        private const val CAPTURE_WINDOW_MS = 10 * 60_000L
        private const val MAX_SHOWN = 6
    }
}
