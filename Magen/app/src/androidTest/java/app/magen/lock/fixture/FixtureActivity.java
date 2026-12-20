package app.magen.lock.fixture;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import app.magen.lock.test.R;

/** The screen under test: a title, a list area, a 70dp "target" button and an unrelated button, all with known ids. */
public class FixtureActivity extends Activity {
    private View target;
    private Button other;
    private FrameLayout root;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean resumed = false;

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private final BroadcastReceiver commands = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String cmd = i.getStringExtra("cmd");
            if (cmd == null) return;
            switch (cmd) {
                case "gone": target.setVisibility(View.GONE); break;
                case "swap": swapTargetForAnImage(); break;
                case "landscape": setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE); break;
                case "portrait": setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT); break;
                case "unspecified": setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED); break;
                default:
                    if (cmd.startsWith("ty:")) target.setTranslationY(Float.parseFloat(cmd.substring(3)));
            }
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        root = new FrameLayout(this);
        TextView title = new TextView(this);
        title.setId(R.id.fixture_title); title.setText("Fixture screen");
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        tl.topMargin = dp(60); tl.leftMargin = dp(16);
        root.addView(title, tl);

        FrameLayout list = new FrameLayout(this);
        list.setId(R.id.fixture_list);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(dp(80), dp(80), Gravity.TOP | Gravity.END);
        ll.topMargin = dp(120); ll.rightMargin = dp(16);
        root.addView(list, ll);

        Button t = new Button(this);
        t.setId(R.id.target_button); t.setText("T");
        t.setOnClickListener(v -> Bus.click(this, "target"));
        target = t;
        // Bottom-end: its position changes when the screen rotates, so alignment after rotation is a real test.
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(dp(70), dp(70), Gravity.BOTTOM | Gravity.END);
        bl.bottomMargin = dp(160); bl.rightMargin = dp(24);
        root.addView(target, bl);

        other = new Button(this);
        other.setId(R.id.other_button); other.setText("Other");
        other.setOnClickListener(v -> Bus.click(this, "other"));
        FrameLayout.LayoutParams ol = new FrameLayout.LayoutParams(dp(120), dp(56), Gravity.BOTTOM | Gravity.START);
        ol.bottomMargin = dp(160); ol.leftMargin = dp(24);
        root.addView(other, ol);

        setContentView(root);
        Bus.register(this, Bus.COMMAND, commands);
    }

    private int[] screenRect(View v) {
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        return new int[] {loc[0], loc[1], loc[0] + v.getWidth(), loc[1] + v.getHeight()};
    }

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            Bus.report(FixtureActivity.this, new Intent().putExtra("kind", "fixture").putExtra("resumed", true)
                    .putExtra("target", screenRect(target)).putExtra("other", screenRect(other)));
            handler.postDelayed(this, 150);
        }
    };

    @Override protected void onResume() { super.onResume(); resumed = true; ticker.run(); }

    @Override protected void onPause() {
        super.onPause(); resumed = false;
        Bus.report(this, new Intent().putExtra("kind", "fixture").putExtra("resumed", false));
    }

    @Override protected void onDestroy() {
        try { unregisterReceiver(commands); } catch (RuntimeException ignored) { }
        super.onDestroy();
    }

    /** Same id, different kind of view: the signature must stop matching it with certainty. */
    private void swapTargetForAnImage() {
        android.view.ViewGroup.LayoutParams lp = target.getLayoutParams();
        root.removeView(target);
        ImageView img = new ImageView(this);
        img.setId(R.id.target_button); img.setClickable(true);
        img.setOnClickListener(v -> Bus.click(this, "target"));
        target = img;
        root.addView(target, lp);
    }
}
