package app.magen.lock.core

/** Builders for screen-rule tests: a small accessibility tree and its snapshot. */
object Tree {
    const val PKG = "com.example.social"
    const val W = 1080
    const val H = 2000

    fun node(
        index: Int, parent: Int = -1, depth: Int = 1, id: String? = null, cls: String? = "android.widget.TextView",
        text: String = "", desc: String = "", clickable: Boolean = false, visible: Boolean = true,
        l: Int = 0, t: Int = 0, r: Int = 100, b: Int = 100,
    ) = UiNode(index, parent, depth, id, cls, text, desc, clickable, true, visible, l, t, r, b)

    fun snap(
        nodes: List<UiNode>, pkg: String? = PKG, eventPkg: String? = pkg, activity: String? = "com.example.social.ReelsActivity",
        at: Long = 1_000L, eventAt: Long? = null, generation: Long = 0, visual: VisualRead? = null,
        history: List<VisualRead> = emptyList(),
    ) = ScreenSnapshot(pkg, eventPkg, activity, nodes, W, H, at, eventAt, generation, visual, history)

    /** An OCR pass of the reels screen: the given lines, taken at [at] on the same screen as [snap]. */
    fun read(
        vararg lines: Pair<String, Int>, status: OcrStatus = OcrStatus.OK, at: Long = 1_000L, generation: Long = 0,
        activity: String? = "com.example.social.ReelsActivity", pkg: String? = PKG, w: Int = W, h: Int = H,
        fingerprint: Long = 0L,
    ) = VisualRead(status, lines.mapIndexed { i, (t, c) -> OcrLine(t, c, 0, i * 100, W, i * 100 + 90) }, pkg, activity, w, h, at, generation, fingerprint = fingerprint)

    fun visualRule(phrase: String = "ריקוד", minConf: Int = 75, verified: Boolean = true, confirmations: Int = 1) =
        screenRule(verified = verified).withVisual(listOf(VisualAnchor(phrase, minConf, confirmations))).let { if (verified) it.copy(verified = true) else it }

    /** A reels-like screen: a unique pager, a unique share button and a unique title. */
    fun reels(shareText: String = "Share", withShare: Boolean = true): List<UiNode> = buildList {
        add(node(0, depth = 0, id = null, cls = "android.widget.FrameLayout", l = 0, t = 0, r = W, b = H))
        add(node(1, 0, 1, "com.example.social:id/reels_pager", "androidx.viewpager.widget.ViewPager", l = 0, t = 0, r = W, b = H))
        add(node(2, 0, 1, "com.example.social:id/reels_title", "android.widget.TextView", text = "Reels", l = 0, t = 0, r = 300, b = 120))
        if (withShare) add(node(3, 0, 1, "com.example.social:id/share_button", "android.widget.ImageButton", desc = shareText, clickable = true, l = 900, t = 1200, r = 1040, b = 1340))
    }

    fun home(): List<UiNode> = listOf(
        node(0, depth = 0, cls = "android.widget.FrameLayout", l = 0, t = 0, r = W, b = H),
        node(1, 0, 1, "com.example.social:id/feed_list", "androidx.recyclerview.widget.RecyclerView", l = 0, t = 0, r = W, b = H),
        node(2, 0, 1, "com.example.social:id/share_button", "android.widget.ImageButton", desc = "Share", clickable = true, l = 900, t = 600, r = 1040, b = 740),
    )

    val shareTarget = Matcher(viewId = "com.example.social:id/share_button", className = "android.widget.ImageButton")
    val reelsSignature = Signature(
        listOf(Matcher(viewId = "com.example.social:id/reels_pager"), Matcher(viewId = "com.example.social:id/reels_title")),
        "com.example.social.ReelsActivity",
    )

    fun screenRule(enabled: Boolean = true, verified: Boolean = true, fallback: Fallback = Fallback.NONE, pkg: String = PKG) =
        ScreenRule("r1", pkg, RuleKind.SCREEN, "Reels", reelsSignature, null, fallback, enabled, verified)

    fun componentRule(enabled: Boolean = true, verified: Boolean = true, fallback: Fallback = Fallback.NONE) = ScreenRule(
        "c1", PKG, RuleKind.COMPONENT, "Share on reels",
        Signature(listOf(shareTarget, Matcher(viewId = "com.example.social:id/reels_pager")), "com.example.social.ReelsActivity"),
        shareTarget, fallback, enabled, verified,
    )
}
