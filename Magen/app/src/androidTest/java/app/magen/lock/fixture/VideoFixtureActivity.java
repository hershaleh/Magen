package app.magen.lock.fixture;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.VideoView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

import app.magen.lock.test.R;

/**
 * A real video (H.264, looping) with captions burned into the frames, played in a VideoView, under a titled screen with
 * a button (the stable structure a rule can anchor to). The captions are in the pictures only, never in the
 * accessibility tree. The clip comes from the "clip" extra (cap_steady, cap_none, cap_flash, cap_alt); "paused" starts
 * it frozen on a frame. Commands: pause, resume, clip:NAME.
 */
public class VideoFixtureActivity extends Activity {
    private VideoView video;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean wantPaused;

    private final BroadcastReceiver commands = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String cmd = i.getStringExtra("cmd");
            if (cmd == null) return;
            if (cmd.equals("pause")) video.pause();
            else if (cmd.equals("resume")) video.start();
            else if (cmd.startsWith("clip:")) play(cmd.substring(5), false);
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        TextView title = new TextView(this);
        title.setId(R.id.video_title); title.setText("Video screen"); title.setTextColor(Color.WHITE); title.setTextSize(20f);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));
        video = new VideoView(this);
        video.setId(R.id.video_view);
        root.addView(video, new LinearLayout.LayoutParams(-1, 0, 1f));
        Button b = new Button(this);
        b.setId(R.id.video_button); b.setText("Go");
        root.addView(b, new LinearLayout.LayoutParams(-2, -2));
        setContentView(root);
        Bus.register(this, Bus.COMMAND, commands);
        String clip = getIntent().getStringExtra("clip");
        play(clip == null ? "cap_none" : clip, getIntent().getBooleanExtra("paused", false));
    }

    private void play(String name, boolean paused) {
        try {
            File f = new File(getCacheDir(), name + ".mp4");
            if (!f.exists()) {
                try (InputStream in = getAssets().open(name + ".mp4"); OutputStream out = new FileOutputStream(f)) {
                    byte[] buf = new byte[16384]; int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
            }
            wantPaused = paused;
            video.setOnPreparedListener(mp -> {
                mp.setLooping(true);
                mp.setVolume(0f, 0f);
                video.start();
                if (wantPaused) handler.postDelayed(() -> video.pause(), 700);
            });
            video.setVideoPath(f.getAbsolutePath());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        Bus.report(this, new Intent().putExtra("kind", "ocr").putExtra("resumed", true).putExtra("cls", getClass().getSimpleName()));
    }

    @Override protected void onPause() {
        super.onPause();
        Bus.report(this, new Intent().putExtra("kind", "ocr").putExtra("resumed", false).putExtra("cls", getClass().getSimpleName()));
    }

    @Override protected void onDestroy() {
        try { unregisterReceiver(commands); } catch (RuntimeException ignored) { }
        super.onDestroy();
    }
}
