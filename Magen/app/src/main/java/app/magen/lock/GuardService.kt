package app.magen.lock

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import app.magen.lock.core.AppRule
import app.magen.lock.core.BlockSource
import app.magen.lock.core.Decision
import app.magen.lock.core.KeywordMatch
import app.magen.lock.core.Focus
import app.magen.lock.core.SelfGuard
import app.magen.lock.core.WebFilter
import app.magen.lock.core.VideoDetector
import app.magen.lock.core.VideoSignals
import app.magen.lock.core.InstallerScreen

/**
 * The enforcement engine. It watches which window is on screen and
 *  - shows the lock screen over locked apps,
 *  - closes the Play Store when it offers a new install (updates stay allowed),
 *  - closes the package installer for APK installs,
 *  - closes restricted Settings pages and protects Magen itself from removal.
 */
class GuardService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: GuardService? = null
        private const val CHANNEL = "magen_guard"
        private const val NOTIF_OFF = 41
        private const val RULE_TICK_MS = 5_000L
        const val VIDEO_SCAN_MS = 600L
        const val VIDEO_HOLD_MS = 4_000L
        private const val CAPTURE_WINDOW_MS = 10 * 60_000L
        private val GENERIC_TITLES = setOf(
            "settings", "search settings", "navigate up", "back", "more options", "search",
            "הגדרות", "חיפוש בהגדרות", "נווט למעלה", "חזרה", "אפשרויות נוספות", "חיפוש",
        )
    }

    private val handler = Handler(Looper.getMainLooper())
    private var cover: View? = null
    private var captureButton: View? = null
    private var capturePanel: View? = null
    private var captureArmedAt = 0L
    private val hideCoverRunnable = Runnable { removeCover() }
    private var recheckPkg: String? = null
    private val recheck = Runnable {
        val p = recheckPkg ?: return@Runnable
        recheckPkg = null
        if (Store.blockingEnabled && Store.hasPin && Store.locked.containsKey(p) && activeIs(p)) enforceLock(p)
    }

    private var currentApp = ""
    private val tempUnlocked = HashSet<String>()
    private var lastLaunch = 0L
    private var lastScan = 0L
    private var lastBlock = 0L
    private var lastMaint = 0L
    private var imePkgs: Set<String> = emptySet()
    private var imeAt = 0L

    /** Counts foreground time and applies quotas, schedules and Shabbat blocking (see [RuleRuntime]). */
    private val ruleTick = object : Runnable {
        override fun run() {
            tickRules()
            handler.postDelayed(this, RULE_TICK_MS)
        }
    }

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            currentApp = ""
            if (Store.relockOnScreenOff) {
                tempUnlocked.clear()
                Store.clearMainUnlocked()
            }
        }
    }

    /** Keeps the app lists and the rules in step with installs and removals (spec section 3.1). */
    private val packageChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val pkg = intent.data?.schemeSpecificPart ?: return
            val removed = intent.action == Intent.ACTION_PACKAGE_REMOVED
            if (removed && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
            if (removed && RuleStore.config.apps.containsKey(pkg)) {
                // A removed app keeps no rule behind; the change is skipped (and retried on the next removal) while settings are locked.
                if (RuleStore.updateConfig { it.withApp(pkg, AppRule()) }) {
                    RuleStore.record("app_removed", pkg, System.currentTimeMillis(), "An app with rules was uninstalled and its rules were removed.", "package=$pkg")
                }
            }
            AppsChanged.version++
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        ContextCompat.registerReceiver(
            this, packageChanges,
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addDataScheme("package")
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        runCatching { NotificationManagerCompat.from(this).cancel(NOTIF_OFF) }
        ContextCompat.registerReceiver(
            this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        handler.removeCallbacks(ruleTick)
        handler.post(ruleTick)
    }

    override fun onDestroy() {
        instance = null
        handler.removeCallbacks(ruleTick)
        RuleRuntime.flush()
        removeCover()
        removeCapture()
        runCatching { screenGuard.shutdown() }
        // Warn when protection is switched off (by hand, by the system or by a crash of the service).
        if (Store.hasPin && Store.protect && !Store.uninstallAllowed()) notifyServiceOff()
        runCatching { unregisterReceiver(screenOff) }
        runCatching { unregisterReceiver(packageChanges) }
        super.onDestroy()
    }

    override fun onInterrupt() {}

    fun markUnlocked(pkg: String) {
        tempUnlocked.add(pkg)
        hideCoverSoon()
    }

    // ---- accessibility-off alert -------------------------------------------------------------

    private fun notifyServiceOff() {
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_HIGH),
                )
            }
            val open = PendingIntent.getActivity(
                this, 0,
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_fg)
                .setContentTitle(getString(R.string.notif_off_title))
                .setContentText(getString(R.string.notif_off_text))
                .setStyle(NotificationCompat.BigTextStyle().bigText(getString(R.string.notif_off_text)))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            if (NotificationManagerCompat.from(this).areNotificationsEnabled()) {
                NotificationManagerCompat.from(this).notify(NOTIF_OFF, n)
            }
        }
    }

    // ---- instant cover over locked apps ------------------------------------------------------

    internal fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    internal fun overlayParams(w: Int, h: Int, gravity: Int, y: Int = 0): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).also {
            it.gravity = gravity
            it.y = y
        }

    internal fun addOverlayView(v: View, lp: WindowManager.LayoutParams): Boolean = addOverlay(v, lp)

    internal fun removeOverlayView(v: View) = removeOverlay(v)

    internal fun updateOverlayView(v: View, lp: WindowManager.LayoutParams): Boolean =
        runCatching { getSystemService(WindowManager::class.java).updateViewLayout(v, lp) }.isSuccess

    private fun addOverlay(v: View, lp: WindowManager.LayoutParams): Boolean =
        runCatching { getSystemService(WindowManager::class.java).addView(v, lp) }.isSuccess

    private fun removeOverlay(v: View?) {
        if (v != null) runCatching { getSystemService(WindowManager::class.java).removeView(v) }
    }

    /** Solid screen shown the moment a locked app appears, so its content never flashes before the lock. */
    private fun showCover() {
        if (cover != null) {
            handler.removeCallbacks(hideCoverRunnable)
            handler.postDelayed(hideCoverRunnable, 1500)
            return
        }
        val v = FrameLayout(this).apply {
            setBackgroundColor(0xFF4F46E5.toInt())
            addView(
                ImageView(context).apply { setImageResource(R.drawable.ic_fg) },
                FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER),
            )
        }
        val full = WindowManager.LayoutParams.MATCH_PARENT
        if (addOverlay(v, overlayParams(full, full, Gravity.TOP))) {
            cover = v
            handler.postDelayed(hideCoverRunnable, 1500)
        }
    }

    private fun removeCover() {
        handler.removeCallbacks(hideCoverRunnable)
        removeOverlay(cover)
        cover = null
    }

    /** Called once the lock screen is on top: remove the cover a moment later so there is no gap. */
    fun hideCoverSoon() {
        if (cover == null) return
        handler.removeCallbacks(hideCoverRunnable)
        handler.postDelayed(hideCoverRunnable, 150)
    }

    // ---- pick a Settings page from the screen ------------------------------------------------

    /** Arms "pick from screen": a floating button appears in Settings; tapping it offers the page title to block. */
    fun armScreenCapture() = screenGuard.armCapture()

    fun armCapture() {
        captureArmedAt = SystemClock.uptimeMillis()
        removeCapture()
    }

    private fun captureArmed() =
        captureArmedAt != 0L && SystemClock.uptimeMillis() - captureArmedAt < CAPTURE_WINDOW_MS

    private fun updateCapture(pkg: String, state: Boolean) {
        if (!captureArmed()) {
            if (captureArmedAt != 0L) {
                captureArmedAt = 0L
                removeCapture()
            }
            return
        }
        if (pkg in Catalog.SETTINGS) {
            showCaptureButton()
        } else if (state && pkg != packageName && !isTransient(pkg)) {
            removeCapture()
        }
    }

    private fun showCaptureButton() {
        if (captureButton != null || capturePanel != null) return
        val v = TextView(this).apply {
            text = getString(R.string.capture_button)
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(dp(20), dp(12), dp(20), dp(12))
            background = GradientDrawable().apply {
                setColor(0xFF4F46E5.toInt())
                cornerRadius = dp(28).toFloat()
            }
            setOnClickListener { showCapturePanel() }
        }
        if (addOverlay(v, overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, dp(110)))) {
            captureButton = v
        }
    }

    private fun showCapturePanel() {
        val root = rootInActiveWindow
        val titles = try {
            if (root != null && root.packageName?.toString() in Catalog.SETTINGS) pageTitles(root) else emptyList()
        } finally { root?.let { releaseNode(it) } }
        if (titles.isEmpty()) {
            Toast.makeText(this, R.string.capture_none, Toast.LENGTH_LONG).show()
            return
        }
        removeOverlay(captureButton)
        captureButton = null
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(24).toFloat()
            }
            addView(
                TextView(context).apply {
                    text = getString(R.string.capture_pick_title)
                    setTextColor(0xFF1B1B2F.toInt())
                    textSize = 17f
                    setPadding(0, 0, 0, dp(8))
                },
            )
            titles.forEach { t ->
                addView(
                    Button(context).apply {
                        text = t
                        isAllCaps = false
                        setOnClickListener { captureDone(t) }
                    },
                )
            }
            addView(
                Button(context).apply {
                    text = getString(R.string.cancel)
                    isAllCaps = false
                    setOnClickListener {
                        captureArmedAt = 0L
                        removeCapture()
                    }
                },
            )
        }
        if (addOverlay(panel, overlayParams(dp(300), WindowManager.LayoutParams.WRAP_CONTENT, Gravity.CENTER))) {
            capturePanel = panel
        }
    }

    private fun captureDone(title: String) {
        Store.addKeyword(title)
        captureArmedAt = 0L
        removeCapture()
        Toast.makeText(this, getString(R.string.capture_done, title), Toast.LENGTH_LONG).show()
    }

    private fun removeCapture() {
        removeOverlay(captureButton)
        removeOverlay(capturePanel)
        captureButton = null
        capturePanel = null
    }

    /** Likely page titles on the current Settings screen: text in the top 30%, highest first. */
    private fun pageTitles(root: AccessibilityNodeInfo): List<String> {
        val limit = (resources.displayMetrics.heightPixels * 0.30).toInt()
        val found = ArrayList<Pair<Int, String>>()
        val r = Rect()
        var count = 0
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (count++ > 700 || depth > 25) return
            n.getBoundsInScreen(r)
            if (r.bottom in 1..limit) {
                listOfNotNull(n.text?.toString(), n.contentDescription?.toString()).forEach { raw ->
                    val t = raw.trim()
                    if (t.length in 2..50 && Catalog.norm(t) !in GENERIC_TITLES) found.add(r.top to t)
                }
            }
            n.eachChild { walk(it, depth + 1) }
        }
        walk(root, 0)
        return found.sortedBy { it.first }.map { it.second }.distinct().take(4)
    }

    // ---- events ------------------------------------------------------------------------------

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        val pkg = e.packageName?.toString() ?: return
        if (e.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            // Only tells the OCR condition that its picture is out of date; nothing else reacts to scrolling.
            if (pkg != packageName) runCatching { screenGuard.onScroll(pkg) }
            return
        }
        val state = e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (state) onForeground(pkg, e.className?.toString())
        if (state) tickRules()
        maintain()

        if (Store.blockingEnabled && Store.hasPin && Store.locked.containsKey(pkg) && (state || activeIs(pkg))) enforceLock(pkg)
        updateCapture(pkg, state)
        if (pkg != packageName) {
            runCatching { screenGuard.updateCapture(pkg) }
            if (Store.blockingEnabled) runCatching { screenGuard.onEvent(pkg, e.className?.toString(), state, e.eventTime) }
        }

        scanVideo(pkg)
        runCatching { scanWeb(pkg) }

        val now = SystemClock.uptimeMillis()
        if (!state && now - lastScan < 250) return
        when {
            pkg == Catalog.PLAY -> if (Store.blockingEnabled && Store.blockPlay) {
                lastScan = now
                scanPlay()
            }
            pkg in Catalog.SETTINGS -> {
                lastScan = now
                scanSettings()
            }
            pkg in Catalog.INSTALLERS -> {
                lastScan = now
                scanInstaller()
            }
        }
    }

    internal fun isEssentialPackage(pkg: String): Boolean = isEssential(pkg)

    internal fun isTransientPackage(pkg: String): Boolean = isTransient(pkg)

    /** The package of the window in front right now, or null when it cannot be read. */
    internal fun frontPackage(): String? = rootPackage()

    /** Screen and component blocking (see [ScreenGuard]). Same service, same events. */
    val screenGuard by lazy { ScreenGuard(this) }

    /** Apps that are never blocked by quotas, schedules or Shabbat: Magen, the launcher, calls, the system and the installer. */
    private fun isEssential(pkg: String): Boolean {
        if (pkg == packageName || SelfGuard.isProtected(pkg) || pkg in Catalog.SETTINGS || pkg in Catalog.INSTALLERS || isTransient(pkg)) return true
        if (pkg == "com.android.systemui" || pkg == "com.android.emergency" || pkg == launcherPackage() || pkg == dialerPackage()) return true
        return false
    }

    private var launcherPkg: String? = null
    private fun launcherPackage(): String? {
        if (launcherPkg == null) {
            launcherPkg = runCatching {
                packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
                    ?.activityInfo?.packageName
            }.getOrNull()
        }
        return launcherPkg
    }

    private fun dialerPackage(): String? =
        runCatching { getSystemService(android.telecom.TelecomManager::class.java)?.defaultDialerPackage }.getOrNull()

    // ---- VideoStop -----------------------------------------------------------------------------

    /** Hands a node back to the system's pool. Needed before API 33; from there recycling does nothing. */
    @Suppress("DEPRECATION")
    /** Before API 33 a node must be recycled to return it to the pool; from 33 recycle() is a deprecated no-op. */
    internal fun releaseNode(n: AccessibilityNodeInfo) { if (Build.VERSION.SDK_INT < 33) runCatching { n.recycle() } }

    /** Visits each child and releases it afterwards, also on early return or exception. */
    private inline fun AccessibilityNodeInfo.eachChild(block: (AccessibilityNodeInfo) -> Unit) {
        for (i in 0 until childCount) {
            val c = getChild(i) ?: continue
            try { block(c) } finally { releaseNode(c) }
        }
    }

    /** Package of the front window; the root is released at once. */
    private fun rootPackage(): String? {
        val root = rootInActiveWindow ?: return null
        return try { root.packageName?.toString() } finally { releaseNode(root) }
    }

    private var videoPkg: String? = null
    private var videoSeenAt = 0L
    private var lastVideoScan = 0L

    /** Looks for a video player in the front app when VideoStop applies to it, and lets the central engine block it. */
    private fun scanVideo(pkg: String) {
        if (!RuleStore.config.video.applies(pkg) || isEssential(pkg)) {
            if (videoPkg == pkg) videoPkg = null
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastVideoScan < VIDEO_SCAN_MS) return
        lastVideoScan = now
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != pkg) { releaseNode(root); return }
        val ids = ArrayList<String>()
        val classes = ArrayList<String>()
        val labels = ArrayList<String>()
        var count = 0

        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (count++ > 700 || depth > 25) return
            n.viewIdResourceName?.let { ids.add(it) }
            n.className?.toString()?.let { classes.add(it) }
            n.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { labels.add(it) }
            n.eachChild { walk(it, depth + 1) }
        }
        try { walk(root, 0) } finally { releaseNode(root) }
        if (VideoDetector.detect(VideoSignals(ids, classes, labels))) {
            videoPkg = pkg
            videoSeenAt = now
            tickRules()
        }
    }

    private fun tickRules() {
        runCatching { Store.resumeIfDue() }
        // Every few seconds, not only on events, so a rule that ends releases its app on an idle screen too.
        AppSuspender.sync(this, accessibilityRunning = true)
        AppSuspender.schedule(this)
        runCatching { if (Store.blockingEnabled) screenGuard.onTick(currentApp) else screenGuard.clear() }
        runCatching {
            val pkg = currentApp.takeIf { it.isNotEmpty() }
            val essential = pkg == null || isEssential(pkg)
            val video = pkg != null && videoPkg == pkg && SystemClock.elapsedRealtime() - videoSeenAt < VIDEO_HOLD_MS
            val step = RuleRuntime.step(this, pkg, essential, video)
            RuleRuntime.notify(this, step.warnings)
            // A stale foreground event must not block an app that is no longer in front.
            val inFront = pkg == null || rootPackage().let { it == null || it == pkg }
            if (pkg != null && !essential && inFront) {
                val d = step.decision
                val now = ExtrasStore.now()
                // Approved extra time lifts only the one source it was approved for (schedule or quota); Shabbat, custom
                // rules, focus, places, web and screen rules are never lifted by it, and neither is any other source.
                val remaining = ExtrasStore.remainingSources(pkg, d.sources)
                when {
                    remaining.isNotEmpty() -> enforceBlock(Decision(remaining), pkg)
                    Focus.blocks(ExtrasStore.focus, now, pkg, false) -> enforceExtra(R.string.blocked_focus, pkg)
                    ExtrasRuntime.activeRules(this).any { it.blocks(pkg, false) } -> enforceExtra(R.string.blocked_place, pkg)
                }
            }
        }
    }

    private fun enforceExtra(@StringRes reason: Int, pkg: String) {
        if (SelfGuard.isProtected(pkg)) return
        performGlobalAction(GLOBAL_ACTION_HOME)
        block(reason, pkg)
    }

    private var lastWebScan = 0L

    /** Reads the address bar of a browser in front and closes the page when its address is on the block list. */
    private fun scanWeb(pkg: String) {
        if (!ExtrasStore.webEnabled || pkg == packageName || isEssential(pkg)) return
        val now = SystemClock.uptimeMillis()
        if (now - lastWebScan < 400) return
        lastWebScan = now
        val root = rootInActiveWindow ?: return
        var hit = false
        var count = 0
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (hit || count++ > 500 || depth > 22) return
            if (WebFilter.isUrlBarId(n.viewIdResourceName) && ExtrasStore.webBlocked(n.text?.toString())) {
                hit = true
                return
            }
            n.eachChild { walk(it, depth + 1) }
        }
        try {
            if (root.packageName?.toString() != pkg) return
            walk(root, 0)
        } finally { releaseNode(root) }
        if (hit) {
            performGlobalAction(GLOBAL_ACTION_HOME)
            block(R.string.blocked_web, pkg)
        }
    }

    private fun enforceBlock(d: Decision, pkg: String) {
        if (SelfGuard.isProtected(pkg)) return
        val reason = when (d.primary) {
            BlockSource.SHABBAT -> R.string.blocked_shabbat
            BlockSource.SCHEDULE -> R.string.blocked_schedule
            BlockSource.PERSONAL_QUOTA -> R.string.blocked_quota
            BlockSource.GROUP_QUOTA -> R.string.blocked_group_quota
            BlockSource.CUSTOM_RULE -> R.string.blocked_video
            else -> R.string.blocked_rule
        }
        performGlobalAction(GLOBAL_ACTION_HOME)
        block(reason, pkg)
    }

    private fun maintain() {
        val n = SystemClock.uptimeMillis()
        if (n - lastMaint > 15_000) {
            lastMaint = n
            Policy.apply()
        }

    }

    // ---- app lock ----------------------------------------------------------------------------

    private fun onForeground(pkg: String, cls: String?) {
        if (isTransient(pkg)) return
        if (pkg == packageName) {
            // Magen's own lock/block screens appear over the app that is being guarded: not "leaving" it.
            // Magen's main window, on the other hand, means the person left the guarded app.
            if (cls != MainActivity::class.java.name) return
        }
        if (pkg != currentApp) {
            // Another app (or Magen) is now in front: every temporary unlock except the new one ends here.
            tempUnlocked.retainAll { it == pkg }
            currentApp = pkg
        }
    }

    private fun isTransient(pkg: String) = pkg in Catalog.TRANSIENT || pkg in ime()

    private fun ime(): Set<String> {
        val n = SystemClock.uptimeMillis()
        if (n - imeAt > 60_000) {
            imeAt = n
            imePkgs = runCatching {
                getSystemService(InputMethodManager::class.java).enabledInputMethodList.map { it.packageName }.toSet()
            }.getOrDefault(imePkgs)
        }
        return imePkgs
    }

    private fun activeIs(pkg: String) = rootPackage() == pkg

    private fun enforceLock(pkg: String) {
        // Never lock Magen itself (its own lock screen would then lock itself in a loop) or its Keeper.
        if (SelfGuard.isProtected(pkg)) return
        val mode = Store.locked[pkg] ?: return
        if (pkg in tempUnlocked) return
        if (mode == LockMode.MAIN && pkg in Store.mainUnlocked) return
        val now = SystemClock.uptimeMillis()
        if (now - lastLaunch < 600) {
            // The event arrived too soon after the previous lock screen. It may be the only one this app
            // produces, so look again shortly instead of leaving the app unprotected.
            recheckPkg = pkg
            handler.removeCallbacks(recheck)
            handler.postDelayed(recheck, 700)
            return
        }
        lastLaunch = now
        showCover()
        startActivity(
            Intent(this, LockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(LockActivity.EXTRA_PKG, pkg),
        )
    }

    // ---- Google Play -------------------------------------------------------------------------

    private fun scanPlay() {
        val root = rootInActiveWindow ?: return
        try { scanPlay(root) } finally { releaseNode(root) }
    }

    private fun scanPlay(root: AccessibilityNodeInfo) {
        if (root.packageName?.toString() != Catalog.PLAY) return
        val visibleTexts = collect(root, false).map { Catalog.norm(it) }
        // Ignore generic home-feed/ad cards: their Install buttons are ads, not a user opening
        // a specific app page. Still block Install on search results and app-detail pages.
        val homeFeed = visibleTexts.any { it in setOf("for you", "recommended for you", "מומלץ בשבילך", "בשבילך") } &&
            visibleTexts.none { it in setOf("what's new", "about this app", "ratings and reviews", "מה חדש", "מידע על האפליקציה", "דירוגים וביקורות") }
        if (!homeFeed && hasInstallAction(root)) block(R.string.blocked_play)
    }

    /**
     * Only count a visible install label when it belongs to a clickable control. This avoids
     * matching review text, ad descriptions, and unrelated text that merely contains "install".
     */
    private fun hasInstallAction(root: AccessibilityNodeInfo): Boolean {
        var count = 0
        fun walk(node: AccessibilityNodeInfo, depth: Int, clickableAncestor: Boolean): Boolean {
            if (count++ > 900 || depth > 28) return false
            val clickable = clickableAncestor || node.isClickable
            val labels = listOfNotNull(node.text?.toString(), node.contentDescription?.toString())
                .map { Catalog.norm(it) }
            if (clickable && labels.any { it in Catalog.installWords }) return true
            node.eachChild { if (walk(it, depth + 1, clickable)) return true }
            return false
        }
        return walk(root, 0, false)
    }

    // ---- Settings ----------------------------------------------------------------------------

    private fun scanSettings() {
        val root = rootInActiveWindow ?: return
        try { scanSettings(root) } finally { releaseNode(root) }
    }

    private fun scanSettings(root: AccessibilityNodeInfo) {
        if (root.packageName?.toString() !in Catalog.SETTINGS) return
        val top = collect(root, true).map { Catalog.norm(it) }
        if (top.isEmpty()) return

        val selfProtected = Store.protect && !Store.uninstallAllowed() && Policy.isAdmin(this)
        // Best-effort protection: close the Accessibility page while Magen is enabled.
        // Android/OEM shortcuts may still bypass this when the service is switched off.
        val accessibilityPage = Catalog.byId["accessibility"]?.keywords?.any { Catalog.norm(it) in top } == true
        if (Store.protect && Policy.isAdmin(this) && accessibilityPage) {
            block(R.string.blocked_settings)
            return
        }
        if (selfProtected && (top.any { t -> Catalog.ownNames.any { t.contains(it) } } || top.any { it in Catalog.adminPages })) {
            block(R.string.blocked_self)
            return
        }
        if (Store.blockingEnabled && Store.blockApk && top.any { it in Catalog.unknownSources }) {
            block(R.string.blocked_apk)
            return
        }
        // "Contains" matching for the person's own keywords and the built-in categories (issue #8). The protection checks above
        // keep their exact matching on purpose.
        val hit = Store.blockingEnabled && Store.blockedSettings.mapNotNull { Catalog.byId[it] }
            .any { c -> c.keywords.any { KeywordMatch.matchesAny(it, top) } }
        val custom = Store.blockingEnabled && Store.customKeywords.any { KeywordMatch.matchesAny(it, top) }
        if (hit || custom) block(R.string.blocked_settings)
    }

    // ---- package installer -------------------------------------------------------------------

    private fun scanInstaller() {
        val root = rootInActiveWindow ?: return
        try { scanInstaller(root) } finally { releaseNode(root) }
    }

    private fun scanInstaller(root: AccessibilityNodeInfo) {
        if (root.packageName?.toString() !in Catalog.INSTALLERS) return
        val texts = collect(root, false).map { Catalog.norm(it) }
        val mentionsUs = texts.any { t -> Catalog.ownNames.any { t.contains(it) } }
        // The person asked Magen to update itself a moment ago: let that one installer dialog through.
        if (mentionsUs && Updater.windowOpen()) return
        val approval = Store.uninstallAllowed()
        if (Store.protect && !approval && mentionsUs) {
            block(R.string.blocked_self)
            return
        }
        val nodes = collectInstallerNodes(root)
        val isUninstall = InstallerScreen.isUninstall(nodes)
        // Magen's own uninstall, confirmed with the code, must not be blocked by an unfamiliar dialog wording.
        val ownApprovedUninstall = InstallerScreen.isApprovedMagenUninstall(nodes, mentionsUs, approval)
        if (Store.blockingEnabled && Store.blockApk && !isUninstall && !ownApprovedUninstall) block(R.string.blocked_apk)
    }

    // ---- helpers -----------------------------------------------------------------------------

    private fun block(@StringRes reason: Int, blockedPackage: String? = null) {
        val n = SystemClock.uptimeMillis()
        if (n - lastBlock < 1500) return
        lastBlock = n
        startActivity(
            Intent(this, BlockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(BlockActivity.EXTRA_REASON, reason)
                .putExtra(BlockActivity.EXTRA_PACKAGE, blockedPackage),
        )
    }

    /**
     * The installer window as [InstallerScreen] nodes: normalised text, whether the node (or an ancestor) is
     * clickable, and its view id. A node with a view id but no text is kept, because the id is a signal too.
     */
    private fun collectInstallerNodes(root: AccessibilityNodeInfo): List<InstallerScreen.Node> {
        val out = ArrayList<InstallerScreen.Node>()
        var count = 0

        fun walk(n: AccessibilityNodeInfo, depth: Int, clickableAncestor: Boolean) {
            if (count++ > 700 || depth > 25) return
            val clickable = clickableAncestor || n.isClickable
            val id = n.viewIdResourceName
            val labels = listOfNotNull(n.text?.toString(), n.contentDescription?.toString()).filter { it.isNotBlank() }
            if (labels.isEmpty()) {
                if (id != null) out.add(InstallerScreen.Node("", clickable, id))
            } else {
                labels.forEach { out.add(InstallerScreen.Node(Catalog.norm(it), clickable, id)) }
            }
            n.eachChild { walk(it, depth + 1, clickable) }
        }

        walk(root, 0, false)
        return out
    }

    /** Gathers visible text. With [topOnly], only nodes in the top 30% of the screen (page titles). */
    private fun collect(root: AccessibilityNodeInfo, topOnly: Boolean): List<String> {
        val out = ArrayList<String>()
        val limit = (resources.displayMetrics.heightPixels * 0.30).toInt()
        val r = Rect()
        var count = 0

        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (count++ > 700 || depth > 25) return
            val a = n.text?.toString()
            val b = n.contentDescription?.toString()
            if (!a.isNullOrBlank() || !b.isNullOrBlank()) {
                var visible = true
                if (topOnly) {
                    n.getBoundsInScreen(r)
                    visible = r.bottom in 1..limit
                }
                if (visible) {
                    if (!a.isNullOrBlank()) out.add(a)
                    if (!b.isNullOrBlank()) out.add(b)
                }
            }
            n.eachChild { walk(it, depth + 1) }
        }

        walk(root, 0)
        return out
    }
}
