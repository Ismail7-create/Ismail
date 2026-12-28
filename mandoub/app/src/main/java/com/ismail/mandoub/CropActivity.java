package com.ismail.mandoub;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

/**
 * «قصّ السطر» — the rep photographs (or picks) a printed sheet, and here he
 * drags one horizontal band onto the line he wants. Only that band is kept:
 * one customer line, not the whole page.
 *
 * Everything is drawn by hand so the app needs no extra library and, more
 * importantly, no camera or storage permission: the picture already exists in
 * this app's hands when this screen opens.
 */
public class CropActivity extends Activity {

    static final String EXTRA_URI = "uri";
    static final String EXTRA_NAME = "name";

    private static final int MAX_SIDE = 1600;
    private static final int JPEG_QUALITY = 80;
    /** The band takes about a fifth of the picture's height. */
    private static final float BAND_FRACTION = 0.20f;

    private Bitmap source;
    private CropView cropView;
    private File photoDir;
    private boolean saving;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        w.setStatusBarColor(Color.parseColor("#F3F6F8"));
        w.setNavigationBarColor(Color.parseColor("#FFFFFF"));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }

        photoDir = new File(getFilesDir(), "photos");
        if (!photoDir.isDirectory()) photoDir.mkdirs();

        Uri uri = getIntent().getData();
        if (uri == null && getIntent().getStringExtra(EXTRA_URI) != null) {
            uri = Uri.parse(getIntent().getStringExtra(EXTRA_URI));
        }
        try {
            if (uri != null) source = PhotoStore.load(getContentResolver(), uri, 2600);
        } catch (Throwable t) {
            source = null;
        }
        if (source == null) {
            Toast.makeText(this, "مش عرفت أفتح الصورة", Toast.LENGTH_LONG).show();
            setResult(RESULT_CANCELED);
            finish();
            return;
        }

        buildUi();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#F3F6F8"));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(18), dp(14), dp(18), dp(10));
        TextView title = new TextView(this);
        title.setText("قصّ السطر");
        title.setTextSize(19);
        title.setTextColor(Color.parseColor("#101A22"));
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        TextView hint = new TextView(this);
        hint.setText("حرّك الشريط على سطر العميل اللي عايزه (رقم البوليصة والاسم والعنوان)، والباقي بيتشال.");
        hint.setTextSize(13);
        hint.setTextColor(Color.parseColor("#75858F"));
        hint.setPadding(0, dp(4), 0, 0);
        head.addView(title);
        head.addView(hint);
        root.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout stage = new FrameLayout(this);
        cropView = new CropView(this, source);
        stage.addView(cropView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(stage, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setPadding(dp(14), dp(10), dp(14), dp(16));
        foot.setBackgroundColor(Color.parseColor("#F3F6F8"));

        Button cancel = new Button(this);
        cancel.setText("إلغاء");
        cancel.setAllCaps(false);
        cancel.setTextSize(15);
        cancel.setTextColor(Color.parseColor("#3C4B57"));
        cancel.setBackgroundColor(Color.parseColor("#FFFFFF"));
        cancel.setOnClickListener(v -> {
            setResult(RESULT_CANCELED);
            finish();
        });

        Button save = new Button(this);
        save.setText("حفظ الصورة");
        save.setAllCaps(false);
        save.setTextSize(16);
        save.setTextColor(Color.WHITE);
        save.setBackgroundColor(Color.parseColor("#0F7B5A"));
        save.setOnClickListener(v -> cropAndSave());

        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0.42f);
        lp1.setMarginEnd(dp(8));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0.58f);
        foot.addView(cancel, lp1);
        foot.addView(save, lp2);
        root.addView(foot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
    }

    private void cropAndSave() {
        if (saving) return;
        saving = true;
        final Rect r = cropView.bandInImage();
        new Thread(() -> {
            String name = null;
            try {
                Bitmap cut = Bitmap.createBitmap(source, r.left, r.top, r.width(), r.height());
                name = PhotoStore.saveJpeg(cut, photoDir, MAX_SIDE, JPEG_QUALITY);
                if (cut != source) cut.recycle();
            } catch (Throwable t) {
                name = null;
            }
            final String fName = name;
            runOnUiThread(() -> {
                if (fName == null) {
                    saving = false;
                    Toast.makeText(this, "مش عرفت أحفظ الصورة", Toast.LENGTH_LONG).show();
                    return;
                }
                Intent out = new Intent();
                out.putExtra(EXTRA_NAME, fName);
                setResult(RESULT_OK, out);
                finish();
            });
        }).start();
    }

    /**
     * The picture, dimmed everywhere except one horizontal band the rep drags
     * up and down. The band is what gets kept.
     */
    private static class CropView extends View {

        private final Bitmap bmp;
        private final Paint dim = new Paint();
        private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint grip = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint backdrop = new Paint();
        private final RectF dst = new RectF();
        private float bandTop;
        private float bandH;
        private boolean placed;
        private float lastY;

        CropView(android.content.Context c, Bitmap bmp) {
            super(c);
            this.bmp = bmp;
            setBackgroundColor(Color.parseColor("#0E1417"));
            dim.setColor(0xB3000000);
            border.setColor(Color.WHITE);
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(getResources().getDisplayMetrics().density * 2f);
            grip.setColor(Color.parseColor("#0F7B5A"));
            backdrop.setColor(Color.parseColor("#0E1417"));
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            float scale = Math.min((float) w / bmp.getWidth(), (float) h / bmp.getHeight());
            float dw = bmp.getWidth() * scale, dh = bmp.getHeight() * scale;
            dst.set((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f);
            bandH = Math.max(dh * BAND_FRACTION, getResources().getDisplayMetrics().density * 54f);
            if (bandH > dh) bandH = dh;
            if (!placed) {
                bandTop = dst.top + (dh - bandH) / 2f;
                placed = true;
            }
            clamp();
        }

        private void clamp() {
            float min = dst.top, max = dst.bottom - bandH;
            if (bandTop < min) bandTop = min;
            if (bandTop > max) bandTop = max;
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawRect(0, 0, getWidth(), getHeight(), backdrop);
            c.drawBitmap(bmp, null, dst, null);
            // everything outside the band, dimmed
            c.drawRect(0, 0, getWidth(), bandTop, dim);
            c.drawRect(0, bandTop + bandH, getWidth(), getHeight(), dim);
            c.drawRect(dst.left, bandTop, dst.right, bandTop + bandH, border);
            // a grip on each side so it reads as something you can move
            float gh = Math.min(bandH * 0.5f, getResources().getDisplayMetrics().density * 26f);
            float gw = getResources().getDisplayMetrics().density * 3f;
            c.drawRect(dst.left + gw, bandTop + bandH / 2f - gh / 2f,
                    dst.left + gw * 3, bandTop + bandH / 2f + gh / 2f, grip);
            c.drawRect(dst.right - gw * 3, bandTop + bandH / 2f - gh / 2f,
                    dst.right - gw, bandTop + bandH / 2f + gh / 2f, grip);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastY = e.getY();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    bandTop += e.getY() - lastY;
                    lastY = e.getY();
                    clamp();
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }

        /** The band, in the bitmap's own pixels. */
        Rect bandInImage() {
            float scale = dst.width() / bmp.getWidth();
            int top = Math.round((bandTop - dst.top) / scale);
            int height = Math.round(bandH / scale);
            if (top < 0) top = 0;
            if (height < 1) height = 1;
            if (top + height > bmp.getHeight()) height = bmp.getHeight() - top;
            if (height < 1) {
                top = Math.max(0, bmp.getHeight() - 1);
                height = 1;
            }
            return new Rect(0, top, bmp.getWidth(), top + height);
        }
    }
}
