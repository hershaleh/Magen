package app.magen.lock.fixture

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.content.pm.ActivityInfo
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import app.magen.lock.test.R

/**
 * The fixture screens run in the test app's own process (a different app than Magen), so they cannot share memory with
 * the test. They talk to it with broadcasts: reports go to Magen's process (where the test runs), commands come back.
 */
object Bus {
    const val REPORT = "app.magen.lock.test.REPORT"
    const val COMMAND = "app.magen.lock.test.COMMAND"
    const val MAGEN = "app.magen.lock"
    const val TEST = "app.magen.lock.test"

    fun report(ctx: Context, fill: Intent.() -> Unit) = ctx.sendBroadcast(Intent(REPORT).setPackage(MAGEN).apply(fill))

    fun register(ctx: Context, action: String, r: BroadcastReceiver) {
        val f = IntentFilter(action)
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, f, Context.RECEIVER_EXPORTED) else ctx.registerReceiver(r, f)
    }
}

/** The screen under test: a title, a list area, a 70dp "target" button and an unrelated button, all with known ids. */
class FixtureActivity : Activity() {
    lateinit var target: View
    lateinit var other: Button
    private lateinit var root: FrameLayout
    private val handler = Handler(Looper.getMainLooper())
    private var resumed = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private val commands = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (val cmd = i.getStringExtra("cmd")) {
                "gone" -> target.visibility = View.GONE
                "swap" -> swapTargetForAnImage()
                "landscape" -> requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                "portrait" -> requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                "unspecified" -> requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                else -> if (cmd?.startsWith("ty:") == true) target.translationY = cmd.substring(3).toFloat()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(this)
        root.addView(TextView(this).apply { id = R.id.fixture_title; text = "Fixture screen" },
            FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { topMargin = dp(60); leftMargin = dp(16) })
        root.addView(FrameLayout(this).apply { id = R.id.fixture_list },
            FrameLayout.LayoutParams(dp(80), dp(80), Gravity.TOP or Gravity.END).apply { topMargin = dp(120); rightMargin = dp(16) })
        target = Button(this).apply {
            id = R.id.target_button; text = "T"
            setOnClickListener { Bus.report(this@FixtureActivity) { putExtra("kind", "click"); putExtra("which", "target") } }
        }
        // Bottom-end: its position changes when the screen rotates, so alignment after rotation is a real test.
        root.addView(target, FrameLayout.LayoutParams(dp(70), dp(70), Gravity.BOTTOM or Gravity.END).apply { bottomMargin = dp(160); rightMargin = dp(24) })
        other = Button(this).apply {
            id = R.id.other_button; text = "Other"
            setOnClickListener { Bus.report(this@FixtureActivity) { putExtra("kind", "click"); putExtra("which", "other") } }
        }
        root.addView(other, FrameLayout.LayoutParams(dp(120), dp(56), Gravity.BOTTOM or Gravity.START).apply { bottomMargin = dp(160); leftMargin = dp(24) })
        setContentView(root)
        Bus.register(this, Bus.COMMAND, commands)
    }

    private fun screenRect(v: View): IntArray {
        val loc = IntArray(2); v.getLocationOnScreen(loc)
        return intArrayOf(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (!resumed) return
            Bus.report(this@FixtureActivity) {
                putExtra("kind", "fixture"); putExtra("resumed", true)
                putExtra("target", screenRect(target)); putExtra("other", screenRect(other))
                putExtra("targetVisible", target.visibility == View.VISIBLE)
            }
            handler.postDelayed(this, 150)
        }
    }

    override fun onResume() { super.onResume(); resumed = true; ticker.run() }
    override fun onPause() {
        super.onPause(); resumed = false
        Bus.report(this) { putExtra("kind", "fixture"); putExtra("resumed", false) }
    }
    override fun onDestroy() { runCatching { unregisterReceiver(commands) }; super.onDestroy() }

    /** Same id, different kind of view: the signature must stop matching it with certainty. */
    private fun swapTargetForAnImage() {
        val lp = target.layoutParams
        root.removeView(target)
        target = ImageView(this).apply {
            id = R.id.target_button; isClickable = true
            setOnClickListener { Bus.report(this@FixtureActivity) { putExtra("kind", "click"); putExtra("which", "target") } }
        }
        root.addView(target, lp)
    }
}

/** A second screen of the same app, sharing none of the fixture's ids. */
class HomeFixtureActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this)
        root.addView(TextView(this).apply { id = R.id.home_title; text = "Home fixture" }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { topMargin = 200; leftMargin = 40 })
        root.addView(FrameLayout(this).apply { id = R.id.home_list }, FrameLayout.LayoutParams(300, 300, Gravity.CENTER))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); Bus.report(this) { putExtra("kind", "home"); putExtra("resumed", true) } }
    override fun onPause() { super.onPause(); Bus.report(this) { putExtra("kind", "home"); putExtra("resumed", false) } }
}
