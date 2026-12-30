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
 * «قصّ الصورة» — the rep photographs (or picks) a printed sheet and here he
 * sets the box himself: the four sides and the four corners can each be
 * dragged, and the inside moves the whole box. Only what is inside the box is
 * kept.
 *
 * The box is what makes the reading work: put it round the one customer line
 * (the header row above it is useful) and the reader gets a small, straight
 * picture with one row of cells instead of a whole page of tiny text.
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

    private Bitmap source;
    private CropView cropView;
    private File photoDir;
    private boolean saving;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        w.setStatusBarColor(Color.parseColor("#0E1417"));
        w.setNavigationBarColor(Color.parseColor("#0E1417"));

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
        root.setBackgroundColor(Color.parseColor("#0E1417"));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setBackgroundColor(Color.parseColor("#0E1417"));
        head.setPadding(dp(18), dp(14), dp(18), dp(10));
        TextView title = new TextView(this);
        title.setText("قصّ الصورة");
        title.setTextSize(19);
        title.setTextColor(Color.parseColor("#FFFFFF"));
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        TextView hint = new TextView(this);
        hint.setText("اسحب أي ضلع أو ركن عشان تظبط المربع على سطر العميل بالظبط، واسحب من النص عشان تنقله. اللي جوه المربع بس هو اللي هيتحفظ.");
        hint.setTextSize(13);
        hint.setTextColor(Color.parseColor("#9FB0BC"));
        hint.setPadding(0, dp(6), 0, 0);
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
        foot.setBackgroundColor(Color.parseColor("#0E1417"));

        Button cancel = new Button(this);
        cancel.setText("إلغاء");
        cancel.setAllCaps(false);
        cancel.setTextSize(15);
        cancel.setTextColor(Color.parseColor("#D5DEE4"));
        cancel.setBackgroundColor(Color.parseColor("#1B242B"));
        cancel.setOnClickListener(v -> {
            setResult(RESULT_CANCELED);
            finish();
        });

        Button all = new Button(this);
        all.setText("الكل");
        all.setAllCaps(false);
        all.setTextSize(15);
        all.setTextColor(Color.parseColor("#D5DEE4"));
        all.setBackgroundColor(Color.parseColor("#1B242B"));
        all.setOnClickListener(v -> {
            cropView.selectAll();
            cropView.invalidate();
        });

        Button save = new Button(this);
        save.setText("حفظ الصورة");
        save.setAllCaps(false);
        save.setTextSize(16);
        save.setTextColor(Color.WHITE);
        save.setBackgroundColor(Color.parseColor("#0F7B5A"));
        save.setOnClickListener(v -> cropAndSave());

        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0.26f);
        l1.setMarginEnd(dp(6));
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0.26f);
        l2.setMarginEnd(dp(6));
        LinearLayout.LayoutParams l3 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0.48f);
        foot.addView(cancel, l1);
        foot.addView(all, l2);
        foot.addView(save, l3);
        root.addView(foot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
    }

    private void cropAndSave() {
        if (saving) return;
        saving = true;
        final Rect r = cropView.rectInImage();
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
     * The picture with one box on it. Each side and each corner can be dragged
     * on its own, and dragging the inside moves the whole box.
     */
    private static class CropView extends View {

        private static final int NONE = 0, MOVE = 1;
        private static final int LEFT = 2, TOP = 3, RIGHT = 4, BOTTOM = 5;
        private static final int TL = 6, TR = 7, BL = 8, BR = 9;

        private final Bitmap bmp;
        private final RectF dst = new RectF();
        private final RectF box = new RectF();
        private final Paint dim = new Paint();
        private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint handle = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint handleDot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint backdrop = new Paint();
        private final Paint thirds = new Paint(Paint.ANTI_ALIAS_FLAG);

        private float touchRadius;
        private float minSize;
        private int active = NONE;
        private float downX, downY;
        private final RectF startBox = new RectF();
        private boolean placed;

        CropView(android.content.Context c, Bitmap bmp) {
            super(c);
            this.bmp = bmp;
            float d = getResources().getDisplayMetrics().density;
            touchRadius = d * 30f;
            minSize = d * 48f;
            setBackgroundColor(Color.parseColor("#0E1417"));
            dim.setColor(0xAA000000);
            border.setColor(Color.WHITE);
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(d * 1.6f);
            handle.setColor(Color.parseColor("#0F7B5A"));
            handle.setStyle(Paint.Style.FILL);
            handleDot.setColor(Color.WHITE);
            handleDot.setStyle(Paint.Style.FILL);
            backdrop.setColor(Color.parseColor("#0E1417"));
            thirds.setColor(0x40FFFFFF);
            thirds.setStyle(Paint.Style.STROKE);
            thirds.setStrokeWidth(d);
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            float scale = Math.min((float) w / bmp.getWidth(), (float) h / bmp.getHeight());
            float dw = bmp.getWidth() * scale, dh = bmp.getHeight() * scale;
            dst.set((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f);
            if (!placed) {
                // start with most of the picture selected: the rep then pulls
                // the box onto his line instead of building it from nothing
                float ix = dw * 0.06f, iy = dh * 0.10f;
                box.set(dst.left + ix, dst.top + iy, dst.right - ix, dst.bottom - iy);
                placed = true;
            }
            clampBox();
        }

        void selectAll() {
            box.set(dst);
        }

        private void clampBox() {
            if (box.left < dst.left) box.left = dst.left;
            if (box.top < dst.top) box.top = dst.top;
            if (box.right > dst.right) box.right = dst.right;
            if (box.bottom > dst.bottom) box.bottom = dst.bottom;
            if (box.right - box.left < minSize) box.right = box.left + minSize;
            if (box.bottom - box.top < minSize) box.bottom = box.top + minSize;
            if (box.right > dst.right) box.right = dst.right;
            if (box.bottom > dst.bottom) box.bottom = dst.bottom;
            if (box.left > box.right - minSize) box.left = box.right - minSize;
            if (box.top > box.bottom - minSize) box.top = box.bottom - minSize;
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawRect(0, 0, getWidth(), getHeight(), backdrop);
            c.drawBitmap(bmp, null, dst, null);

            // dim everything outside the box
            c.drawRect(0, 0, getWidth(), box.top, dim);
            c.drawRect(0, box.bottom, getWidth(), getHeight(), dim);
            c.drawRect(0, box.top, box.left, box.bottom, dim);
            c.drawRect(box.right, box.top, getWidth(), box.bottom, dim);

            // rule of thirds inside the box, so it is easy to line up
            float tw = box.width() / 3f, th = box.height() / 3f;
            for (int i = 1; i <= 2; i++) {
                c.drawLine(box.left + tw * i, box.top, box.left + tw * i, box.bottom, thirds);
                c.drawLine(box.left, box.top + th * i, box.right, box.top + th * i, thirds);
            }

            c.drawRect(box, border);

            float r = getResources().getDisplayMetrics().density * 13f;
            float rr = r * 0.42f;
            float[] xs = {box.left, (box.left + box.right) / 2f, box.right};
            float[] ys = {box.top, (box.top + box.bottom) / 2f, box.bottom};
            // corners
            for (int xi = 0; xi < 3; xi += 2) {
                for (int yi = 0; yi < 3; yi += 2) {
                    c.drawCircle(xs[xi], ys[yi], r, handle);
                    c.drawCircle(xs[xi], ys[yi], rr, handleDot);
                }
            }
            // edge grips
            c.drawCircle(xs[1], ys[0], r * 0.82f, handle);
            c.drawCircle(xs[1], ys[2], r * 0.82f, handle);
            c.drawCircle(xs[0], ys[1], r * 0.82f, handle);
            c.drawCircle(xs[2], ys[1], r * 0.82f, handle);
        }

        private int hitTest(float x, float y) {
            float r = touchRadius;
            boolean nearLeft = Math.abs(x - box.left) <= r;
            boolean nearRight = Math.abs(x - box.right) <= r;
            boolean nearTop = Math.abs(y - box.top) <= r;
            boolean nearBottom = Math.abs(y - box.bottom) <= r;
            boolean inX = x >= box.left - r && x <= box.right + r;
            boolean inY = y >= box.top - r && y <= box.bottom + r;
            if (nearLeft && nearTop) return TL;
            if (nearRight && nearTop) return TR;
            if (nearLeft && nearBottom) return BL;
            if (nearRight && nearBottom) return BR;
            if (nearLeft && inY) return LEFT;
            if (nearRight && inY) return RIGHT;
            if (nearTop && inX) return TOP;
            if (nearBottom && inX) return BOTTOM;
            if (box.contains(x, y)) return MOVE;
            return NONE;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    downX = e.getX();
                    downY = e.getY();
                    active = hitTest(downX, downY);
                    startBox.set(box);
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getX() - downX;
                    float dy = e.getY() - downY;
                    switch (active) {
                        case MOVE: {
                            box.set(startBox);
                            box.offset(dx, dy);
                            if (box.left < dst.left) box.offset(dst.left - box.left, 0);
                            if (box.right > dst.right) box.offset(dst.right - box.right, 0);
                            if (box.top < dst.top) box.offset(0, dst.top - box.top);
                            if (box.bottom > dst.bottom) box.offset(0, dst.bottom - box.bottom);
                            break;
                        }
                        case LEFT:
                            box.left = Math.min(startBox.left + dx, box.right - minSize);
                            break;
                        case RIGHT:
                            box.right = Math.max(startBox.right + dx, box.left + minSize);
                            break;
                        case TOP:
                            box.top = Math.min(startBox.top + dy, box.bottom - minSize);
                            break;
                        case BOTTOM:
                            box.bottom = Math.max(startBox.bottom + dy, box.top + minSize);
                            break;
                        case TL:
                            box.left = Math.min(startBox.left + dx, box.right - minSize);
                            box.top = Math.min(startBox.top + dy, box.bottom - minSize);
                            break;
                        case TR:
                            box.right = Math.max(startBox.right + dx, box.left + minSize);
                            box.top = Math.min(startBox.top + dy, box.bottom - minSize);
                            break;
                        case BL:
                            box.left = Math.min(startBox.left + dx, box.right - minSize);
                            box.bottom = Math.max(startBox.bottom + dy, box.top + minSize);
                            break;
                        case BR:
                            box.right = Math.max(startBox.right + dx, box.left + minSize);
                            box.bottom = Math.max(startBox.bottom + dy, box.top + minSize);
                            break;
                        default:
                            return true;
                    }
                    clampBox();
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    active = NONE;
                    return true;
                default:
                    return true;
            }
        }

        /** The box, in the bitmap's own pixels. */
        Rect rectInImage() {
            float scale = dst.width() / bmp.getWidth();
            int left = Math.round((box.left - dst.left) / scale);
            int top = Math.round((box.top - dst.top) / scale);
            int right = Math.round((box.right - dst.left) / scale);
            int bottom = Math.round((box.bottom - dst.top) / scale);
            if (left < 0) left = 0;
            if (top < 0) top = 0;
            if (right > bmp.getWidth()) right = bmp.getWidth();
            if (bottom > bmp.getHeight()) bottom = bmp.getHeight();
            if (right - left < 1) right = Math.min(bmp.getWidth(), left + 1);
            if (bottom - top < 1) bottom = Math.min(bmp.getHeight(), top + 1);
            return new Rect(left, top, right, bottom);
        }
    }
}
