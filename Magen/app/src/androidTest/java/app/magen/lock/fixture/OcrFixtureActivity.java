package app.magen.lock.fixture;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import app.magen.lock.test.R;

/**
 * A screen with a stable structure (a titled screen with a button, both with view ids) and a phrase that is only
 * painted: a custom View draws it, so the accessibility tree never contains it. That is exactly the case OCR is for.
 * The phrase comes from the "hex" extra (UTF-8 bytes in hex) of the intent.
 */
public class OcrFixtureActivity extends Activity {
    /** Draws the phrase large, black on white, in the middle. Exposes nothing to accessibility. */
    static final class PaintedText extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private String text = "";

        PaintedText(Context c) {
            super(c);
            paint.setColor(Color.BLACK);
            paint.setTextSize(120f);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextAlign(Paint.Align.CENTER);
        }

        void setPhrase(String t) { text = t; invalidate(); }

        @Override protected void onDraw(Canvas canvas) {
            canvas.drawColor(Color.WHITE);
            canvas.drawText(text, getWidth() / 2f, getHeight() / 2f, paint);
        }
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        beforeContent();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        TextView title = new TextView(this);
        title.setId(R.id.ocr_title); title.setText("OCR screen"); title.setTextSize(20f);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));
        PaintedText canvas = new PaintedText(this);
        canvas.setId(R.id.ocr_canvas);
        canvas.setPhrase(phraseFromIntent());
        root.addView(canvas, new LinearLayout.LayoutParams(-1, 0, 1f));
        Button b = new Button(this);
        b.setId(R.id.ocr_button); b.setText("Go");
        root.addView(b, new LinearLayout.LayoutParams(-2, -2));
        setContentView(root);
    }

    private String phraseFromIntent() {
        String hex = getIntent().getStringExtra("hex");
        if (hex == null || hex.length() % 2 != 0) return "";
        byte[] b = new byte[hex.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        return new String(b, java.nio.charset.StandardCharsets.UTF_8);
    }

    /** For the protected variant. */
    protected void beforeContent() { }

    @Override protected void onResume() {
        super.onResume();
        Bus.report(this, new android.content.Intent().putExtra("kind", "ocr").putExtra("resumed", true).putExtra("cls", getClass().getSimpleName()));
    }

    @Override protected void onPause() {
        super.onPause();
        Bus.report(this, new android.content.Intent().putExtra("kind", "ocr").putExtra("resumed", false).putExtra("cls", getClass().getSimpleName()));
    }
}
