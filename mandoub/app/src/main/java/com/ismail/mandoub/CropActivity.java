package com.ismail.mandoub;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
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
 * sets the box himself: the four sides and the four corners each drag on their
 * own, the inside moves the whole box, and two fingers zoom and pan the picture
 * so he can get right down onto one line. Only what is inside the box is kept.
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
        head.setPadding(dp(18), dp(14), dp(18), dp(8));
        TextView title = new TextView(this);
        title.setText("قصّ الصورة");
        title.setTextSize(19);
        title.setTextColor(Color.parseColor("#FFFFFF"));
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        TextView hint = new TextView(this);
        hint.setText("اسحب أي ضلع أو ركن عشان تظبط المربع، واسحب من نص المربع تنقله. بصباعين تقدر تزوّم الصورة وتحرّكها براحتك. اللي جوه المربع بس هو اللي هيتحفظ.");
        hint.setTextSize(12.5f);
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
            cropView.resetView();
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
     * The picture with one box on it. Each side and each corner drags on its
     * own, the inside moves the whole box, two fingers zoom and pan the picture,
     * and the box can be made as small as he wants.
     */
    private static class CropView extends View {

        private static final int NONE = 0, MOVE = 1, PAN = 2;
        private static final int LEFT = 3, TOP = 4, RIGHT = 5, BOTTOM = 6;
        private static final int TL = 7, TR = 8, BL = 9, BR = 10;

        private static final float MIN_ZOOM = 1f;
        private static final float MAX_ZOOM = 6f;

        private final Bitmap bmp;
        private final RectF box = new RectF();
        private final Paint dim = new Paint();
        private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bracket = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thirds = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint backdrop = new Paint();

        /** fit-to-screen scale, then the rep's own zoom and pan on top of it */
        private float baseScale = 1f;
        private float zoom = 1f;
        private float tx, ty;
        private float touchRadius;
        private float grip;
        private int active = NONE;
        private float downX, downY;
        private final RectF startBox = new RectF();
        private float startZoom = 1f, startTx, startTy, startDist;
        private float startFocusX, startFocusY;
        private boolean placed;

        CropView(android.content.Context c, Bitmap bmp) {
            super(c);
            this.bmp = bmp;
            float d = getResources().getDisplayMetrics().density;
            touchRadius = d * 24f;
            grip = d * 18f;
            setBackgroundColor(Color.parseColor("#0E1417"));
            dim.setColor(0xA6000000);
            border.setColor(0xCCFFFFFF);
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(d * 1.2f);
            bracket.setColor(Color.WHITE);
            bracket.setStyle(Paint.Style.STROKE);
            bracket.setStrokeWidth(d * 2.4f);
            bracket.setStrokeCap(Paint.Cap.ROUND);
            thirds.setColor(0x33FFFFFF);
            thirds.setStyle(Paint.Style.STROKE);
            thirds.setStrokeWidth(d * 0.8f);
            backdrop.setColor(Color.parseColor("#0E1417"));
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            baseScale = Math.min((float) w / bmp.getWidth(), (float) h / bmp.getHeight());
            if (!placed) {
                resetView();
                // start on one line of the sheet, not the whole page: a plain
                // tap-then-save then reads a single customer line. «الكل» puts
                // the box back on the whole picture.
                RectF img = imageRect();
                float band = img.height() * 0.16f;
                float cy = img.top + img.height() * 0.42f;
                float ix = img.width() * 0.03f;
                box.set(img.left + ix, cy - band / 2f, img.right - ix, cy + band / 2f);
                placed = true;
            }
            clampView();
            clampBox();
        }

        private float scale() {
            return baseScale * zoom;
        }

        private RectF imageRect() {
            float s = scale();
            return new RectF(tx, ty, tx + bmp.getWidth() * s, ty + bmp.getHeight() * s);
        }

        void resetView() {
            zoom = 1f;
            float w = getWidth(), h = getHeight();
            float dw = bmp.getWidth() * baseScale, dh = bmp.getHeight() * baseScale;
            tx = (w - dw) / 2f;
            ty = (h - dh) / 2f;
        }

        void selectAll() {
            box.set(imageRect());
        }

        /** keeps the picture covering the screen and not floating away from it */
        private void clampView() {
            float s = scale();
            float dw = bmp.getWidth() * s, dh = bmp.getHeight() * s;
            float w = getWidth(), h = getHeight();
            if (dw <= w) tx = (w - dw) / 2f;
            else if (tx > 0) tx = 0;
            else if (tx + dw < w) tx = w - dw;
            if (dh <= h) ty = (h - dh) / 2f;
            else if (ty > 0) ty = 0;
            else if (ty + dh < h) ty = h - dh;
        }

        private void clampBox() {
            RectF img = imageRect();
            if (box.left < img.left) box.left = img.left;
            if (box.top < img.top) box.top = img.top;
            if (box.right > img.right) box.right = img.right;
            if (box.bottom > img.bottom) box.bottom = img.bottom;
            // no minimum size on purpose: he asked to be able to shrink it all
            // the way down onto one word
            float minPx = 6f * getResources().getDisplayMetrics().density;
            if (box.right - box.left < minPx) box.right = box.left + minPx;
            if (box.bottom - box.top < minPx) box.bottom = box.top + minPx;
            if (box.right > img.right) box.right = img.right;
            if (box.bottom > img.bottom) box.bottom = img.bottom;
            if (box.left > box.right - minPx) box.left = box.right - minPx;
            if (box.top > box.bottom - minPx) box.top = box.bottom - minPx;
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawRect(0, 0, getWidth(), getHeight(), backdrop);
            RectF img = imageRect();
            Matrix m = new Matrix();
            m.postScale(scale(), scale());
            m.postTranslate(img.left, img.top);
            c.drawBitmap(bmp, m, null);

            // dim everything outside the box
            c.drawRect(0, 0, getWidth(), box.top, dim);
            c.drawRect(0, box.bottom, getWidth(), getHeight(), dim);
            c.drawRect(0, box.top, box.left, box.bottom, dim);
            c.drawRect(box.right, box.top, getWidth(), box.bottom, dim);

            float tw = box.width() / 3f, th = box.height() / 3f;
            for (int i = 1; i <= 2; i++) {
                c.drawLine(box.left + tw * i, box.top, box.left + tw * i, box.bottom, thirds);
                c.drawLine(box.left, box.top + th * i, box.right, box.top + th * i, thirds);
            }
            c.drawRect(box, border);

            // thin corner brackets only: the big green dots covered the sheet
            float g = Math.min(grip, Math.min(box.width(), box.height()) * 0.45f);
            c.drawLine(box.left, box.top, box.left + g, box.top, bracket);
            c.drawLine(box.left, box.top, box.left, box.top + g, bracket);
            c.drawLine(box.right, box.top, box.right - g, box.top, bracket);
            c.drawLine(box.right, box.top, box.right, box.top + g, bracket);
            c.drawLine(box.left, box.bottom, box.left + g, box.bottom, bracket);
            c.drawLine(box.left, box.bottom, box.left, box.bottom - g, bracket);
            c.drawLine(box.right, box.bottom, box.right - g, box.bottom, bracket);
            c.drawLine(box.right, box.bottom, box.right, box.bottom - g, bracket);

            // a small tick in the middle of each side, so the sides read as
            // draggable without a big handle sitting on the words
            float tick = Math.min(g * 0.5f, 10f);
            c.drawLine(box.centerX() - tick, box.top, box.centerX() + tick, box.top, bracket);
            c.drawLine(box.centerX() - tick, box.bottom, box.centerX() + tick, box.bottom, bracket);
            c.drawLine(box.left, box.centerY() - tick, box.left, box.centerY() + tick, bracket);
            c.drawLine(box.right, box.centerY() - tick, box.right, box.centerY() + tick, bracket);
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
            return PAN;
        }

        private static float dist(MotionEvent e) {
            if (e.getPointerCount() < 2) return 0;
            float dx = e.getX(0) - e.getX(1);
            float dy = e.getY(0) - e.getY(1);
            return (float) Math.hypot(dx, dy);
        }

        private static float midX(MotionEvent e) {
            if (e.getPointerCount() < 2) return e.getX();
            return (e.getX(0) + e.getX(1)) / 2f;
        }

        private static float midY(MotionEvent e) {
            if (e.getPointerCount() < 2) return e.getY();
            return (e.getY(0) + e.getY(1)) / 2f;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    downY = e.getY();
                    active = hitTest(downX, downY);
                    startBox.set(box);
                    startZoom = zoom;
                    startTx = tx;
                    startTy = ty;
                    startDist = 0;
                    return true;

                case MotionEvent.ACTION_POINTER_DOWN:
                    active = PAN;
                    startZoom = zoom;
                    startTx = tx;
                    startTy = ty;
                    startDist = dist(e);
                    startFocusX = midX(e);
                    startFocusY = midY(e);
                    startBox.set(box);
                    return true;

                case MotionEvent.ACTION_MOVE: {
                    if (e.getPointerCount() >= 2) {
                        // two fingers: zoom and pan the picture, the box stays put
                        float d = dist(e);
                        if (startDist > 10f && d > 10f) {
                            float want = startZoom * (d / startDist);
                            if (want < MIN_ZOOM) want = MIN_ZOOM;
                            if (want > MAX_ZOOM) want = MAX_ZOOM;
                            float fx = midX(e), fy = midY(e);
                            // keep the point under the fingers in place
                            float imgX = (startFocusX - startTx) / (baseScale * startZoom);
                            float imgY = (startFocusY - startTy) / (baseScale * startZoom);
                            zoom = want;
                            float s = scale();
                            tx = fx - imgX * s;
                            ty = fy - imgY * s;
                        }
                        clampView();
                        clampBox();
                        invalidate();
                        return true;
                    }
                    float dx = e.getX() - downX;
                    float dy = e.getY() - downY;
                    switch (active) {
                        case PAN:
                            tx = startTx + dx;
                            ty = startTy + dy;
                            clampView();
                            break;
                        case MOVE: {
                            box.set(startBox);
                            box.offset(dx, dy);
                            RectF img = imageRect();
                            if (box.left < img.left) box.offset(img.left - box.left, 0);
                            if (box.right > img.right) box.offset(img.right - box.right, 0);
                            if (box.top < img.top) box.offset(0, img.top - box.top);
                            if (box.bottom > img.bottom) box.offset(0, img.bottom - box.bottom);
                            break;
                        }
                        case LEFT:
                            box.left = startBox.left + dx;
                            break;
                        case RIGHT:
                            box.right = startBox.right + dx;
                            break;
                        case TOP:
                            box.top = startBox.top + dy;
                            break;
                        case BOTTOM:
                            box.bottom = startBox.bottom + dy;
                            break;
                        case TL:
                            box.left = startBox.left + dx;
                            box.top = startBox.top + dy;
                            break;
                        case TR:
                            box.right = startBox.right + dx;
                            box.top = startBox.top + dy;
                            break;
                        case BL:
                            box.left = startBox.left + dx;
                            box.bottom = startBox.bottom + dy;
                            break;
                        case BR:
                            box.right = startBox.right + dx;
                            box.bottom = startBox.bottom + dy;
                            break;
                        default:
                            break;
                    }
                    clampBox();
                    invalidate();
                    return true;
                }

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_POINTER_UP:
                    if (e.getActionMasked() != MotionEvent.ACTION_POINTER_UP) active = NONE;
                    return true;

                default:
                    return true;
            }
        }

        /** The box, in the bitmap's own pixels. */
        Rect rectInImage() {
            float s = scale();
            RectF img = imageRect();
            int left = Math.round((box.left - img.left) / s);
            int top = Math.round((box.top - img.top) / s);
            int right = Math.round((box.right - img.left) / s);
            int bottom = Math.round((box.bottom - img.top) / s);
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
