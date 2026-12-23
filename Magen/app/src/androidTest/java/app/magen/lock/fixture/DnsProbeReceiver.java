package app.magen.lock.fixture;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Resolves a host name from inside the TEST app's process, a different app from Magen, so the lookup goes through
 * Magen's VPN tunnel exactly as any other app's would (Magen itself is excluded from the tunnel). The answer is
 * reported back to the test: "ok:ADDRESS" when the name resolved, "unknown" when it did not.
 */
public class DnsProbeReceiver extends BroadcastReceiver {
    public static final String ACTION = "app.magen.lock.test.PROBE";

    @Override
    public void onReceive(final Context ctx, Intent intent) {
        final String host = intent.getStringExtra("host");
        final String key = intent.getStringExtra("key");
        final PendingResult pr = goAsync();
        new Thread(() -> {
            String result;
            try {
                InetAddress[] all = InetAddress.getAllByName(host);
                result = "ok:" + all[0].getHostAddress();
            } catch (UnknownHostException e) {
                result = "unknown";
            } catch (Throwable t) {
                result = "error:" + t.getClass().getSimpleName();
            }
            Bus.report(ctx, new Intent().putExtra("kind", "dns").putExtra("key", key).putExtra("result", result));
            pr.finish();
        }, "dns-probe").start();
    }
}
