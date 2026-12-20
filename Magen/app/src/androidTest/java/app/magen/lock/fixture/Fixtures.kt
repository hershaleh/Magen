package app.magen.lock.fixture

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import app.magen.lock.test.R
import java.util.concurrent.atomic.AtomicInteger

/** What the fixture screens report back to the test. */
object FixtureState {
    val targetClicks = AtomicInteger()
    val otherClicks = AtomicInteger()
    @Volatile var fixture: FixtureActivity? = null
    @Volatile var homeResumed = false
    @Volatile var fixtureResumed = false
    fun reset() { targetClicks.set(0); otherClicks.set(0) }
}

/** The screen under test: a title, a list area, a 70dp "target" button and an unrelated button, all with known ids. */
class FixtureActivity : Activity() {
    lateinit var target: View
    lateinit var other: Button
    private lateinit var root: FrameLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(this)
        root.addView(TextView(this).apply { id = R.id.fixture_title; text = "Fixture screen" },
            FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { topMargin = dp(60); leftMargin = dp(16) })
        root.addView(FrameLayout(this).apply { id = R.id.fixture_list },
            FrameLayout.LayoutParams(dp(80), dp(80), Gravity.TOP or Gravity.END).apply { topMargin = dp(120); rightMargin = dp(16) })
        target = Button(this).apply {
            id = R.id.target_button; text = "T"
            setOnClickListener { FixtureState.targetClicks.incrementAndGet() }
        }
        // Bottom-end: its position changes when the screen rotates, so alignment after rotation is a real test.
        root.addView(target, FrameLayout.LayoutParams(dp(70), dp(70), Gravity.BOTTOM or Gravity.END).apply { bottomMargin = dp(160); rightMargin = dp(24) })
        other = Button(this).apply {
            id = R.id.other_button; text = "Other"
            setOnClickListener { FixtureState.otherClicks.incrementAndGet() }
        }
        root.addView(other, FrameLayout.LayoutParams(dp(120), dp(56), Gravity.BOTTOM or Gravity.START).apply { bottomMargin = dp(160); leftMargin = dp(24) })
        setContentView(root)
    }

    override fun onResume() { super.onResume(); FixtureState.fixture = this; FixtureState.fixtureResumed = true }
    override fun onPause() { super.onPause(); FixtureState.fixtureResumed = false }
    override fun onDestroy() { if (FixtureState.fixture === this) FixtureState.fixture = null; super.onDestroy() }

    /** Same id, different kind of view: the signature must stop matching it with certainty. */
    fun swapTargetForAnImage() {
        val lp = target.layoutParams
        root.removeView(target)
        target = ImageView(this).apply {
            id = R.id.target_button; isClickable = true
            setOnClickListener { FixtureState.targetClicks.incrementAndGet() }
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
        root.addView(Button(this).apply {
            text = "Open fixture"
            setOnClickListener { startActivity(Intent(this@HomeFixtureActivity, FixtureActivity::class.java)) }
        }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = 300 })
        setContentView(root)
    }

    override fun onResume() { super.onResume(); FixtureState.homeResumed = true }
    override fun onPause() { super.onPause(); FixtureState.homeResumed = false }
}
