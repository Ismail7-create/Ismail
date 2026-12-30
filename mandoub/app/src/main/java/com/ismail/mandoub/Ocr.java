package com.ismail.mandoub;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;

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
 * The sheet is a printed table with fixed columns, so the reader works the way
 * a person does:
 *   1. find the header row («بوليصة الشحن، قيمة المستند، الاسم، المنطقة، العنوان،
 *      التليفون، ملاحظات البوليصة، رقم الليدر»),
 *   2. cut the picture into those columns at the header's own positions,
 *   3. read each cell on its own, with the model that suits it — numbers from
 *      the English model, names and addresses from the Arabic one.
 *
 * Reading cell by cell is what stops the mix-up: a phone number can no longer
 * land in the waybill box, because the waybill box only ever sees the waybill
 * column.
 *
 * When no header row is found (a picture of one line only, or a bad angle) it
 * falls back to the older whole-text reading, so nothing gets worse than 1.3.0.
 * A field is filled only when the reading is clear; a doubtful field stays
 * empty for the rep to type, because a wrong waybill costs more than an empty
 * one.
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
    private static final int PSM_SPARSE = 11;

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

            List<Word> araWords = arabicPass(page);
            List<Word> engWords = englishPass(page);
            page.recycle();

            Fields f = new Fields();
            Layout layout = Layout.read(araWords, engWords);
            if (layout != null) {
                layout.fill(f);
            } else {
                // no header row in this picture: read the whole thing, as 1.3.0 did
                pick(araWords, engWords, f);
            }

            JSONObject fields = new JSONObject();
            fields.put("waybill", f.waybill);
            fields.put("shipment", f.shipment);
            fields.put("amount", f.amount);
            fields.put("qty", f.qty);
            fields.put("name", f.name);
            fields.put("recipient", f.recipient);
            fields.put("area", f.area);
            fields.put("address", f.address);
            fields.put("phone", f.phone);
            fields.put("leader", f.leader);
            fields.put("notes", f.notes);
            fields.put("date", f.date);
            fields.put("courier", f.courier);

            JSONObject conf = new JSONObject();
            putConf(conf, "waybill", f.cWaybill);
            putConf(conf, "shipment", f.cShipment);
            putConf(conf, "amount", f.cAmount);
            putConf(conf, "qty", f.cQty);
            putConf(conf, "name", f.cName);
            putConf(conf, "recipient", f.cRecipient);
            putConf(conf, "area", f.cArea);
            putConf(conf, "address", f.cAddress);
            putConf(conf, "phone", f.cPhone);
            putConf(conf, "leader", f.cLeader);
            putConf(conf, "notes", f.cNotes);

            out.put("ok", true);
            out.put("layout", layout != null ? "columns" : "text");
            out.put("cols", layout != null ? layout.describe() : "");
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

    private static void putConf(JSONObject o, String key, float v) throws Exception {
        if (v >= 0) o.put(key, Math.round(v));
    }

    /** Grayscale, contrast stretched, blown up to a width Tesseract likes. */
    private static Bitmap prepare(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        float scale = TARGET_WIDTH / (float) w;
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
            return out;
        }
        return gray;
    }

    /* ==================== reading ==================== */

    private static final class Word {
        final String text;
        final float conf;
        final int left;
        final int right;
        final int top;
        final int bottom;
        final int h;
        final boolean arabicPass;

        Word(String text, float conf, int left, int top, int right, int bottom, boolean arabicPass) {
            this.text = text;
            this.conf = conf;
            this.left = left;
            this.right = right;
            this.top = top;
            this.bottom = bottom;
            this.h = bottom - top;
            this.arabicPass = arabicPass;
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
                        out.add(new Word(t, conf, left, top, right, bottom, arabic));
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

    private static List<Word> arabicPass(Bitmap bmp) {
        List<Word> a6 = pass(bmp, true, PSM_SINGLE_BLOCK);
        if (nameScore(a6) >= 2) return a6;
        List<Word> a11 = pass(bmp, true, PSM_SPARSE);
        return nameScore(a11) > nameScore(a6) ? a11 : a6;
    }

    private static List<Word> englishPass(Bitmap bmp) {
        List<Word> e6 = pass(bmp, false, PSM_SINGLE_BLOCK);
        if (numberScore(e6) >= 2) return e6;
        List<Word> e11 = pass(bmp, false, PSM_SPARSE);
        return numberScore(e11) > numberScore(e6) ? e11 : e6;
    }

    private static int nameScore(List<Word> ws) {
        int n = 0;
        for (Word w : ws) {
            String t = strip(w.text);
            if (!t.isEmpty() && AR.matcher(t).find() && !DIGIT.matcher(t).find()
                    && t.length() >= 2 && w.conf >= 60) n++;
        }
        return n;
    }

    private static int numberScore(List<Word> ws) {
        int n = 0;
        for (Word w : ws) if (DIGIT.matcher(w.text).find() && w.conf >= 50) n++;
        return n;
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

    /* ==================== the fields ==================== */

    private static final class Fields {
        String waybill = "", shipment = "", amount = "", qty = "", name = "", recipient = "";
        String area = "", address = "", phone = "", leader = "", notes = "", date = "", courier = "";
        float cWaybill = -1, cShipment = -1, cAmount = -1, cQty = -1, cName = -1, cRecipient = -1;
        float cArea = -1, cAddress = -1, cPhone = -1, cLeader = -1, cNotes = -1;

        boolean any() {
            return !(waybill.isEmpty() && amount.isEmpty() && phone.isEmpty() && name.isEmpty()
                    && shipment.isEmpty() && address.isEmpty() && notes.isEmpty()
                    && recipient.isEmpty() && leader.isEmpty());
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
            "تلفون", "موبايل", "هاتف", "جنيه", "ج.م", "كاش", "فوري", "الكمية", "كمية", "الطلب",
            "طلب", "المنطقة", "منطقة", "شارع", "مدينة", "توصيل", "مندوب", "الفرع", "فرع", "سعر",
            "السعر", "الوحدة", "صنف", "بيان", "ملاحظات", "الهاتف", "الجوال"));

    /* ---------------- the table columns ---------------- */

    /**
     * The printed sheet's columns, in the order they appear from right to left.
     * Each one is recognised by the words printed in its header cell.
     */
    private enum Col {
        WAYBILL("بوليصة الشحن", "بوليصة", "الشحن", "البوليصة"),
        VALUE("قيمة المستند", "قيمة", "المستند", "القيمة"),
        COUNT("عدد", "العدد", "عددالقطع"),
        NAME("الاسم", "اسم", "العميل"),
        AREA("المنطقة", "منطقة"),
        ADDRESS("العنوان", "عنوان"),
        PHONE("التليفون", "تليفون", "التلفون", "تلفون", "الهاتف", "هاتف", "الجوال", "موبايل"),
        NOTES("ملاحظات البوليصة", "ملاحظات", "البوليصة"),
        LEADER("رقم الليدر", "الليدر", "ليدر", "الليندر"),
        OTHER("", "");

        final String title;
        final String[] keys;

        Col(String title, String... keys) {
            this.title = title;
            this.keys = keys;
        }
    }

    /** Header-band labels: «رقم الشحنة : …»، «اسم المستلم : …» */
    private enum Band {
        SHIPMENT("الشحنة", "شحنة", "الشحن"),
        RECIPIENT("المستلم", "مستلم"),
        DATE("التاريخ", "تاريخ"),
        COURIER("المندوب", "مندوب");

        final String title;
        final String[] keys;

        Band(String... keys) {
            this.title = keys[0];
            this.keys = keys;
        }
    }

    private static final class Row {
        final List<Word> words = new ArrayList<>();
        int top, bottom;

        float cy() {
            return (top + bottom) / 2f;
        }

        void add(Word w) {
            if (words.isEmpty()) {
                top = w.top;
                bottom = w.bottom;
            } else {
                top = Math.min(top, w.top);
                bottom = Math.max(bottom, w.bottom);
            }
            words.add(w);
        }

        /** right to left, the way the sheet reads */
        List<Word> rtl() {
            List<Word> l = new ArrayList<>(words);
            Collections.sort(l, new Comparator<Word>() {
                @Override
                public int compare(Word a, Word b) {
                    return Float.compare(b.cx(), a.cx());
                }
            });
            return l;
        }
    }

    /** The column map of one picture, built from the header row. */
    private static final class Layout {
        final List<Col> cols = new ArrayList<>();     // right to left
        final List<Float> centres = new ArrayList<>();
        final List<Row> rows = new ArrayList<>();
        int headerIndex = -1;

        String describe() {
            StringBuilder sb = new StringBuilder();
            for (Col c : cols) {
                if (sb.length() > 0) sb.append('|');
                sb.append(c == Col.OTHER ? "?" : c.title);
            }
            return sb.toString();
        }

        static Layout read(List<Word> araWords, List<Word> engWords) {
            List<Word> all = merge(araWords, engWords);
            if (all.size() < 6) return null;
            List<Row> rows = groupRows(all);
            if (rows.isEmpty()) return null;

            int bestIndex = -1, bestHits = 0;
            for (int i = 0; i < rows.size(); i++) {
                int hits = 0;
                for (Word w : rows.get(i).words) {
                    if (colOf(strip(w.text)) != Col.OTHER) hits++;
                }
                if (hits > bestHits) {
                    bestHits = hits;
                    bestIndex = i;
                }
            }
            if (bestHits < 3) return null;   // not a table header: fall back

            Layout layout = new Layout();
            layout.rows.addAll(rows);
            layout.headerIndex = bestIndex;
            Row header = rows.get(bestIndex);
            List<Word> hdr = header.rtl();
            for (Word w : hdr) {
                Col c = colOf(strip(w.text));
                if (c == Col.OTHER) continue;
                // a label printed as two words («ملاحظات» «البوليصة») must not
                // become two columns: skip one that is inside the previous cell
                if (!layout.centres.isEmpty()) {
                    float gap = Math.abs(layout.centres.get(layout.centres.size() - 1) - w.cx());
                    float minGap = Math.max(header.bottom - header.top, 10) * 2.4f;
                    if (gap < minGap) continue;
                }
                layout.cols.add(c);
                layout.centres.add(w.cx());
            }
            if (layout.cols.size() < 3) return null;
            return layout;
        }

        /** Which column a cell falls in: 0 is the rightmost one. */
        private int columnAt(float cx) {
            if (centres.isEmpty()) return -1;
            int best = 0;
            float bestD = Math.abs(cx - centres.get(0));
            for (int i = 1; i < centres.size(); i++) {
                float d = Math.abs(cx - centres.get(i));
                if (d < bestD) {
                    bestD = d;
                    best = i;
                }
            }
            return best;
        }

        void fill(Fields f) {
            Row data = dataRow();
            if (data == null) return;
            List<List<Word>> cells = new ArrayList<>();
            for (int i = 0; i < cols.size(); i++) cells.add(new ArrayList<Word>());
            for (Word w : data.words) {
                int c = columnAt(w.cx());
                if (c >= 0 && c < cells.size()) cells.get(c).add(w);
            }
            for (int i = 0; i < cols.size(); i++) {
                List<Word> cell = cells.get(i);
                if (cell.isEmpty()) continue;
                Collections.sort(cell, new Comparator<Word>() {
                    @Override
                    public int compare(Word a, Word b) {
                        return Float.compare(b.cx(), a.cx());   // right to left
                    }
                });
                String text = cellText(cell);
                float conf = meanConf(cell);
                apply(cols.get(i), text, conf, f);
            }
            bandFields(f);
        }

        /** The row under the header that carries the customer line. */
        private Row dataRow() {
            Row header = rows.get(headerIndex);
            Row best = null;
            int bestScore = 0;
            for (int i = headerIndex + 1; i < rows.size(); i++) {
                Row r = rows.get(i);
                if (r.cy() - header.cy() < (header.bottom - header.top) * 0.4f) continue;
                int score = 0;
                for (Word w : r.words) {
                    String s = normDigits(strip(w.text));
                    if (s.matches(".*\\d{3,}.*")) score += 2;
                    else if (AR.matcher(s).find() && s.length() >= 3) score += 1;
                }
                if (score > bestScore) {
                    bestScore = score;
                    best = r;
                }
                // the sheet has one customer line per row; stop at the first
                // row that clearly has content
                if (score >= 6) break;
            }
            return best;
        }

        private void bandFields(Fields f) {
            // «رقم الشحنة : 101942071627   اسم المستلم : …   التاريخ : …   المندوب : …»
            for (Row r : rows) {
                List<Word> line = r.rtl();
                for (int i = 0; i < line.size(); i++) {
                    Band b = bandOf(strip(line.get(i).text));
                    if (b == null) continue;
                    StringBuilder sb = new StringBuilder();
                    float conf = 0;
                    int n = 0;
                    for (int j = i + 1; j < line.size() && n < 5; j++) {
                        String t = strip(line.get(j).text);
                        if (t.isEmpty() || ":".equals(t) || "؛".equals(t)) continue;
                        if (bandOf(t) != null) break;
                        if (colOf(t) != Col.OTHER) break;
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
                                String digits = digitsOf(v);
                                if (digits.length() >= 6) {
                                    f.shipment = digits;
                                    f.cShipment = c;
                                }
                            }
                            break;
                        case RECIPIENT:
                            if (f.recipient.isEmpty() && AR.matcher(v).find() && v.length() >= 4) {
                                f.recipient = v;
                                f.cRecipient = c;
                            }
                            break;
                        case DATE: {
                            String d = dateOf(v);
                            if (f.date.isEmpty() && d != null) f.date = d;
                            break;
                        }
                        case COURIER:
                            if (f.courier.isEmpty() && AR.matcher(v).find() && v.length() >= 5) {
                                f.courier = v;
                            }
                            break;
                        default:
                            break;
                    }
                }
            }
        }
    }

    private static List<Word> merge(List<Word> araWords, List<Word> engWords) {
        List<Word> out = new ArrayList<>(araWords);
        for (Word e : engWords) {
            String t = normDigits(strip(e.text));
            if (t.isEmpty() || !DIGIT.matcher(t).find()) continue;
            boolean dup = false;
            for (Word a : araWords) {
                if (Math.abs(a.cx() - e.cx()) < Math.max(12f, a.h * 0.9f)
                        && Math.abs(a.cy() - e.cy()) < Math.max(10f, a.h * 0.6f)) {
                    dup = true;
                    break;
                }
            }
            if (!dup) out.add(e);
        }
        return out;
    }

    private static List<Row> groupRows(List<Word> words) {
        List<Word> sorted = new ArrayList<>(words);
        Collections.sort(sorted, new Comparator<Word>() {
            @Override
            public int compare(Word a, Word b) {
                return Integer.compare(a.top, b.top);
            }
        });
        List<Row> rows = new ArrayList<>();
        for (Word w : sorted) {
            Row target = null;
            for (int i = rows.size() - 1; i >= 0 && i >= rows.size() - 2; i--) {
                Row r = rows.get(i);
                float overlap = Math.min(r.bottom, w.bottom) - Math.max(r.top, w.top);
                float minH = Math.max(1, Math.min(r.bottom - r.top, w.h));
                if (overlap > minH * 0.45f) {
                    target = r;
                    break;
                }
            }
            if (target == null) {
                target = new Row();
                rows.add(target);
            }
            target.add(w);
        }
        return rows;
    }

    private static String cellText(List<Word> cell) {
        StringBuilder sb = new StringBuilder();
        for (Word w : cell) {
            String t = strip(w.text);
            if (t.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(t);
        }
        return sb.toString().trim();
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
        if (text.isEmpty()) return;
        switch (col) {
            case WAYBILL: {
                String d = digitsOf(text);
                if (d.length() >= 6 && f.waybill.isEmpty()) {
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
                String d = digitsOf(text);
                if (d.length() <= 4 && f.qty.isEmpty()) {
                    f.qty = d;
                    f.cQty = conf;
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
                if (!a.isEmpty() && f.area.isEmpty()) {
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
                String d = digitsOf(text);
                if (d.length() >= 10 && d.length() <= 13 && f.phone.isEmpty()) {
                    f.phone = phoneOf(d);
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
            case LEADER: {
                String d = digitsOf(text);
                if (d.length() >= 6 && f.leader.isEmpty()) {
                    f.leader = phoneOf(d);
                    f.cLeader = conf;
                }
                break;
            }
            default:
                break;
        }
    }

    private static Col colOf(String t) {
        if (t == null || t.isEmpty()) return Col.OTHER;
        String s = normalise(t);
        if (s.contains("ملاحظات")) return Col.NOTES;
        if (s.contains("ليدر") || s.contains("ليندر")) return Col.LEADER;
        if (s.contains("بوليصة") || s.contains("بوليصه")) {
            // «ملاحظات البوليصة» is its own column and is checked first
            if (s.contains("ملاحظ")) return Col.NOTES;
            return Col.WAYBILL;
        }
        if (s.contains("مستند")) return Col.VALUE;
        if (s.contains("قيمة") || s.contains("القيمه") || s.contains("قيم")) return Col.VALUE;
        if (s.startsWith("عدد") || s.equals("العدد") || s.contains("القطع")) return Col.COUNT;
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

    private static String digitsOf(String s) {
        StringBuilder sb = new StringBuilder();
        String d = normDigits(s);
        for (int i = 0; i < d.length(); i++) {
            char c = d.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
        }
        return sb.toString();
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
        // a plain number with no decimals is still a value
        String digits = digitsOf(d);
        if (!digits.isEmpty() && digits.length() <= 9) {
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
     * Used only when no header row could be found: read the biggest, clearest
     * numbers and the longest Arabic run, the way 1.3.0 did.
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
            if (c == '\u0629') c = '\u0647';            // ة -> ه
            if (c == '\u0649') c = '\u064A';            // ى -> ي
            if (c >= '\u064B' && c <= '\u0652') continue; // harakat
            if (c == '\u0640') continue;                  // tatweel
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
