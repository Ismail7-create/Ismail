package com.ismail.mandoub;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;

import com.googlecode.tesseract.android.ResultIterator;
import com.googlecode.tesseract.android.TessBaseAPI;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reading a customer line out of the picture the rep cut.
 *
 * Everything happens on the phone: two Tesseract models travel inside the APK
 * (assets/tessdata/ara.traineddata and eng.traineddata), are copied into the
 * app's private folder once, and are used offline.
 *
 * The sheet is a printed table, so the reader works the way a person does:
 *   1. find the printed column rules in the picture itself (the lines between
 *      the cells — not where the header words happen to sit, because a wide
 *      column's words drift away from its own cell),
 *   2. find the header row and name each column from its own label,
 *   3. take the first customer line under the header,
 *   4. cut that line into cells and read each cell on its own: numbers with the
 *      English model and a digits-only whitelist, names and addresses with the
 *      Arabic model.
 *
 * Reading cell by cell is what stops the mix-up: the waybill box only ever
 * sees the waybill cell, so a phone number can no longer land in it, and a
 * long address can no longer spill into the area column.
 *
 * When no table can be found (a picture of one line only, or a bad angle) it
 * falls back to the older whole-text reading, so nothing gets worse than
 * before. A field is filled only when the reading is clear; a doubtful field
 * stays empty for the rep to type, because a wrong waybill costs more than an
 * empty one.
 */
final class Ocr {

    /** Where the two models are unpacked: <filesDir>/ocr/tessdata/*.traineddata */
    private static final String DATA_DIR = "ocr";
    private static final String ASSET_DIR = "tessdata";
    private static final String[] LANGS = {"ara", "eng"};

    /** The picture is blown up to this width before reading; Tesseract likes big text. */
    private static final int TARGET_WIDTH = 3400;
    private static final float MAX_UPSCALE = 3f;

    private static final int PSM_SINGLE_BLOCK = 6;
    private static final int PSM_SINGLE_LINE = 7;
    private static final int PSM_SPARSE = 11;

    private static final String DIGITS = "0123456789";
    private static final String DIGITS_DOT = "0123456789.,";

    private static final Object LOCK = new Object();
    private static TessBaseAPI ara;
    private static TessBaseAPI eng;
    private static File dataRoot;

    private Ocr() {
    }

    /* ==================== the two models ==================== */

    static void ensureModels(Context ctx) throws IOException {
        synchronized (LOCK) {
            if (dataRoot != null) return;
            File root = new File(ctx.getFilesDir(), DATA_DIR);
            File td = new File(root, "tessdata");
            if (!td.isDirectory() && !td.mkdirs()) throw new IOException("no data dir");
            AssetManager am = ctx.getAssets();
            for (String lang : LANGS) {
                String name = ASSET_DIR + "/" + lang + ".traineddata";
                File dest = new File(td, lang + ".traineddata");
                long want = assetLength(am, name);
                if (dest.isFile() && dest.length() == want) continue;
                copy(am, name, dest);
            }
            dataRoot = root;
        }
    }

    private static long assetLength(AssetManager am, String name) {
        InputStream in = null;
        try {
            in = am.open(name);
            return in.available();
        } catch (Exception e) {
            return -1;
        } finally {
            close(in);
        }
    }

    private static void copy(AssetManager am, String name, File dest) throws IOException {
        InputStream in = am.open(name);
        OutputStream out = new FileOutputStream(dest);
        try {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
        } finally {
            close(in);
            close(out);
        }
        if (dest.length() == 0) throw new IOException("empty model");
    }

    private static TessBaseAPI engine(boolean arabic) {
        synchronized (LOCK) {
            TessBaseAPI api = arabic ? ara : eng;
            if (api != null) return api;
            TessBaseAPI made = new TessBaseAPI();
            made.setDebug(false);
            if (!made.init(dataRoot.getAbsolutePath(), arabic ? "ara" : "eng")) {
                made.recycle();
                return null;
            }
            made.setVariable("preserve_interword_spaces", "1");
            if (arabic) ara = made; else eng = made;
            return made;
        }
    }

    /** Frees both models; called when the app goes away for good. */
    static void release() {
        synchronized (LOCK) {
            if (ara != null) { try { ara.recycle(); } catch (Throwable ignored) { } ara = null; }
            if (eng != null) { try { eng.recycle(); } catch (Throwable ignored) { } eng = null; }
        }
    }

    /* ==================== one photo ==================== */

    static JSONObject read(File photo) {
        JSONObject out = new JSONObject();
        long started = System.currentTimeMillis();
        try {
            if (dataRoot == null) throw new IOException("models not ready");
            Bitmap src = BitmapFactory.decodeFile(photo.getAbsolutePath());
            if (src == null) throw new IOException("no image");
            Bitmap page = prepare(src);
            if (page != src) src.recycle();

            Fields f = new Fields();
            List<Word> araWords = pass(page, true, PSM_SINGLE_BLOCK);
            List<Word> words = new ArrayList<>(araWords);
            List<Word> engWords = pass(page, false, PSM_SINGLE_BLOCK);
            addNumbers(words, engWords);

            // The primary reading is the sheet's own order: the OCR text runs
            // right to left through the columns, so the sequence of numbers and
            // words is more reliable than any pixel slicing. The column read
            // only fills what this leaves empty.
            java.util.Map<String, String> flow = SheetParser.parseFlow(join(words));
            applyMap(flow, f);

            Layout layout = Layout.build(words, page);
            int rows = 0;
            if (layout != null) {
                rows = layout.fill(f, page);
                // the carton count read from its own column beats the flow's
                // single-digit guess
                if (layout.cells != null) {
                    // the row's own words decide the three numbers first
                    numbersFromWords(layout.band, f);
                    // then the column reads fill anything still missing, and
                    // whatever came from the row text is marked as a guess
                    f.waybill = settle(layout, Col.WAYBILL, SheetParser.WAYBILL, f.waybill, f, "waybill");
                    f.amount = settle(layout, Col.VALUE, SheetParser.VALUE, f.amount, f, "amount");
                    f.cartons = settle(layout, Col.COUNT, SheetParser.COUNT, f.cartons, f, "cartons");
                    String phoneCell = layout.cells.get(Col.PHONE.title);
                    String[] phones = splitPhones(phoneCell);
                    // The address often repeats the customer's numbers, so a
                    // number taken from the row's text is not a phone. When the
                    // phone column has one, that is the answer; when it has
                    // none, the field stays empty and is marked instead of
                    // being filled with a number from the address.
                    if (!phones[0].isEmpty()) {
                        f.phone = phones[0];
                        if (layout.loose.contains(Col.PHONE.title)) f.unsure.add("phone");
                    } else {
                        f.phone = "";
                        f.unsure.add("phone");
                    }
                    if (!phones[1].isEmpty()) {
                        f.phone2 = phones[1];
                    } else {
                        f.phone2 = "";
                        f.unsure.add("phone2");
                    }
                }
            } else {
                pick(araWords, engWords, f);
            }

            // the numbers again, this time from Google's recogniser
            List<Word> mlWords = MlKitText.read(page);
            if (!mlWords.isEmpty()) {
                applyNumbers(mlWords, araWords, f);
                // the words and their boxes go back with the reading: one
                // capture from the phone is enough to replay the whole parse
                // on a computer, where the geometry can be fixed and tested
                org.json.JSONArray mw = new org.json.JSONArray();
                for (Word w : mlWords) {
                    org.json.JSONObject o = new org.json.JSONObject();
                    o.put("t", w.text);
                    o.put("x", w.left);
                    o.put("y", w.top);
                    o.put("w", w.right - w.left);
                    o.put("h", w.bottom - w.top);
                    o.put("c", Math.round(w.conf));
                    mw.put(o);
                }
                out.put("mlwords", mw);
            }
            checkShapes(f);

            JSONObject fields = new JSONObject();
            fields.put("waybill", f.waybill);
            fields.put("shipment", f.shipment);
            fields.put("amount", f.amount);
            fields.put("cartons", f.cartons);
            fields.put("name", f.name);
            fields.put("area", f.area);
            fields.put("address", f.address);
            fields.put("phone", f.phone);
            fields.put("phone2", f.phone2);
            fields.put("notes", f.notes);
            org.json.JSONArray unsure = new org.json.JSONArray();
            for (String k : f.unsure) unsure.put(k);
            fields.put("unsure", unsure);
            org.json.JSONArray bad = new org.json.JSONArray();
            for (String k : f.bad) bad.put(k);
            fields.put("bad", bad);
            fields.put("rep", f.rep);
            fields.put("driver", f.driver);
            fields.put("date", f.date);
            fields.put("totalNet", f.totalNet);
            fields.put("totalBills", f.totalBills);
            fields.put("totalParcels", f.totalParcels);

            JSONObject conf = new JSONObject();
            putConf(conf, "waybill", f.cWaybill);
            putConf(conf, "shipment", f.cShipment);
            putConf(conf, "amount", f.cAmount);
            putConf(conf, "cartons", f.cCartons);
            putConf(conf, "name", f.cName);
            putConf(conf, "area", f.cArea);
            putConf(conf, "address", f.cAddress);
            putConf(conf, "phone", f.cPhone);
            putConf(conf, "notes", f.cNotes);
            putConf(conf, "rep", f.cRep);
            putConf(conf, "driver", f.cDriver);

            out.put("ok", true);
            out.put("layout", layout != null ? "columns" : "text");
            out.put("cols", layout != null ? layout.describe() : "");
            out.put("rows", rows);
            out.put("fields", fields);
            out.put("conf", conf);
            // the four the order sheet shows first, kept at the top for old code
            out.put("waybill", f.waybill);
            out.put("amount", f.amount);
            out.put("phone", f.phone);
            out.put("name", f.name);
            out.put("raw", join(araWords));
            out.put("ms", System.currentTimeMillis() - started);
            out.put("found", f.any());
        } catch (Throwable t) {
            try {
                out.put("ok", false);
                out.put("error", String.valueOf(t.getMessage()));
            } catch (Exception ignored) {
            }
        }
        return out;
    }


    /* ==================== the numbers, from ML Kit ==================== */

    /**
     * The numeric columns, read by ML Kit and placed with its own word boxes.
     *
     * ML Kit has no Arabic model, so this only ever touches the numbers. Every
     * value has to pass its own shape: بوليصة exactly twelve digits, قيمة a
     * two-decimal number, عدد one or two digits, a phone eleven digits starting
     * 01. One that does not pass is kept as the best guess and marked bad, so
     * the rep sees it in red and fixes it — it is never quietly saved.
     */
    private static void applyNumbers(List<Word> ml, List<Word> arabic, Fields f) {
        if (ml.isEmpty()) return;
        List<List<Word>> lines = groupLines(ml);
        if (lines.isEmpty()) return;

        // the customer row: the line that carries a twelve-digit number
        List<Word> row = null;
        int bestScore = -1;
        for (List<Word> line : lines) {
            int score = 0;
            for (Word w : line) {
                String d = digitsOnly(w.text);
                if (d.length() == 12) score += 100;
                else if (d.length() >= 6) score += 8;
                else score += d.length();
            }
            if (score > bestScore) {
                bestScore = score;
                row = line;
            }
        }
        if (row == null) return;

        List<Word> rtl = new ArrayList<>(row);
        java.util.Collections.sort(rtl, new java.util.Comparator<Word>() {
            @Override
            public int compare(Word a, Word b) {
                return Float.compare(b.right, a.right);
            }
        });

        int wayAt = -1;
        for (int i = 0; i < rtl.size(); i++) {
            String d = digitsOnly(rtl.get(i).text);
            if (d.length() == 12 && rtl.get(i).text.replaceAll("[^0-9]", "").length() == 12) {
                f.waybill = d;
                f.cWaybill = rtl.get(i).conf;
                wayAt = i;
                break;
            }
        }
        if (wayAt >= 0) {
            for (int i = wayAt + 1; i < rtl.size(); i++) {
                String m = SheetParser.moneyFrom(rtl.get(i).text);
                if (m != null) {
                    f.amount = m;
                    f.cAmount = rtl.get(i).conf;
                    break;
                }
            }
            for (int i = wayAt + 1; i < rtl.size(); i++) {
                String d = digitsOnly(rtl.get(i).text);
                if (d.length() >= 1 && d.length() <= 2 && rtl.get(i).text.length() <= 3) {
                    f.cartons = d;
                    f.cCartons = rtl.get(i).conf;
                    break;
                }
            }
        } else {
            // no twelve-digit read: keep the longest number, and say so
            String longest = "";
            for (Word w : rtl) {
                String d = digitsOnly(w.text);
                if (d.length() > longest.length() && d.length() >= 8 && d.length() <= 14) longest = d;
            }
            if (!longest.isEmpty()) f.waybill = longest;
        }

        // the phones: eleven digits starting 01, and never one printed inside
        // the address — an address word sits beside it, a phone cell does not
        List<String> phones = new ArrayList<>();
        for (List<Word> line : lines) {
            for (Word w : line) {
                String d = digitsOnly(w.text);
                if (d.length() != 11 || !d.startsWith("01")) continue;
                if (insideArabic(w, arabic)) continue;
                if (!phones.contains(d) && phones.size() < 2) phones.add(d);
            }
        }
        if (!phones.isEmpty()) {
            f.phone = phones.get(0);
            f.cPhone = 90;
        }
        if (phones.size() > 1) f.phone2 = phones.get(1);
    }

    /** True when an Arabic word of the sheet sits around this box. */
    private static boolean insideArabic(Word w, List<Word> arabic) {
        for (Word a : arabic) {
            if (!AR.matcher(a.text).find()) continue;
            int ox = Math.min(w.right, a.right) - Math.max(w.left, a.left);
            int oy = Math.min(w.bottom, a.bottom) - Math.max(w.top, a.top);
            if (ox > 0 && oy > 0) {
                int overlap = ox * oy;
                int area = Math.max(1, (w.right - w.left) * (w.bottom - w.top));
                if (overlap * 2 > area) return true;
            }
        }
        return false;
    }

    /** Marks every field that does not pass its own shape. */
    private static void checkShapes(Fields f) {
        if (!f.waybill.isEmpty() && !SheetParser.validWaybill(f.waybill)) f.bad.add("waybill");
        if (f.waybill.isEmpty()) f.bad.add("waybill");
        if (!f.amount.isEmpty() && !SheetParser.validValue(f.amount)) f.bad.add("amount");
        if (f.amount.isEmpty()) f.bad.add("amount");
        if (!f.cartons.isEmpty() && !SheetParser.validCount(f.cartons)) f.bad.add("cartons");
        if (!f.cartons.isEmpty() && !"1".equals(f.cartons)) f.bad.add("cartons");
        if (!f.phone.isEmpty() && !SheetParser.validPhone(f.phone)) f.bad.add("phone");
        if (!f.phone2.isEmpty() && !SheetParser.validPhone(f.phone2)) f.bad.add("phone2");
    }

    private static void putConf(JSONObject o, String key, float v) throws Exception {
        if (v >= 0) o.put(key, Math.round(v));
    }

    /** Grayscale, contrast stretched, blown up to a width Tesseract likes. */
    private static Bitmap prepare(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        float scale = TARGET_WIDTH / (float) w;
        // a one-row crop is short: give the small printed digits more pixels
        if (h * scale < 260f) scale = Math.max(scale, 260f / Math.max(1, h));
        if (scale < 1f) scale = 1f;
        if (scale > MAX_UPSCALE) scale = MAX_UPSCALE;
        int dw = Math.max(1, Math.round(w * scale));
        int dh = Math.max(1, Math.round(h * scale));
        Bitmap scaled = Bitmap.createScaledBitmap(src, dw, dh, true);
        Bitmap gray = Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(gray);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        ColorMatrix cm = new ColorMatrix();
        cm.setSaturation(0f);
        p.setColorFilter(new ColorMatrixColorFilter(cm));
        c.drawBitmap(scaled, 0, 0, p);
        if (scaled != src) scaled.recycle();

        // stretch the light end of the histogram: a phone photo of a sheet is
        // rarely pure white
        int[] hist = new int[256];
        int step = Math.max(1, dw / 400);
        for (int y = 0; y < dh; y += step) {
            for (int x = 0; x < dw; x += step) {
                hist[(gray.getPixel(x, y) >> 16) & 0xFF]++;
            }
        }
        int total = 0;
        for (int v : hist) total += v;
        int lo = 0, hi = 255, acc = 0;
        for (int i = 0; i < 256; i++) {
            acc += hist[i];
            if (acc > total * 0.01) { lo = i; break; }
        }
        acc = 0;
        for (int i = 255; i >= 0; i--) {
            acc += hist[i];
            if (acc > total * 0.01) { hi = i; break; }
        }
        if (hi - lo >= 40 && (lo > 8 || hi < 248)) {
            float gain = 255f / (hi - lo);
            ColorMatrix stretch = new ColorMatrix(new float[]{
                    gain, 0, 0, 0, -lo * gain,
                    0, gain, 0, 0, -lo * gain,
                    0, 0, gain, 0, -lo * gain,
                    0, 0, 0, 1, 0
            });
            Bitmap out = Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888);
            Canvas c2 = new Canvas(out);
            Paint p2 = new Paint(Paint.FILTER_BITMAP_FLAG);
            p2.setColorFilter(new ColorMatrixColorFilter(stretch));
            c2.drawBitmap(gray, 0, 0, p2);
            gray.recycle();
            return cropToPaper(out);
        }
        return cropToPaper(gray);
    }

    /**
     * Keeps only the sheet. A phone photo has a dark desk, a hand or the edge
     * of the page in the frame; that darkness reads as ink, so a column edge
     * fitted to the picture's own ink lands outside the table and cuts the
     * last digits of the waybill. Everything off the paper is turned white
     * before the ink is measured.
     */
    private static Bitmap cropToPaper(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        long[] colSum = new long[w];
        long[] rowSum = new long[h];
        for (int y = 0; y < h; y++) {
            int off = y * w;
            long row = 0;
            for (int x = 0; x < w; x++) {
                int g = (px[off + x] >> 16) & 0xFF;
                colSum[x] += g;
                row += g;
            }
            rowSum[y] = row;
        }
        int x0 = -1, x1 = -1, y0 = -1, y1 = -1;
        for (int x = 0; x < w; x++) {
            if (colSum[x] / h > 135) { if (x0 < 0) x0 = x; x1 = x; }
        }
        for (int y = 0; y < h; y++) {
            if (rowSum[y] / w > 135) { if (y0 < 0) y0 = y; y1 = y; }
        }
        if (x0 < 0 || y0 < 0) return b;                       // no paper found: leave it
        if (x1 - x0 < w / 3 || y1 - y0 < h / 3) return b;     // too small to be the sheet
        if (x0 <= 1 && y0 <= 1 && x1 >= w - 2 && y1 >= h - 2) return b;
        Bitmap out = b.copy(Bitmap.Config.ARGB_8888, true);
        for (int y = 0; y < h; y++) {
            if (y >= y0 && y <= y1) continue;
            for (int x = 0; x < w; x++) out.setPixel(x, y, 0xFFFFFFFF);
        }
        for (int y = y0; y <= y1; y++) {
            for (int x = 0; x < x0; x++) out.setPixel(x, y, 0xFFFFFFFF);
            for (int x = x1 + 1; x < w; x++) out.setPixel(x, y, 0xFFFFFFFF);
        }
        return out;
    }

    /* ==================== the printed grid ==================== */

    /**
     * The table's own lines: the x of each vertical rule and the y of each
     * horizontal one, in the prepared picture's pixels. Found from the ink
     * itself, so it holds up on a wide sheet where the header words sit far
     * from the middle of their cell.
     */
    private static final class Grid {
        final int[] xs;
        final int[] ys;

        Grid(int[] xs, int[] ys) {
            this.xs = xs;
            this.ys = ys;
        }

        static Grid detect(Bitmap page) {
            int w = page.getWidth(), h = page.getHeight();
            if (w < 60 || h < 40) return new Grid(new int[0], new int[0]);
            int[] px = new int[w * h];
            try {
                page.getPixels(px, 0, w, 0, 0, w, h);
            } catch (Throwable t) {
                return new Grid(new int[0], new int[0]);
            }
            int[] colDark = new int[w];
            int[] rowDark = new int[h];
            for (int y = 0; y < h; y++) {
                int base = y * w;
                int dark = 0;
                for (int x = 0; x < w; x++) {
                    int p = px[base + x];
                    int g = (((p >> 16) & 0xFF) * 77 + ((p >> 8) & 0xFF) * 151 + (p & 0xFF) * 28) >> 8;
                    if (g < 145) {
                        colDark[x]++;
                        dark++;
                    }
                }
                rowDark[y] = dark;
            }
            // a rule photographed at a slight angle wanders a few pixels, so
            // score each column with the best of its neighbours
            int win = Math.max(2, w / 400);
            int[] colScore = new int[w];
            for (int x = 0; x < w; x++) {
                int best = 0;
                for (int d = -win; d <= win; d++) {
                    int xx = x + d;
                    if (xx < 0 || xx >= w) continue;
                    if (colDark[xx] > best) best = colDark[xx];
                }
                colScore[x] = best;
            }
            int[] xs = peaks(colScore, (int) (h * 0.28f), Math.max(3, w / 160));
            int[] ys = peaks(rowDark, (int) (w * 0.30f), Math.max(3, h / 160));
            return new Grid(xs, ys);
        }

        /** Centres of the runs of values above a threshold. */
        private static int[] peaks(int[] v, int threshold, int mergeGap) {
            List<Integer> centres = new ArrayList<>();
            int start = -1;
            for (int i = 0; i <= v.length; i++) {
                boolean on = i < v.length && v[i] >= threshold;
                if (on && start < 0) start = i;
                if (!on && start >= 0) {
                    int end = i - 1;
                    int centre = (start + end) / 2;
                    // a rule seen twice (a doubled line, a shadow) is one rule
                    if (centres.isEmpty()
                            || centre - centres.get(centres.size() - 1) > mergeGap) {
                        centres.add(centre);
                    }
                    start = -1;
                }
            }
            int[] out = new int[centres.size()];
            for (int i = 0; i < out.length; i++) out[i] = centres.get(i);
            return out;
        }

        int columns() {
            return Math.max(0, xs.length - 1);
        }

        boolean usable() {
            return xs.length >= 5 && xs.length <= 22;
        }
    }

    /* ==================== reading ==================== */

    static final class Word {
        final String text;
        final float conf;
        final int left;
        final int right;
        final int top;
        final int bottom;
        final int h;

        Word(String text, float conf, int left, int top, int right, int bottom) {
            this.text = text;
            this.conf = conf;
            this.left = left;
            this.right = right;
            this.top = top;
            this.bottom = bottom;
            this.h = bottom - top;
        }

        float cx() {
            return (left + right) / 2f;
        }

        float cy() {
            return (top + bottom) / 2f;
        }
    }

    private static List<Word> pass(Bitmap bmp, boolean arabic, int psm) {
        List<Word> out = new ArrayList<>();
        TessBaseAPI api = engine(arabic);
        if (api == null) return out;
        try {
            synchronized (LOCK) {
                api.setPageSegMode(psm);
                api.setVariable("tessedit_char_whitelist", "");
                api.setImage(bmp);
                api.getUTF8Text();
                ResultIterator it = api.getResultIterator();
                if (it == null) return out;
                try {
                    it.begin();
                    do {
                        String t = it.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD);
                        if (t == null) continue;
                        t = t.trim();
                        if (t.isEmpty()) continue;
                        float conf = it.confidence(TessBaseAPI.PageIteratorLevel.RIL_WORD);
                        int[] box = it.getBoundingBox(TessBaseAPI.PageIteratorLevel.RIL_WORD);
                        int left = box != null && box.length >= 4 ? box[0] : 0;
                        int top = box != null && box.length >= 4 ? box[1] : 0;
                        int right = box != null && box.length >= 4 ? box[2] : left + 10;
                        int bottom = box != null && box.length >= 4 ? box[3] : top + 10;
                        out.add(new Word(t, conf, left, top, right, bottom));
                    } while (it.next(TessBaseAPI.PageIteratorLevel.RIL_WORD));
                } finally {
                    it.delete();
                }
                api.clear();
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static String join(List<Word> ws) {
        StringBuilder sb = new StringBuilder();
        for (Word w : ws) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(w.text);
            if (sb.length() > 600) break;
        }
        return sb.toString();
    }

    /**
     * Reads one cell on its own: a small picture, the model that suits it, and
     * — for numbers — a digits-only whitelist, which is the single biggest
     * accuracy win over reading the whole sheet at once.
     */
    private static String cellText(Bitmap page, int x0, int y0, int x1, int y1,
                                   boolean arabic, String whitelist) {
        return cellText(page, x0, y0, x1, y1, arabic, whitelist, false);
    }

    /**
     * Reads one cell. A cell whose text wraps onto a second line is read as a
     * block, so both lines come back and are joined in reading order; a
     * single-line cell is read as a line, which is far more accurate.
     */
    private static String cellText(Bitmap page, int x0, int y0, int x1, int y1,
                                   boolean arabic, String whitelist, boolean multiLine) {
        return cellText(page, x0, y0, x1, y1, arabic, whitelist, multiLine, 1);
    }

    /** The engine's own confidence for the last cell read. */
    private static int LAST_CONF = -1;

    /** One cell, enlarged by «scale» before the engine sees it. */
    private static String cellText(Bitmap page, int x0, int y0, int x1, int y1,
                                   boolean arabic, String whitelist, boolean multiLine,
                                   int scale) {
        return cellText(page, x0, y0, x1, y1, arabic, whitelist, multiLine, scale, false);
    }

    private static String cellText(Bitmap page, int x0, int y0, int x1, int y1,
                                   boolean arabic, String whitelist, boolean multiLine,
                                   int scale, boolean otsu) {
        int w = page.getWidth(), h = page.getHeight();
        // keep away from the printed rules, they read as 1, 6 or 0
        int insetX = Math.max(2, (x1 - x0) / 40);
        int insetY = Math.max(2, (y1 - y0) / 8);
        int left = Math.max(0, x0 + insetX);
        int top = Math.max(0, y0 + insetY);
        int right = Math.min(w, x1 - insetX);
        int bottom = Math.min(h, y1 - insetY);
        if (right - left < 8 || bottom - top < 6) return "";
        Bitmap cell = null;
        try {
            cell = Bitmap.createBitmap(page, left, top, right - left, bottom - top);
            if (scale > 1) {
                Bitmap big = Bitmap.createScaledBitmap(cell, (right - left) * scale,
                        (bottom - top) * scale, true);
                cell.recycle();
                cell = big;
            }
            if (otsu) cell = binarize(cell);
            if (inkRatio(cell) < 0.004f) return "";
            TessBaseAPI api = engine(arabic);
            if (api == null) return "";
            String text;
            synchronized (LOCK) {
                api.setPageSegMode(multiLine ? PSM_SINGLE_BLOCK : PSM_SINGLE_LINE);
                api.setVariable("tessedit_char_whitelist", whitelist == null ? "" : whitelist);
                api.setImage(cell);
                text = api.getUTF8Text();
                try { LAST_CONF = api.meanConfidence(); } catch (Throwable t) { LAST_CONF = -1; }
                api.clear();
                api.setVariable("tessedit_char_whitelist", "");
            }
            if (text == null) return "";
            text = text.replace('\r', '\n');
            StringBuilder one = new StringBuilder();
            for (String part : text.split("\n")) {
                String t = part.trim();
                if (t.isEmpty()) continue;
                if (one.length() > 0) one.append(' ');
                one.append(t);
            }
            return one.toString();
        } catch (Throwable t) {
            return "";
        } finally {
            if (cell != null) cell.recycle();
        }
    }

    /** Otsu's threshold: a second look at the same cell with clean ink. */
    private static Bitmap binarize(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        int[] hist = new int[256];
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            int g = (((p >> 16) & 0xFF) * 77 + ((p >> 8) & 0xFF) * 151 + (p & 0xFF) * 28) >> 8;
            px[i] = g;
            hist[g]++;
        }
        int total = px.length, sum = 0;
        for (int i = 0; i < 256; i++) sum += i * hist[i];
        int sumB = 0, wB = 0, best = 0, thr = 128;
        for (int i = 0; i < 256; i++) {
            wB += hist[i];
            if (wB == 0) continue;
            int wF = total - wB;
            if (wF == 0) break;
            sumB += i * hist[i];
            double mB = sumB / (double) wB;
            double mF = (sum - sumB) / (double) wF;
            double between = (double) wB * wF * (mB - mF) * (mB - mF);
            if (between > best) { best = (int) between; thr = i; }
        }
        for (int i = 0; i < px.length; i++) px[i] = px[i] <= thr ? 0xFF000000 : 0xFFFFFFFF;
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, w, 0, 0, w, h);
        src.recycle();
        return out;
    }

    private static float inkRatio(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int step = Math.max(1, Math.min(w, h) / 60);
        int dark = 0, total = 0;
        for (int y = 0; y < h; y += step) {
            for (int x = 0; x < w; x += step) {
                int p = bmp.getPixel(x, y);
                int g = (((p >> 16) & 0xFF) * 77 + ((p >> 8) & 0xFF) * 151 + (p & 0xFF) * 28) >> 8;
                if (g < 145) dark++;
                total++;
            }
        }
        return total == 0 ? 0 : (float) dark / total;
    }

    /* ==================== the fields ==================== */

    private static final class Fields {
        String waybill = "", shipment = "", amount = "", cartons = "", name = "";
        String area = "", address = "", phone = "", phone2 = "", notes = "", date = "";
        String rep = "", driver = "", totalNet = "", totalBills = "", totalParcels = "";
        final java.util.Set<String> unsure = new java.util.HashSet<>();
        final java.util.Set<String> bad = new java.util.HashSet<>();
        float cWaybill = -1, cShipment = -1, cAmount = -1, cCartons = -1, cName = -1;
        float cArea = -1, cAddress = -1, cPhone = -1, cNotes = -1, cRep = -1, cDriver = -1;

        boolean any() {
            return !(waybill.isEmpty() && amount.isEmpty() && phone.isEmpty() && name.isEmpty()
                    && shipment.isEmpty() && address.isEmpty() && notes.isEmpty()
                    && cartons.isEmpty() && rep.isEmpty());
        }
    }

    private static final Pattern AR = Pattern.compile("[\u0621-\u064A]");
    private static final Pattern DIGIT = Pattern.compile("[0-9\u0660-\u0669]");
    private static final Pattern NUMERIC_TOKEN = Pattern.compile("[0-9][0-9.,+/\\- ]*");
    private static final Pattern PLAIN_NUMBER = Pattern.compile("\\d{4,6}");
    private static final Pattern MONEY = Pattern.compile(
            "\\d{1,3}(,\\d{3})*\\.\\d{2}|\\d+\\.\\d{2}|\\d{1,3}(,\\d{3})*,\\d{2}");
    private static final Pattern PHONE = Pattern.compile(
            "01\\d{9}|0\\d{8,10}|20\\d{10}|1\\d{9}");

    private static final Set<String> LABELS = new HashSet<>(java.util.Arrays.asList(
            "اسم", "الاسم", "العميل", "عميل", "العنوان", "عنوان", "رقم", "البوليصة", "بوليصة",
            "المبلغ", "مبلغ", "إجمالي", "اجمالي", "قيمة", "صافي", "التاريخ", "تاريخ", "تليفون",
            "تلفون", "موبايل", "هاتف", "جنيه", "ج.م", "كاش", "نقدي", "فوري", "الكمية", "كمية", "الطلب",
            "طلب", "المنطقة", "منطقة", "شارع", "مدينة", "توصيل", "مندوب", "الفرع", "فرع", "سعر",
            "السعر", "الوحدة", "صنف", "بيان", "ملاحظات", "الهاتف", "الجوال"));

    /* ---------------- the table columns ---------------- */

    /**
     * The printed sheet's columns, in the order they appear from right to left.
     * Each one is recognised by the words printed in its header cell.
     */
    private enum Col {
        WAYBILL("بوليصة الشحن"),
        VALUE("قيمة المستند"),
        COUNT("عدد"),
        NAME("الاسم"),
        AREA("المنطقة"),
        ADDRESS("العنوان"),
        PHONE("التليفون"),
        NOTES("ملاحظات البوليصة"),
        LEADER("رقم الليدر"),
        OTHER("");

        final String title;

        Col(String title) {
            this.title = title;
        }
    }

    /** Header-band labels: «رقم الشحنة : …»، «اسم المستلم : …» */
    private enum Band {
        SHIPMENT,
        RECIPIENT,
        DATE,
        COURIER
    }

    /**
     * The column map of one picture.
     *
     * The sheet is the same printed form every morning, so its columns have
     * fixed relative widths. What changes is how the photo is framed, so the
     * reader:
     *   1. finds the header row (the row carrying the column titles),
     *   2. matches each title to its column in the form's own order,
     *   3. fits the form's width and right edge to the titles' own positions,
     *   4. cuts the row under the header at those boundaries.
     *
     * Fitting to the titles is what fixes the wide address column: a title is
     * printed in the middle of its cell, so the geometry gives the cell edges
     * even when the cell is four times wider than the next one.
     */
    private static final class Layout {

        /** Column widths as fractions of the table, right to left, as printed. */
        private static final Col[] ORDER = {
                Col.WAYBILL, Col.VALUE, Col.COUNT, Col.NAME, Col.AREA, Col.ADDRESS,
                Col.PHONE, Col.NOTES, Col.OTHER, Col.OTHER, Col.OTHER, Col.OTHER
        };
        private static final double[] WIDTH = {
                0.11045, 0.14115, 0.06139, 0.12266, 0.06441, 0.29136,
                0.09196, 0.11662, 0.0, 0.0, 0.0, 0.0
        };

        final List<Word> words;
        final List<List<Word>> rows;
        double[] edges = new double[0];   // screen x of each column edge, right first
        int headerRow = -1;
        int dataRow = -1;
        boolean fitted;
        List<Word> band;   // the words of the customer row
        java.util.Map<String, String> cells;   // the last column read
        final java.util.Set<String> loose = new java.util.HashSet<>();  // read without passing its shape

        Layout(List<Word> words, List<List<Word>> rows) {
            this.words = words;
            this.rows = rows;
        }

        static Layout build(List<Word> words, Bitmap page) {
            if (words.size() < 4) return null;
            List<List<Word>> rows = groupLines(words);
            if (rows.isEmpty()) return null;
            Layout l = new Layout(words, rows);
            if (l.fitColumns()) return l;
            // no readable titles: the rep cropped one line, so take the
            // geometry from the line's own ink
            if (l.fitFromInk(page)) return l;
            return null;
        }

        /**
         * The picture is one customer line: its ink runs from the waybill on
         * the right to the last printed column on the left, which is the same
         * span as the table. The form's fixed widths then give every edge.
         */
        private boolean fitFromInk(Bitmap page) {
            int w = page.getWidth(), h = page.getHeight();
            int left = w, right = -1;
            int[] px = new int[w * h];
            try {
                page.getPixels(px, 0, w, 0, 0, w, h);
            } catch (Throwable t) {
                return false;
            }
            for (int y = 0; y < h; y++) {
                int base = y * w;
                for (int x = 0; x < w; x++) {
                    int p = px[base + x];
                    int g = (((p >> 16) & 0xFF) * 77 + ((p >> 8) & 0xFF) * 151 + (p & 0xFF) * 28) >> 8;
                    if (g < 120) {
                        if (x < left) left = x;
                        if (x > right) right = x;
                    }
                }
            }
            if (right - left < 200) return false;
            // the line's ink starts at the waybill and ends at the last
            // printed column: that span is the table, no padding needed
            double tableRight = right;
            double table = right - left;
            edges = new double[ORDER.length + 1];
            double cum = 0;
            edges[0] = tableRight;
            for (int i = 0; i < ORDER.length; i++) {
                cum += WIDTH[i];
                edges[i + 1] = tableRight - cum * table;
            }
            // the data row is the one with the most words inside the table
            int best = -1, bestCount = 0;
            for (int r = 0; r < rows.size(); r++) {
                int n = 0;
                for (Word word : rows.get(r)) {
                    if (word.cx() >= edges[ORDER.length] && word.cx() <= edges[0]) n++;
                }
                if (n > bestCount) {
                    bestCount = n;
                    best = r;
                }
            }
            dataRow = best;
            headerRow = -1;
            fitted = true;
            return bestCount >= 2;
        }

        /** Fits the form's geometry to the titles it can read in the header row. */
        private boolean fitColumns() {
            int best = -1, bestHits = 0;
            for (int r = 0; r < rows.size(); r++) {
                int hits = 0;
                boolean[] used = new boolean[ORDER.length];
                for (Word w : rows.get(r)) {
                    int idx = columnOf(strip(w.text));
                    if (idx >= 0 && !used[idx]) {
                        used[idx] = true;
                        hits++;
                    }
                }
                if (hits > bestHits) {
                    bestHits = hits;
                    best = r;
                }
            }
            if (bestHits < 3) return false;
            headerRow = best;

            // title centre for each column it managed to read
            double[] cx = new double[ORDER.length];
            boolean[] have = new boolean[ORDER.length];
            for (Word w : rows.get(best)) {
                int idx = columnOf(strip(w.text));
                if (idx < 0 || have[idx]) continue;
                cx[idx] = w.cx();
                have[idx] = true;
            }
            // least squares: cx = right - m * tableWidth
            double sumM = 0, sumC = 0, sumMM = 0, sumMC = 0;
            int n = 0;
            for (int i = 0; i < ORDER.length; i++) {
                if (!have[i]) continue;
                double m = modelCentre(i);
                sumM += m;
                sumC += cx[i];
                sumMM += m * m;
                sumMC += m * cx[i];
                n++;
            }
            if (n < 3) return false;
            double denom = n * sumMM - sumM * sumM;
            if (Math.abs(denom) < 1e-9) return false;
            double slope = (n * sumMC - sumM * sumC) / denom;
            double inter = (sumC - slope * sumM) / n;
            if (slope >= 0) return false;                 // titles must run right to left
            double table = -slope;
            double right = inter;
            if (table < 40) return false;

            edges = new double[ORDER.length + 1];
            double cum = 0;
            edges[0] = right;
            for (int i = 0; i < ORDER.length; i++) {
                cum += WIDTH[i];
                edges[i + 1] = right - cum * table;
            }
            fitted = true;
            dataRow = firstDataRow(best);
            return true;
        }

        /** Centre of column i measured from the table's right edge, in table widths. */
        private static double modelCentre(int i) {
            double cum = 0;
            for (int j = 0; j < i; j++) cum += WIDTH[j];
            return cum + WIDTH[i] / 2;
        }

        private int firstDataRow(int header) {
            int best = -1, bestScore = 0;
            double headerBottom = 0;
            for (Word w : rows.get(header)) headerBottom = Math.max(headerBottom, w.bottom);
            for (int r = header + 1; r < rows.size(); r++) {
                int score = 0;
                for (Word w : rows.get(r)) {
                    if (w.top < headerBottom - w.h * 0.4f) continue;
                    String t = normDigits(strip(w.text));
                    if (t.matches(".*\\d{3,}.*")) score += 2;
                    else if (AR.matcher(t).find() && t.length() >= 3) score += 1;
                }
                if (score > bestScore) {
                    bestScore = score;
                    best = r;
                }
            }
            return bestScore >= 2 ? best : -1;
        }

        String describe() {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < ORDER.length; i++) {
                if (ORDER[i] == Col.OTHER) continue;
                if (sb.length() > 0) sb.append('|');
                sb.append(ORDER[i].title);
            }
            return sb.toString();
        }

        /** Fills the fields; returns how many customer lines the picture holds. */
        int fill(Fields f, Bitmap page) {
            if (!fitted || dataRow < 0) {
                bandFields(f);
                totals(f);
                return 0;
            }
            List<Word> line = rows.get(dataRow);
            int top = Integer.MAX_VALUE, bottom = 0;
            for (Word w : line) {
                top = Math.min(top, w.top);
                bottom = Math.max(bottom, w.bottom);
            }
            if (top == Integer.MAX_VALUE) {
                bandFields(f);
                totals(f);
                return 0;
            }
            int pad = Math.max(3, (bottom - top) / 3);
            top = Math.max(0, top - pad);
            bottom = Math.min(page.getHeight() - 1, bottom + pad);

            // A cell can print on two lines: the address and the note often
            // do. Keep taking the lines under this one while they are still
            // inside the table and are not the next order's waybill.
            int lineHeight = Math.max(8, bottom - top - pad);
            List<Word> band = new ArrayList<>(line);
            int bottomInk = bottom - pad;
            for (int r = dataRow + 1; r < rows.size() && band.size() < line.size() * 4; r++) {
                List<Word> next = rows.get(r);
                int nTop = Integer.MAX_VALUE, nBottom = 0, inside = 0;
                boolean nextOrder = false;
                for (Word w : next) {
                    nTop = Math.min(nTop, w.top);
                    nBottom = Math.max(nBottom, w.bottom);
                    double x = w.cx();
                    if (x >= edges[ORDER.length] && x <= edges[0]) inside++;
                    if (x >= edges[1] && x <= edges[0]
                            && digitsOnly(strip(w.text)).length() >= 6) nextOrder = true;
                }
                if (inside < 2 || nextOrder) break;
                if (nTop - bottomInk > lineHeight) break;     // a blank band
                bottom = Math.min(page.getHeight() - 1, nBottom + pad);
                bottomInk = nBottom;
                band.addAll(next);
            }
            boolean multi = bottomInk - top > lineHeight * 1.6;
            this.band = band;

            // The three number columns are pinned to the numbers themselves:
            // the rightmost block of ink in the row is بوليصة الشحن, the next
            // is قيمة المستند, the next is عدد الكراطين. A width taken from
            // the printed form can be a few pixels out, and a few pixels is a
            // whole digit at this size.
            refineNumbers(page, top, bottom);

            java.util.Map<String, String> cells = new java.util.LinkedHashMap<>();
            this.cells = cells;
            for (int c = 0; c < ORDER.length; c++) {
                Col col = ORDER[c];
                if (col == Col.OTHER) continue;
                int right = (int) Math.round(edges[c]);
                int left = (int) Math.round(edges[c + 1]);
                if (right - left < 8) continue;
                boolean numeric = col == Col.WAYBILL || col == Col.VALUE
                        || col == Col.COUNT || col == Col.PHONE;
                String text;
                if (numeric) {
                    // the row was read once as words with positions: a number
                    // taken from those words is never cut by a slice edge
                    String fromWords = wordsIn(band, left, right, col);
                    if (fromWords != null && passes(fromWords, col)) {
                        text = fromWords;
                        if (fromWords.length() > 0) { cells.put(col.title, fromWords); continue; }
                    }
                    // each narrow number column is read on its own, enlarged,
                    // with a digits-only alphabet. A read that passes its
                    // shape is believed; one that does not is still used, so
                    // the rep corrects a digit instead of typing the field.
                    int kind = col == Col.WAYBILL ? 1 : col == Col.VALUE ? 2
                            : col == Col.COUNT ? 3 : 4;
                    text = readNumber(page, left, top, right, bottom,
                            col == Col.VALUE ? DIGITS_DOT : DIGITS, kind);
                    if (col == Col.WAYBILL && !SheetParser.validWaybill(text)) {
                        // the cell edge may have taken the last digit with it:
                        // read again with the neighbouring pixels included
                        int widen = Math.max(6, (right - left) / 8);
                        String again = readNumber(page,
                                Math.max(0, left - widen), top,
                                Math.min(page.getWidth() - 1, right + widen), bottom,
                                DIGITS, kind);
                        if (SheetParser.validWaybill(again)) text = again;
                        else if (again != null && digitsOnly(again).length() == 12) text = again;
                    }
                    if (text == null) {
                        String best = cellText(page, left, top, right, bottom, false,
                                col == Col.VALUE ? DIGITS_DOT : DIGITS, true, 4);
                        text = tidyNumber(best);
                        if (text == null) continue;   // nothing at all in this column
                        loose.add(col.title);
                    }
                } else {
                    text = cellText(page, left, top, right, bottom,
                            true, null, multi);
                }
                // the words of the same column, in case the cell came back empty
                if (text.trim().isEmpty()) {
                    List<Word> in = new ArrayList<>();
                    for (Word w : band) {
                        if (w.cx() >= left && w.cx() <= right) in.add(w);
                    }
                    Collections.sort(in, new Comparator<Word>() {
                        @Override
                        public int compare(Word a, Word b) {
                            return Float.compare(b.cx(), a.cx());
                        }
                    });
                    StringBuilder sb = new StringBuilder();
                    for (Word w : in) {
                        if (sb.length() > 0) sb.append(' ');
                        sb.append(strip(w.text));
                    }
                    text = sb.toString();
                }
                if (!text.trim().isEmpty()) cells.put(col.title, text);
            }
            applyMap(SheetParser.parseCells(cells), f);

            // how many lines carry content, so the rep knows what he is looking at
            int rowsWithText = 0;
            for (int r = dataRow; r < rows.size(); r++) {
                int withText = 0;
                for (Word w : rows.get(r)) {
                    double x = w.cx();
                    if (x >= edges[ORDER.length] && x <= edges[0]) withText++;
                }
                if (withText >= 2) rowsWithText++;
            }
            bandFields(f);
            totals(f);
            return rowsWithText;
        }

        /** «رقم الشحنة : …  اسم المستلم : …  التاريخ : …  المندوب : …» */
        private void bandFields(Fields f) {
            for (int r = 0; r < rows.size(); r++) {
                if (r == headerRow || r == dataRow) continue;
                List<Word> line = new ArrayList<>(rows.get(r));
                Collections.sort(line, new Comparator<Word>() {
                    @Override
                    public int compare(Word a, Word b) {
                        return Float.compare(b.cx(), a.cx());
                    }
                });
                for (int i = 0; i < line.size(); i++) {
                    Band b = bandOf(strip(line.get(i).text));
                    if (b == null) continue;
                    StringBuilder sb = new StringBuilder();
                    float conf = 0;
                    int n = 0;
                    for (int j = i + 1; j < line.size() && n < 6; j++) {
                        String t = strip(line.get(j).text);
                        if (t.isEmpty() || ":".equals(t)) continue;
                        if (bandOf(t) != null) break;
                        if (columnOf(t) >= 0) break;
                        sb.append(sb.length() > 0 ? " " : "").append(t);
                        conf += line.get(j).conf;
                        n++;
                        if (b == Band.DATE || b == Band.SHIPMENT) break;
                    }
                    if (sb.length() == 0) continue;
                    float c = n > 0 ? conf / n : -1;
                    String v = sb.toString().trim();
                    switch (b) {
                        case SHIPMENT:
                            if (f.shipment.isEmpty()) {
                                String d = bestRun(v, 12, 10, 16);
                                if (d != null) {
                                    f.shipment = d;
                                    f.cShipment = c;
                                }
                            }
                            break;
                        case RECIPIENT:
                            // the driver who received the shipment: offered as a
                            // quick pick for «اسم اللي سلّم», never the customer
                            if (f.driver.isEmpty() && AR.matcher(v).find() && v.length() >= 4) {
                                f.driver = v;
                                f.cDriver = c;
                            }
                            break;
                        case DATE: {
                            String d = dateOf(v);
                            if (f.date.isEmpty() && d != null) f.date = d;
                            break;
                        }
                        case COURIER:
                            if (f.rep.isEmpty() && AR.matcher(v).find() && v.length() >= 5) {
                                f.rep = v;
                                f.cRep = c;
                            }
                            break;
                        default:
                            break;
                    }
                }
            }
        }

        /** The totals line at the bottom: «اجمالي الصافي» and «اجمالي البوالص». */
        private void totals(Fields f) {
            for (int r = 0; r < rows.size(); r++) {
                List<Word> line = new ArrayList<>(rows.get(r));
                Collections.sort(line, new Comparator<Word>() {
                    @Override
                    public int compare(Word a, Word b) {
                        return Float.compare(b.cx(), a.cx());
                    }
                });
                for (int i = 0; i < line.size(); i++) {
                    String t = normalise(strip(line.get(i).text));
                    boolean net = t.contains("الصافي") || t.contains("الصافى");
                    boolean bills = t.contains("البوالص") || t.contains("بوالص");
                    boolean parcels = t.contains("الطرود") || t.contains("طرود");
                    if (!net && !bills && !parcels) continue;
                    String num = null;
                    for (int j = i + 1; j < line.size() && j <= i + 4; j++) {
                        String cand = strip(line.get(j).text);
                        if (normalise(cand).contains("الصافي") || normalise(cand).contains("بوالص")
                                || normalise(cand).contains("طرود")) continue;
                        if (DIGIT.matcher(normDigits(cand)).find()) {
                            num = cand;
                            break;
                        }
                    }
                    if (num == null) continue;
                    if (net && f.totalNet.isEmpty()) {
                        String m = moneyOf(num);
                        if (m != null) f.totalNet = m;
                    } else if (bills && f.totalBills.isEmpty()) {
                        String d = bestRun(num, 2, 1, 5);
                        if (d != null) f.totalBills = d;
                    } else if (parcels && f.totalParcels.isEmpty()) {
                        String d = bestRun(num, 2, 1, 6);
                        if (d != null) f.totalParcels = d;
                    }
                }
            }
        }
        /** Pins the three number columns to the numbers' own ink. */
        private void refineNumbers(Bitmap page, int top, int bottom) {
            int w = page.getWidth();
            int h = Math.max(1, bottom - top);
            int[] px = new int[w * h];
            try {
                page.getPixels(px, 0, w, top, 0, w, h);
            } catch (Throwable t) {
                return;
            }
            int[] cnt = new int[w];
            for (int y = 0; y < h; y++) {
                int base = y * w;
                for (int x = 0; x < w; x++) {
                    if (((px[base + x] >> 16) & 0xFF) < 150) cnt[x]++;
                }
            }
            for (int x = 0; x < w; x++) {
                if (cnt[x] > 0.85 * h) cnt[x] = 0;      // a printed rule, not a number
            }
            int[] starts = new int[128];
            int[] ends = new int[128];
            int n = 0, s = -1;
            for (int x = 0; x < w; x++) {
                boolean on = cnt[x] > 0;
                if (on && s < 0) s = x;
                else if (!on && s >= 0) {
                    if (x - s >= 6 && n < 128) { starts[n] = s; ends[n] = x; n++; }
                    s = -1;
                }
            }
            if (s >= 0 && n < 128) { starts[n] = s; ends[n] = w; n++; }
            // two pieces of one number are one block
            int m = 0;
            for (int i = 0; i < n; i++) {
                if (m > 0 && starts[i] - ends[m - 1] <= 8) ends[m - 1] = ends[i];
                else { starts[m] = starts[i]; ends[m] = ends[i]; m++; }
            }
            if (m < 3) return;
            double wayL = starts[m - 1], wayR = ends[m - 1];
            double valL = starts[m - 2], valR = ends[m - 2];
            double cntL = starts[m - 3], cntR = ends[m - 3];
            if (wayR - wayL < 40 || valR - valL < 20 || cntR - cntL < 6) return;
            edges[0] = Math.min(page.getWidth() - 1, wayR + 4);
            edges[1] = (wayL + valR) / 2.0;
            edges[2] = (valL + cntR) / 2.0;
            edges[3] = cntL - 4;
        }
    }


    private static List<List<Word>> groupLines(List<Word> words) {
        List<Word> sorted = new ArrayList<>(words);
        Collections.sort(sorted, new Comparator<Word>() {
            @Override
            public int compare(Word a, Word b) {
                return Integer.compare(a.top, b.top);
            }
        });
        List<List<Word>> lines = new ArrayList<>();
        for (Word w : sorted) {
            List<Word> target = null;
            for (int i = lines.size() - 1; i >= 0 && i >= lines.size() - 2; i--) {
                List<Word> line = lines.get(i);
                int top = Integer.MAX_VALUE, bottom = Integer.MIN_VALUE;
                for (Word x : line) {
                    top = Math.min(top, x.top);
                    bottom = Math.max(bottom, x.bottom);
                }
                float overlap = Math.min(bottom, w.bottom) - Math.max(top, w.top);
                if (overlap > Math.min(bottom - top, w.h) * 0.45f) {
                    target = line;
                    break;
                }
            }
            if (target == null) {
                target = new ArrayList<>();
                lines.add(target);
            }
            target.add(w);
        }
        return lines;
    }

    /**
     * Adds the numeric words the English pass found, where the Arabic pass has
     * no word of its own: the Arabic model reads names well and digits badly.
     */
    private static void addNumbers(List<Word> into, List<Word> engWords) {
        for (Word e : engWords) {
            String t = normDigits(strip(e.text));
            if (t.isEmpty() || !DIGIT.matcher(t).find()) continue;
            boolean dup = false;
            for (Word a : into) {
                if (Math.abs(a.cx() - e.cx()) < Math.max(12f, a.h * 0.9f)
                        && Math.abs(a.cy() - e.cy()) < Math.max(10f, a.h * 0.6f)) {
                    dup = true;
                    break;
                }
            }
            if (!dup) into.add(e);
        }
    }

    /** Copies the parser's answer into the fields. */
    private static void applyMap(java.util.Map<String, String> m, Fields f) {
        if (m == null) return;
        String v;
        if ((v = m.get(SheetParser.WAYBILL)) != null && f.waybill.isEmpty()) f.waybill = v;
        if ((v = m.get(SheetParser.VALUE)) != null && f.amount.isEmpty()) f.amount = v;
        if ((v = m.get(SheetParser.COUNT)) != null && f.cartons.isEmpty()) f.cartons = v;
        if ((v = m.get(SheetParser.NAME)) != null && f.name.isEmpty()) f.name = v;
        if ((v = m.get(SheetParser.AREA)) != null && f.area.isEmpty()) f.area = v;
        if ((v = m.get(SheetParser.ADDRESS)) != null && f.address.isEmpty()) f.address = v;
        if ((v = m.get(SheetParser.PHONE)) != null && f.phone.isEmpty()) f.phone = v;
        if ((v = m.get(SheetParser.PHONE2)) != null && f.phone2.isEmpty()) f.phone2 = v;
        if ((v = m.get(SheetParser.NOTES)) != null && f.notes.isEmpty()) f.notes = v;
    }

    /**
     * Reads one numeric column on its own: the narrow right-hand columns are
     * read badly inside a whole-row pass, so each one is cut out, enlarged,
     * and read with a digits-only alphabet. A read that does not look like the
     * field it belongs to is thrown away and tried again bigger, and a field
     * with no good read stays empty rather than wrong.
     */
    /**
     * The words of one column, taken from the row's single word-level read by
     * their x position. Nothing is cut: the column edges only have to be
     * roughly right, because a word is never split.
     */
    private static String wordsIn(List<Word> band, int left, int right, Col col) {
        if (band == null) return null;
        List<Word> in = new ArrayList<>();
        for (Word w : band) {
            double x = w.cx();
            if (x >= left - 4 && x <= right + 4) in.add(w);
        }
        if (in.isEmpty()) return null;
        java.util.Collections.sort(in, new java.util.Comparator<Word>() {
            @Override
            public int compare(Word a, Word b) {
                return Float.compare(b.cx(), a.cx());   // the sheet reads right to left
            }
        });
        StringBuilder sb = new StringBuilder();
        for (Word w : in) {
            String t = strip(w.text);
            if (t.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(t);
        }
        return sb.toString().trim();
    }

    /** Whether a read is the right shape for this column. */
    private static boolean passes(String value, Col col) {
        String v = value == null ? "" : value.trim();
        if (v.isEmpty()) return false;
        switch (col) {
            case WAYBILL: return SheetParser.validWaybill(v) || SheetParser.looseWaybill(v);
            case VALUE: return SheetParser.validValue(v);
            case COUNT: return SheetParser.validCount(v);
            case PHONE: return SheetParser.validPhone(v);
            default: return false;
        }
    }

    /**
     * The numbers of one customer row, taken from the row's own words by their
     * order on the page: the rightmost twelve-digit token is بوليصة الشحن, the
     * two-decimal token just to its left is قيمة المستند, the small integer
     * left of that is عدد الكراتين. No slice edge can cut a digit.
     */
    private static boolean numbersFromWords(List<Word> band, Fields f) {
        if (band == null || band.isEmpty()) return false;
        List<Word> line = new ArrayList<>(band);
        java.util.Collections.sort(line, new java.util.Comparator<Word>() {
            @Override
            public int compare(Word a, Word b) {
                return Float.compare(b.cx(), a.cx());   // right to left
            }
        });
        int waybillAt = -1;
        for (int i = 0; i < line.size(); i++) {
            String t = tidyNumber(strip(line.get(i).text));
            if (t != null && t.matches("\\d{12}")) { waybillAt = i; break; }
        }
        if (waybillAt < 0) {
            for (int i = 0; i < line.size(); i++) {
                String t = tidyNumber(strip(line.get(i).text));
                if (t != null && SheetParser.looseWaybill(t)) { waybillAt = i; break; }
            }
        }
        if (waybillAt < 0) return false;
        f.waybill = tidyNumber(strip(line.get(waybillAt).text));
        if (!SheetParser.validWaybill(f.waybill)) f.unsure.add("waybill");

        // the value: the nearest money-shaped token to the left
        for (int i = waybillAt + 1; i < line.size(); i++) {
            String money = SheetParser.moneyFrom(strip(line.get(i).text));
            if (money != null) {
                f.amount = money;
                return true;
            }
        }
        return true;
    }

    private static String readNumber(Bitmap page, int left, int top, int right, int bottom,
                                     String whitelist, int kind) {
        if (right - left < 6) return null;
        // The same cell is read six times — three zooms, plain and binarized —
        // and the reads vote. One bad pass cannot decide the field.
        java.util.List<String> candidates = new ArrayList<>();
        java.util.List<Integer> confs = new ArrayList<>();
        int[] scales = {4, 6, 8};
        for (int scale : scales) {
            for (int prep = 0; prep < 2; prep++) {
                String raw = cellText(page, left, top, right, bottom, false, whitelist,
                        true, scale, prep == 1);
                String cand = candidate(raw, kind);
                if (cand == null) continue;
                candidates.add(cand);
                confs.add(LAST_CONF);
            }
        }
        return SheetParser.bestRead(candidates, confs);
    }

    /** One read turned into a value of the right shape, or null. */
    private static String candidate(String raw, int kind) {
        if (raw == null) return null;
        if (kind == 2) return SheetParser.moneyFrom(raw);
        String d = tidyNumber(raw);
        if (d == null) return null;
        boolean ok;
        switch (kind) {
            case 1: ok = SheetParser.validWaybill(d); break;
            case 3: ok = SheetParser.validCount(d); break;
            default: ok = SheetParser.validPhone(d); break;
        }
        if (!ok && kind == 1 && SheetParser.looseWaybill(d)) {
            // no twelve-digit read yet: a looser one is still better than empty
            LOOSE_ONLY.set(Boolean.TRUE);
            return d;
        }
        return ok ? d : null;
    }

    /** Set when the last candidate only matched the looser waybill shape. */
    private static final ThreadLocal<Boolean> LOOSE_ONLY = new ThreadLocal<Boolean>();

    /** Strips everything a digits-only read should not have produced. */
    private static String tidyNumber(String text) {
        if (text == null) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c >= '0' && c <= '9') || c == '.' || c == ',' || c == '/') sb.append(c);
        }
        String out = sb.toString().replace("/", "").trim();
        return out.isEmpty() ? null : out;
    }

    /**
     * A number for one field: the column's own read when it has one, else the
     * reading from the row text, else whatever the column did manage to see.
     * The field is marked unsure when the value is not a clean read.
     */
    private static String settle(Layout layout, Col col, String key, String fallback,
                                 Fields f, String field) {
        String raw = layout.cells.get(col.title);
        String clean = raw == null || raw.trim().isEmpty() ? null : SheetParser.clean(key, raw);
        if (clean != null && !clean.isEmpty()) {
            if (layout.loose.contains(col.title)) f.unsure.add(field);
            return clean;
        }
        if (fallback != null && !fallback.isEmpty()) {
            f.unsure.add(field);
            return fallback;
        }
        return "";
    }

    /** The column's own read when it has one, otherwise empty. */
    private static String numberFromCell(Layout layout, Col col, String key, String fallback) {
        String raw = layout.cells.get(col.title);
        if (raw == null || raw.trim().isEmpty()) return "";
        String clean = SheetParser.clean(key, raw);
        return clean == null ? "" : clean;
    }

    /** The one or two mobiles written in the phone cell. */
    private static String[] splitPhones(String cell) {
        String[] out = {"", ""};
        if (cell == null) return out;
        String[] parts = cell.split(" / ");
        if (parts.length > 0) {
            String a = SheetParser.clean(SheetParser.PHONE, parts[0]);
            if (a != null && SheetParser.validPhone(a)) out[0] = a;
        }
        if (parts.length > 1) {
            String b = SheetParser.clean(SheetParser.PHONE, parts[1]);
            if (b != null && SheetParser.validPhone(b)) out[1] = b;
        }
        return out;
    }

    /** Takes a number from its own column read, when that read has one. */
    private static void takeCell(Layout layout, Col col, String key, Fields f) {
        String raw = layout.cells.get(col.title);
        if (raw == null || raw.trim().isEmpty()) return;
        String clean = SheetParser.clean(key, raw);
        if (clean == null) return;
        if (SheetParser.WAYBILL.equals(key)) f.waybill = clean;
        else if (SheetParser.VALUE.equals(key)) f.amount = clean;
        else if (SheetParser.COUNT.equals(key)) f.cartons = clean;
        else if (SheetParser.PHONE.equals(key)) f.phone = clean;
        else if (SheetParser.PHONE2.equals(key)) {
            // the phone cell often carries two numbers on two lines
            String[] parts = clean.split(" / ");
            if (parts.length > 1) { f.phone = parts[0]; f.phone2 = parts[1]; }
            else if (f.phone2.isEmpty() && !clean.equals(f.phone)) f.phone2 = clean;
        }
    }

    /** Whether a word could plausibly belong to this column at all. */
    private static boolean accepts(Col col, Word w) {
        String t = strip(w.text);
        if (t.isEmpty()) return false;
        String d = normDigits(t);
        boolean hasDigits = DIGIT.matcher(d).find();
        boolean hasArabic = AR.matcher(t).find();
        switch (col) {
            case WAYBILL:
                return hasDigits && !hasArabic && digitsOnly(t).length() >= 4;
            case VALUE:
            case COUNT:
            case PHONE:
            case LEADER:
                return hasDigits && !hasArabic;
            case NAME:
            case ADDRESS:
            case NOTES:
                return hasArabic;
            case AREA:
                // the area is short: a number, or one or two words
                return hasArabic ? t.length() <= 20 : hasDigits;
            default:
                return false;
        }
    }

    private static String digitsOnly(String s) {
        StringBuilder sb = new StringBuilder();
        String d = normDigits(s);
        for (int i = 0; i < d.length(); i++) {
            char c = d.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
        }
        return sb.toString();
    }

    private static float meanConf(List<Word> cell) {
        float sum = 0;
        int n = 0;
        for (Word w : cell) {
            if (w.conf <= 0) continue;
            sum += w.conf;
            n++;
        }
        return n == 0 ? -1 : sum / n;
    }

    private static void apply(Col col, String text, float conf, Fields f) {
        if (text == null || text.trim().isEmpty()) return;
        switch (col) {
            case WAYBILL: {
                String d = bestRun(text, 12, 10, 16);
                if (d != null && f.waybill.isEmpty()) {
                    f.waybill = d;
                    f.cWaybill = conf;
                }
                break;
            }
            case VALUE: {
                String m = moneyOf(text);
                if (m != null && f.amount.isEmpty()) {
                    f.amount = m;
                    f.cAmount = conf;
                }
                break;
            }
            case COUNT: {
                String d = bestRun(text, 1, 1, 4);
                if (d != null && f.cartons.isEmpty()) {
                    f.cartons = d;
                    f.cCartons = conf;
                }
                break;
            }
            case NAME: {
                String n = nameOf(text);
                if (n != null && f.name.isEmpty()) {
                    f.name = n;
                    f.cName = conf;
                }
                break;
            }
            case AREA: {
                String a = text.replaceAll("\\s+", " ").trim();
                // this printed column carries the title again on every line;
                // that is the form, not the customer's area
                if (normalise(a).contains("منطقه")) break;
                // the area is a short name or a number, never a paragraph
                if (!a.isEmpty() && a.length() <= 24 && f.area.isEmpty()) {
                    f.area = a;
                    f.cArea = conf;
                }
                break;
            }
            case ADDRESS: {
                String a = nameOf(text);
                if (a != null && f.address.isEmpty()) {
                    f.address = a;
                    f.cAddress = conf;
                }
                break;
            }
            case PHONE: {
                // the cell often carries two numbers for the same customer
                List<String> nums = new ArrayList<>();
                StringBuilder cur = new StringBuilder();
                String d = normDigits(text);
                for (int i = 0; i < d.length(); i++) {
                    char ch = d.charAt(i);
                    if (ch >= '0' && ch <= '9') {
                        cur.append(ch);
                    } else if (cur.length() > 0) {
                        if (cur.length() >= 10) nums.add(cur.toString());
                        cur.setLength(0);
                    }
                }
                if (cur.length() >= 10) nums.add(cur.toString());
                if (!nums.isEmpty() && f.phone.isEmpty()) {
                    StringBuilder sb = new StringBuilder();
                    for (String n : nums) {
                        if (sb.length() > 0) sb.append(" / ");
                        sb.append(phoneOf(n));
                    }
                    f.phone = sb.toString();
                    f.cPhone = conf;
                }
                break;
            }
            case NOTES: {
                String n = text.replaceAll("\\s+", " ").trim();
                if (n.length() >= 3 && f.notes.isEmpty()) {
                    f.notes = n;
                    f.cNotes = conf;
                }
                break;
            }
            default:
                break;
        }
    }

    /**
     * The digit run that best fits the field. A cell read on its own can still
     * pick up a stray digit from a printed rule, so a run that is too long is
     * trimmed at whichever end has the isolated digit, and the run closest to
     * the expected length wins.
     */
    private static String bestRun(String text, int want, int min, int max) {
        String d = normDigits(text);
        List<String> runs = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < d.length(); i++) {
            char c = d.charAt(i);
            if (c >= '0' && c <= '9') {
                cur.append(c);
            } else if (cur.length() > 0) {
                runs.add(cur.toString());
                cur.setLength(0);
            }
        }
        if (cur.length() > 0) runs.add(cur.toString());
        if (runs.isEmpty()) return null;
        String best = null;
        int bestScore = Integer.MAX_VALUE;
        for (String r : runs) {
            String cand = r;
            if (cand.length() > max) cand = cand.substring(cand.length() - max);
            if (cand.length() < min) continue;
            int score = Math.abs(cand.length() - want);
            if (score < bestScore) {
                bestScore = score;
                best = cand;
            }
        }
        return best;
    }

    /** Index of the printed column a title belongs to, or -1. */
    private static int columnOf(String t) {
        if (t == null || t.isEmpty()) return -1;
        String s = normalise(t);
        if (s.contains("ملاحظات")) return 7;
        if (s.contains("بوليصة") || s.contains("بوليصه")) return s.contains("ملاحظ") ? 7 : 0;
        if (s.contains("مستند") || s.contains("قيمة") || s.contains("قيمه")) return 1;
        if (s.startsWith("عدد") || s.equals("العدد") || s.contains("كراتين") || s.contains("كرتون")) return 2;
        if (s.equals("الاسم") || s.equals("اسم") || s.equals("الإسم") || s.contains("العميل")) return 3;
        if (s.contains("منطقه") || s.contains("منطقة")) return 4;
        if (s.contains("عنوان")) return 5;
        if (s.contains("تليفون") || s.contains("تلفون") || s.contains("هاتف")
                || s.contains("جوال") || s.contains("موبايل")) return 6;
        return -1;
    }

    private static Col colOf(String t) {
        if (t == null || t.isEmpty()) return Col.OTHER;
        String s = normalise(t);
        if (s.contains("ملاحظات")) return Col.NOTES;
        if (s.contains("ليدر") || s.contains("ليندر")) return Col.LEADER;
        if (s.contains("بوليصة") || s.contains("بوليصه")) {
            if (s.contains("ملاحظ")) return Col.NOTES;
            return Col.WAYBILL;
        }
        if (s.contains("مستند")) return Col.VALUE;
        if (s.contains("قيمة") || s.contains("القيمه") || s.contains("قيم")) return Col.VALUE;
        if (s.startsWith("عدد") || s.equals("العدد") || s.contains("القطع")
                || s.contains("كراتين") || s.contains("كرتون")) return Col.COUNT;
        if (s.contains("تليفون") || s.contains("تلفون") || s.contains("هاتف")
                || s.contains("جوال") || s.contains("موبايل")) return Col.PHONE;
        if (s.contains("عنوان")) return Col.ADDRESS;
        if (s.contains("منطقه") || s.contains("منطقة")) return Col.AREA;
        if (s.equals("الاسم") || s.equals("اسم") || s.contains("العميل")) return Col.NAME;
        return Col.OTHER;
    }

    private static Band bandOf(String t) {
        if (t == null || t.isEmpty()) return null;
        String s = normalise(t);
        if (s.contains("الشحنه") || s.equals("شحنه") || s.contains("رقمالشحنه")) return Band.SHIPMENT;
        if (s.contains("المستلم") || s.equals("مستلم")) return Band.RECIPIENT;
        if (s.contains("التاريخ") || s.equals("تاريخ")) return Band.DATE;
        if (s.contains("المندوب") || s.equals("مندوب")) return Band.COURIER;
        return null;
    }

    private static String moneyOf(String s) {
        String d = normDigits(s).replace(" ", "");
        Matcher m = MONEY.matcher(d);
        if (m.find()) {
            String raw = m.group();
            double v;
            if (raw.indexOf('.') >= 0) v = parse(raw.replace(",", ""));
            else v = parse(raw.replace(",", "."));
            if (v > 0) return String.format(Locale.US, "%.2f", v);
        }
        String digits = bestRun(d, 4, 1, 9);
        if (digits != null) {
            double v = parse(digits);
            if (v > 0) return String.format(Locale.US, "%.2f", v);
        }
        return null;
    }

    private static String nameOf(String text) {
        String t = text.replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) return null;
        if (!AR.matcher(t).find()) return null;
        if (t.length() < 3) return null;
        if (isLabel(t)) return null;
        return t;
    }

    private static String phoneOf(String digits) {
        if (digits.length() == 10 && digits.startsWith("1")) return "0" + digits;
        if (digits.length() == 12 && digits.startsWith("20")) return "0" + digits.substring(2);
        return digits;
    }

    private static String dateOf(String s) {
        String d = normDigits(s);
        Matcher m = Pattern.compile("(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})").matcher(d);
        if (m.find()) {
            return String.format(Locale.US, "%04d-%02d-%02d",
                    Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(3)));
        }
        m = Pattern.compile("(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{2,4})").matcher(d);
        if (m.find()) {
            int y = Integer.parseInt(m.group(3));
            if (y < 100) y += 2000;
            return String.format(Locale.US, "%04d-%02d-%02d", y,
                    Integer.parseInt(m.group(2)), Integer.parseInt(m.group(1)));
        }
        return null;
    }

    /* ==================== fallback: the whole picture as text ==================== */

    private static final class Num {
        final String s, d;
        final float conf;
        final int left;

        Num(String s, String d, float conf, int left) {
            this.s = s;
            this.d = d;
            this.conf = conf;
            this.left = left;
        }
    }

    /**
     * Used only when no table could be found: read the biggest, clearest
     * numbers and the longest Arabic run, the way earlier versions did.
     */
    private static void pick(List<Word> araWords, List<Word> engWords, Fields f) {
        List<Num> nums = numbers(engWords);

        Num phone = one(filter(nums, PHONE, 50));
        if (phone != null) {
            f.phone = phone.d.matches("1\\d{9}") ? "0" + phone.d : phone.d;
            f.cPhone = phone.conf;
        }

        List<Num> plain = new ArrayList<>();
        for (Num n : nums) {
            if (PLAIN_NUMBER.matcher(n.s).matches() && n.conf >= 50 && !n.d.equals(f.phone)) {
                plain.add(n);
            }
        }
        List<Num> five = new ArrayList<>();
        for (Num n : plain) if (n.s.length() == 5) five.add(n);
        Num wb = one(five.isEmpty() ? plain : five);
        if (wb != null) {
            f.waybill = wb.d;
            f.cWaybill = wb.conf;
        }

        Num money = one(filter(nums, MONEY, 50));
        if (money != null) {
            String raw = money.s;
            double v;
            if (raw.indexOf('.') >= 0) v = parse(raw.replace(",", ""));
            else v = parse(raw.replace(",", "."));
            if (v > 0) {
                f.amount = String.format(Locale.US, "%.2f", v);
                f.cAmount = money.conf;
            }
        }

        List<Word> ordered = new ArrayList<>(araWords);
        Collections.sort(ordered, new Comparator<Word>() {
            @Override
            public int compare(Word a, Word b) {
                return Integer.compare(b.left, a.left);   // right to left
            }
        });
        List<List<Word>> runs = new ArrayList<>();
        List<Word> cur = new ArrayList<>();
        for (Word w : ordered) {
            String t = strip(w.text);
            boolean ok = !t.isEmpty() && AR.matcher(t).find() && !DIGIT.matcher(t).find()
                    && !isLabel(t) && t.length() >= 2
                    && !(t.startsWith("ال") && t.length() >= 4 && w.conf < 75);
            if (ok) {
                cur.add(w);
            } else if (!cur.isEmpty()) {
                runs.add(cur);
                cur = new ArrayList<>();
            }
        }
        if (!cur.isEmpty()) runs.add(cur);
        List<Word> best = null;
        float bestConf = -1;
        for (List<Word> run : runs) {
            float sum = 0;
            for (Word w : run) sum += w.conf;
            float mean = sum / run.size();
            if (best == null || run.size() > best.size()
                    || (run.size() == best.size() && mean > bestConf)) {
                best = run;
                bestConf = mean;
            }
        }
        if (best != null && bestConf >= 55) {
            StringBuilder sb = new StringBuilder();
            for (Word w : best) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(strip(w.text));
            }
            f.name = sb.toString();
            f.cName = bestConf;
        }
    }

    private static double parse(String s) {
        try {
            return Double.parseDouble(s);
        } catch (Exception e) {
            return -1;
        }
    }

    private static List<Num> numbers(List<Word> ws) {
        List<Num> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Word w : ws) {
            String s = normDigits(strip(w.text));
            if (s.isEmpty() || !NUMERIC_TOKEN.matcher(s).matches()) continue;
            StringBuilder digits = new StringBuilder();
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c >= '0' && c <= '9') digits.append(c);
            }
            if (digits.length() == 0 || digits.length() > 12) continue;
            if (!PLAIN_NUMBER.matcher(s).matches() && !MONEY.matcher(s).matches()
                    && !PHONE.matcher(s).matches()) continue;
            if (seen.contains(s)) continue;
            seen.add(s);
            out.add(new Num(s, digits.toString(), w.conf, w.left));
        }
        return out;
    }

    private static List<Num> filter(List<Num> nums, Pattern p, float minConf) {
        List<Num> out = new ArrayList<>();
        for (Num n : nums) {
            String probe = p == PHONE ? n.d : n.s;
            if (p.matcher(probe).matches() && n.conf >= minConf) out.add(n);
        }
        return out;
    }

    /** The clearest candidate, or nothing when a rival is just as plausible. */
    private static Num one(List<Num> cands) {
        if (cands.isEmpty()) return null;
        Collections.sort(cands, new Comparator<Num>() {
            @Override
            public int compare(Num a, Num b) {
                return Float.compare(b.conf, a.conf);
            }
        });
        Num best = cands.get(0);
        for (int i = 1; i < cands.size(); i++) {
            Num o = cands.get(i);
            if (!o.d.equals(best.d) && Math.abs(o.conf - best.conf) < 8) return null;
        }
        return best;
    }

    /* ==================== text helpers ==================== */

    private static final String TRIM = " .،,:;()[]{}\"'«»-|_/\\#*+=~`<>";

    private static String strip(String s) {
        if (s == null) return "";
        int a = 0, b = s.length();
        while (a < b && TRIM.indexOf(s.charAt(a)) >= 0) a++;
        while (b > a && TRIM.indexOf(s.charAt(b - 1)) >= 0) b--;
        return s.substring(a, b);
    }

    /** Letters only, no diacritics, ta-marbuta folded, for label matching. */
    private static String normalise(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\u0629') c = '\u0647';              // ة -> ه
            if (c == '\u0649') c = '\u064A';              // ى -> ي
            if (c >= '\u064B' && c <= '\u0652') continue;  // harakat
            if (c == '\u0640') continue;                   // tatweel
            if (c == ' ' || c == '\u00A0') continue;
            sb.append(c);
        }
        return sb.toString();
    }

    private static String normDigits(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\u0660': sb.append('0'); break;
                case '\u0661': sb.append('1'); break;
                case '\u0662': sb.append('2'); break;
                case '\u0663': sb.append('3'); break;
                case '\u0664': sb.append('4'); break;
                case '\u0665': sb.append('5'); break;
                case '\u0666': sb.append('6'); break;
                case '\u0667': sb.append('7'); break;
                case '\u0668': sb.append('8'); break;
                case '\u0669': sb.append('9'); break;
                case '\u066B': sb.append('.'); break;
                case '\u060C': sb.append(','); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    /** "المبلة" is a misread "المبلغ": only an article-led word can be a label. */
    private static boolean isLabel(String t) {
        if (LABELS.contains(t)) return true;
        if (!t.startsWith("ال") || t.length() < 4) return false;
        for (String lab : LABELS) {
            if (lab.length() >= 4 && Math.abs(lab.length() - t.length()) <= 1
                    && distance(t, lab) <= 1) return true;
        }
        return false;
    }

    private static int distance(String a, String b) {
        if (a.equals(b)) return 0;
        if (Math.abs(a.length() - b.length()) > 3) return 9;
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = cur;
            cur = tmp;
        }
        return prev[b.length()];
    }

    private static void close(java.io.Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (Exception ignored) {
            }
        }
    }
}
