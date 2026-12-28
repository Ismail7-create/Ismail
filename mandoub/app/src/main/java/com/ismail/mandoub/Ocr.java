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
 * Reading one customer line out of the strip the rep cut.
 *
 * Everything happens on the phone: two Tesseract models travel inside the APK
 * (assets/tessdata/ara.traineddata and eng.traineddata), are copied into the
 * app's private folder once, and are used offline.
 *
 * Two passes, because one is not enough:
 *   - the Arabic model reads the customer's name (and the printed labels),
 *     but it drops the leading digits of a number;
 *   - the English model reads the numbers (waybill, amount, phone).
 *
 * A field is only filled when the reading is clear. When two numbers could
 * both be the waybill, or a number is read with low confidence, the field
 * stays empty and the rep types it: a wrong waybill costs more than an empty
 * one.
 */
final class Ocr {

    /** Where the two models are unpacked: <filesDir>/ocr/tessdata/*.traineddata */
    private static final String DATA_DIR = "ocr";
    private static final String ASSET_DIR = "tessdata";
    private static final String[] LANGS = {"ara", "eng"};

    /** The strip is blown up to this width before reading; Tesseract likes big text. */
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

            Fields f = pick(araWords, engWords);
            out.put("ok", true);
            out.put("waybill", f.waybill);
            out.put("amount", f.amount);
            out.put("phone", f.phone);
            out.put("name", f.name);
            JSONObject conf = new JSONObject();
            if (f.cWaybill >= 0) conf.put("waybill", Math.round(f.cWaybill));
            if (f.cAmount >= 0) conf.put("amount", Math.round(f.cAmount));
            if (f.cPhone >= 0) conf.put("phone", Math.round(f.cPhone));
            if (f.cName >= 0) conf.put("name", Math.round(f.cName));
            out.put("conf", conf);
            out.put("raw", join(araWords));
            out.put("ms", System.currentTimeMillis() - started);
            out.put("found", !(f.waybill.isEmpty() && f.amount.isEmpty()
                    && f.phone.isEmpty() && f.name.isEmpty()));
        } catch (Throwable t) {
            try {
                out.put("ok", false);
                out.put("error", String.valueOf(t.getMessage()));
            } catch (Exception ignored) {
            }
        }
        return out;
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
        final int top;
        final int h;

        Word(String text, float conf, int left, int top, int h) {
            this.text = text;
            this.conf = conf;
            this.left = left;
            this.top = top;
            this.h = h;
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
                        int hh = box != null && box.length >= 4 ? (box[3] - box[1]) : 10;
                        out.add(new Word(t, conf, left, top, hh));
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
        String waybill = "", amount = "", phone = "", name = "";
        float cWaybill = -1, cAmount = -1, cPhone = -1, cName = -1;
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

    private static Fields pick(List<Word> araWords, List<Word> engWords) {
        Fields f = new Fields();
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
            if (raw.indexOf('.') >= 0) {
                v = parse(raw.replace(",", ""));
            } else {
                v = parse(raw.replace(",", "."));
            }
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
        return f;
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
