package app.magen.lock.fixture;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.TextView;

import app.magen.lock.test.R;

/** A second screen of the same app, sharing none of the fixture's ids. */
public class HomeFixtureActivity extends Activity {
    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FrameLayout root = new FrameLayout(this);
        TextView title = new TextView(this);
        title.setId(R.id.home_title); title.setText("Home fixture");
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        tl.topMargin = 200; tl.leftMargin = 40;
        root.addView(title, tl);
        FrameLayout list = new FrameLayout(this);
        list.setId(R.id.home_list);
        root.addView(list, new FrameLayout.LayoutParams(300, 300, Gravity.CENTER));
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        Bus.report(this, new Intent().putExtra("kind", "home").putExtra("resumed", true));
    }

    @Override protected void onPause() {
        super.onPause();
        Bus.report(this, new Intent().putExtra("kind", "home").putExtra("resumed", false));
    }
}
