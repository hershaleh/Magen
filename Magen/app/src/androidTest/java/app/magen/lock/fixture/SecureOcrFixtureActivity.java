package app.magen.lock.fixture;

import android.view.WindowManager;

/** The same screen in a protected window (FLAG_SECURE): Android does not let it be captured. */
public class SecureOcrFixtureActivity extends OcrFixtureActivity {
    @Override protected void beforeContent() {
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
    }
}
