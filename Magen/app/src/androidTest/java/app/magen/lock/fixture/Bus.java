package app.magen.lock.fixture;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

/**
 * The fixture screens run in the test app's own process (a different app than Magen), so they cannot share memory
 * with the test. They talk to it with broadcasts: reports go to Magen's process (where the test runs), commands come back.
 * Plain Java on purpose: the test APK does not carry the Kotlin runtime (it is shared with the app under test), and
 * the fixture process only has what is in the test APK.
 */
public final class Bus {
    private Bus() {}

    public static final String REPORT = "app.magen.lock.test.REPORT";
    public static final String COMMAND = "app.magen.lock.test.COMMAND";
    public static final String MAGEN = "app.magen.lock";
    public static final String TEST = "app.magen.lock.test";

    public static void report(Context ctx, Intent i) {
        ctx.sendBroadcast(i.setAction(REPORT).setPackage(MAGEN));
    }

    public static void click(Context ctx, String which) {
        report(ctx, new Intent().putExtra("kind", "click").putExtra("which", which));
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    public static void register(Context ctx, String action, BroadcastReceiver r) {
        IntentFilter f = new IntentFilter(action);
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
        else ctx.registerReceiver(r, f);
    }
}
