package com.ismail.mandoub;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns what the reader saw into the sheet's fields.
 *
 * This class is deliberately plain Java: no Android, no Tesseract, no file
 * access. The reading (which is the slow, device-only part) hands it text —
 * either one cell at a time, or the whole sheet as one flow — and it answers
 * with the fields. That is what makes it testable on a computer:
 *
 *   javac -d /tmp/out SheetParser.java SheetParserTest.java && java -cp /tmp/out SheetParserTest
 *
 * The sheet is the same printed form every morning, so the columns have a fixed
 * order, right to left:
 *
 *   بوليصة الشحن | قيمة المستند | عدد الكراتين | الإسم | المنطقة | العنوان |
 *   التليفون | ملاحظات البوليصة | (three small trailing columns)
 *
 * Two ways in:
 *   - parseCells(): one text per column, from the cell-by-cell reading. The
 *     column is already known, so each value is only cleaned.
 *   - parseFlow(): the whole sheet as one flow of words, when the cell reading
 *     could not place the columns. It finds the printed titles, then walks the
 *     words after them in the sheet's own order.
 */
final class SheetParser {

    static final String WAYBILL = "waybill";
    static final String VALUE = "value";
    static final String COUNT = "count";
    static final String NAME = "name";
    static final String AREA = "area";
    static final String ADDRESS = "address";
    static final String PHONE = "phone";
    static final String PHONE2 = "phone2";
    static final String NOTES = "notes";
    static final String LEADER = "leader";

    /** The printed titles, right to left, in the order the form prints them. */
    private static final String[] TITLES = {
            "بوليصة الشحن", "قيمة المستند", "عدد الكراتين", "الإسم", "الاسم",
            "المنطقة", "العنوان", "التليفون", "ملاحظات البوليصة"
    };
    private static final String[] KEYS = {
            WAYBILL, VALUE, COUNT, NAME, NAME, AREA, ADDRESS, PHONE, NOTES
    };

    private SheetParser() {
    }

    /* ==================== one cell at a time ==================== */

    /**
     * Cleans each cell by its own type. The map may hold the sheet's titles as
     * keys ("بوليصة الشحن") or the short keys ("waybill"); both work.
     */
    static Map<String, String> parseCells(Map<String, String> cells) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : cells.entrySet()) {
            String key = keyOf(e.getKey());
            if (key == null) continue;
            String value = clean(key, e.getValue());
            if (value == null || value.isEmpty()) continue;
            if (PHONE.equals(key) && value.contains(" / ")) {
                String[] parts = value.split(" / ");
                if (!out.containsKey(PHONE)) out.put(PHONE, parts[0]);
                if (parts.length > 1 && !out.containsKey(PHONE2)) out.put(PHONE2, parts[1]);
                continue;
            }
            if (!out.containsKey(key)) out.put(key, value);
        }
        String area = out.get(AREA);
        String name = out.get(NAME);
        if (area != null && name != null) {
            String stripped = stripWord(name, area);
            if (stripped != null) out.put(NAME, stripped);
        }
        return out;
    }

    /** The name without the area word the reader glued onto its end. */
    static String stripWord(String name, String area) {
        if (name == null || area == null) return name;
        String a = normalise(area.trim());
        if (a.isEmpty()) return name;
        String[] parts = name.split(" ");
        StringBuilder keep = new StringBuilder();
        for (String part : parts) {
            if (normalise(part).equals(a)) continue;
            if (keep.length() > 0) keep.append(' ');
            keep.append(part);
        }
        String cleaned = keep.toString().trim();
        return cleaned.isEmpty() ? name : cleaned;
    }

    /** Cleans one value for a known column. Returns null when nothing usable. */
    static String clean(String key, String raw) {
        if (raw == null) return null;
        String t = raw.replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) return null;
        if (WAYBILL.equals(key)) return waybillOf(t);
        if (VALUE.equals(key)) return moneyOf(t);
        if (COUNT.equals(key)) return countOf(t);
        if (NAME.equals(key)) return nameOf(t);
        if (AREA.equals(key)) return areaOf(t);
        if (ADDRESS.equals(key)) return addressOf(t);
        if (PHONE.equals(key)) return phoneOf(t);
        if (NOTES.equals(key)) return notesOf(t);
        if (LEADER.equals(key)) return leaderOf(t);
        return t;
    }

    /* ==================== the whole sheet as one flow ==================== */

    /**
     * Reads the sheet from one flow of words, using the printed titles as the
     * guide: everything after the last title is the first customer line, in the
     * form's own order.
     */
    static Map<String, String> parseFlow(String sheetText) {
        Map<String, String> out = new LinkedHashMap<>();
        if (sheetText == null) return out;
        List<String> words = split(sheetText);
        int start = afterTitles(words);
        if (start < 0) start = 0;
        // «عدد 1» is often read inside the header line itself
        for (int k = 0; k + 1 < start; k++) {
            if (normalise(words.get(k)).startsWith("عدد")
                    && isDigits(words.get(k + 1))
                    && digitsOf(words.get(k + 1)).length() <= 3) {
                out.put(COUNT, digitsOf(words.get(k + 1)));
                break;
            }
        }
        List<String> flow = words.subList(start, words.size());
        if (flow.isEmpty()) return out;

        int i = 0;
        // 1. the waybill: the first run of digits long enough to be one
        for (; i < flow.size(); i++) {
            String w = flow.get(i);
            if (isDigits(w) && digitsOf(w).length() >= 6) {
                out.put(WAYBILL, waybillOf(w));
                i++;
                break;
            }
            if (isDecimal(w)) break;              // the value comes first
            if (isArabic(w) && i > 2) break;      // the numbers are not there
        }

        // 2. the value: the first decimal number
        for (; i < flow.size(); i++) {
            String w = flow.get(i);
            if (isDecimal(w)) {
                out.put(VALUE, moneyOf(w));
                i++;
                break;
            }
            if (isArabic(w) && i > 2) break;
        }

        // 3. the carton count: the next small integer. The count column is
        // narrow, so the OCR often glues a digit from the cell beside it onto
        // the number («14» where the sheet says «1»): keep one digit, and the
        // column read (when there is one) overrules this guess.
        for (; i < flow.size(); i++) {
            String w = flow.get(i);
            if (isDigits(w) && digitsOf(w).length() <= 3) {
                String d = digitsOf(w);
                if (d.length() > 1) d = d.substring(0, 1);
                out.put(COUNT, countOf(d));
                i++;
                break;
            }
            if (isArabic(w)) break;
        }

        // 4. the rest, in the sheet's order: name, area, address, phone,
        //    note, the leader number, then the second phone.
        List<String> rest = flow.subList(i, flow.size());
        int leaderAt = -1;
        for (int k = 0; k < rest.size(); k++) {
            if (normalise(rest.get(k)).contains("ليدر")) { leaderAt = k; break; }
        }
        int textEnd = rest.size();
        int firstPhone = -1;
        for (int k = 0; k < rest.size(); k++) {
            String d = digitsOf(rest.get(k));
            boolean phone = isDigits(rest.get(k)) && d.length() == 11 && d.startsWith("01");
            if (phone) { if (firstPhone < 0) firstPhone = k; continue; }
            if (leaderAt >= 0 && k > leaderAt) continue;
        }
        if (firstPhone >= 0 && firstPhone < textEnd) textEnd = firstPhone;
        if (leaderAt >= 0 && leaderAt < textEnd) textEnd = leaderAt;

        // the name / area / address run
        List<String> text = new ArrayList<>();
        for (String w : rest.subList(0, textEnd)) if (!isDigits(w)) text.add(w);
        if (!text.isEmpty()) {
            // the sheet prints the area twice: in its own column, then again
            // at the start of the address. That repeat is the boundary.
            int dup = -1;
            for (int k = 1; k < text.size(); k++) {
                if (normalise(text.get(k)).equals(normalise(text.get(k - 1)))
                        && text.get(k).length() >= 3) {
                    dup = k;
                    break;
                }
            }
            int nameEnd;
            if (dup > 0) {
                nameEnd = dup - 1;
                out.put(AREA, text.get(dup - 1));
                StringBuilder addr = new StringBuilder();
                for (int k = dup; k < text.size(); k++) {
                    if (addr.length() > 0) addr.append(' ');
                    addr.append(text.get(k));
                }
                if (addr.length() > 0) out.put(ADDRESS, addr.toString());
            } else {
                nameEnd = Math.min(text.size(), 5);
                if (text.size() > nameEnd) {
                    out.put(AREA, text.get(nameEnd));
                    StringBuilder addr = new StringBuilder();
                    for (int k = nameEnd + 1; k < text.size(); k++) {
                        if (addr.length() > 0) addr.append(' ');
                        addr.append(text.get(k));
                    }
                    if (addr.length() > 0) out.put(ADDRESS, addr.toString());
                }
            }
            StringBuilder name = new StringBuilder();
            for (int k = 0; k < nameEnd && k < text.size(); k++) {
                if (name.length() > 0) name.append(' ');
                name.append(text.get(k));
            }
            String area = out.get(AREA);
            String n = nameOf(name.toString());
            if (n != null && area != null && !area.isEmpty()) {
                // the area column's word sometimes trails the name
                String[] parts = n.split(" ");
                StringBuilder keep = new StringBuilder();
                for (String part : parts) {
                    if (normalise(part).equals(normalise(area))) continue;
                    if (keep.length() > 0) keep.append(' ');
                    keep.append(part);
                }
                String cleaned = keep.toString().trim();
                if (!cleaned.isEmpty()) n = cleaned;
            }
            if (n != null) out.put(NAME, n);
        }

        // the phones: every 11-digit 01… number, first one then the second
        List<String> phones = new ArrayList<>();
        for (String w : rest) {
            String d = digitsOf(w);
            if (!isDigits(w) || d.length() != 11 || !d.startsWith("01")) continue;
            String p = phoneOf(d);
            if (p != null && phones.size() < 2) phones.add(p);
        }
        if (!phones.isEmpty()) out.put(PHONE, phones.get(0));
        if (phones.size() > 1) out.put(PHONE2, phones.get(1));

        // the leader number that follows «رقم الليدر»
        if (leaderAt >= 0) {
            for (int k = leaderAt + 1; k < rest.size(); k++) {
                String d = digitsOf(rest.get(k));
                if (!isDigits(rest.get(k))) continue;
                if (d.length() >= 6) { out.put(LEADER, leaderOf(d)); break; }
            }
        }

        // the note: what sits between the first phone and «رقم الليدر»
        int noteFrom = firstPhone >= 0 ? firstPhone + 1 : textEnd;
        int noteTo = leaderAt >= 0 ? leaderAt : rest.size();
        // «رقم الليدر» is two words: the «رقم» belongs to the label
        if (noteTo > 0 && noteTo - 1 < rest.size()
                && normalise(rest.get(noteTo - 1)).equals("رقم")) noteTo--;
        StringBuilder notes = new StringBuilder();
        for (int k = noteFrom; k < noteTo && k < rest.size(); k++) {
            String w = rest.get(k);
            String d = digitsOf(w);
            if (isDigits(w) && d.length() == 11 && d.startsWith("01")) continue;
            if (normalise(w).contains("ليدر")) break;
            if (notes.length() > 0) notes.append(' ');
            notes.append(w);
        }
        String note = notesOf(notes.toString());
        if (note != null) out.put(NOTES, note);
        return out;
    }

    /** Index of the first word after the printed titles, or -1. */
    private static int afterTitles(List<String> words) {
        // The titles are one run at the top of the sheet. A customer's address
        // can hold a word that looks like one («عنوان» inside «العنوان»), so
        // stop at the first real gap instead of trusting any later match.
        int last = -1;
        int hits = 0;
        int misses = 0;
        int limit = Math.min(words.size(), 30);
        for (int i = 0; i < limit; i++) {
            if (isTitle(words.get(i))) {
                last = i;
                hits++;
                misses = 0;
            } else if (hits > 0) {
                misses++;
                if (misses > 3) break;
            }
        }
        return hits >= 3 ? last + 1 : -1;
    }

    private static boolean isTitle(String word) {
        String w = normalise(word);
        if (w.isEmpty()) return false;
        for (String title : TITLES) {
            String t = normalise(title);
            // the reader may mangle a title, so accept a word that contains it
            // or a long word that sits inside it
            if (w.contains(t) || (w.length() >= 4 && t.contains(w))) return true;
        }
        return false;
    }

    private static List<String> split(String text) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean sep = c == ' ' || c == '\n' || c == '\t' || c == '/' || c == '|'
                    || c == '،' || c == ',' || c == ':';
            if (sep) {
                if (cur.length() > 0) {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
            } else {
                cur.append(c);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    /* ==================== the cleaners ==================== */

    private static final Pattern DECIMAL = Pattern.compile("\\d+[.,]\\d{1,3}");

    private static String waybillOf(String t) {
        String best = null;
        for (String run : digitRuns(t)) {
            if (run.length() < 6) continue;
            if (best == null || Math.abs(run.length() - 12) < Math.abs(best.length() - 12)) best = run;
        }
        return best;
    }

    /**
     * «5005.055» is a misread «5005.05»: the cents are two digits, so a third
     * one is a stray read of the cell's rule.
     */
    private static String moneyOf(String t) {
        Matcher m = DECIMAL.matcher(t);
        if (m.find()) {
            String raw = m.group().replace(',', '.');
            String[] parts = raw.split("\\.");
            String cents = parts.length > 1 ? parts[1] : "00";
            if (cents.length() > 2) cents = cents.substring(0, 2);
            if (cents.length() == 1) cents = cents + "0";
            String whole = parts[0].replaceFirst("^0+(?=\\d)", "");
            return whole + "." + cents;
        }
        for (String run : digitRuns(t)) {
            if (run.length() <= 7) return run + ".00";
        }
        return null;
    }

    private static String countOf(String t) {
        for (String run : digitRuns(t)) {
            if (run.length() <= 3) return run;
        }
        return null;
    }

    private static String nameOf(String t) {
        String s = arabicOnly(t);
        if (s == null || s.length() < 3) return null;
        if (normalise(s).contains("بوليصة") || normalise(s).contains("المستند")) return null;
        return s;
    }

    /** Words that belong to an address, never to the area column. */
    private static final java.util.Set<String> STREET = new java.util.HashSet<>(
            java.util.Arrays.asList(
                    "شارع", "ش", "عقار", "قطعه", "قطعة", "بلوك", "عماره", "عمارة", "شقه", "شقة",
                    "دور", "الدور", "بجوار", "امام", "أمام", "خلف", "مدخل", "حي", "الحى", "الحي",
                    "ميدان", "تقاطع", "ناصيه", "ناصية", "برج", "فيلا", "عزبه", "كوبرى", "كوبري",
                    "محطه", "محطة", "خلفي", "الطابق", "طابق", "رقم", "قطعة"));

    private static String areaOf(String t) {
        String s = t.replaceAll("\\s+", " ").trim();
        if (s.isEmpty()) return null;
        // the form prints its own title inside this column on every line
        if (normalise(s).contains("منطقه")) return null;
        if (s.length() > 24) return null;
        // a street word in the area cell is an address that slipped a column
        // to the right; the area is a place name, not part of a street
        for (String part : s.split(" ")) {
            if (STREET.contains(normalise(part))) return null;
        }
        return s;
    }

    /** The sheet prints twelve digits in بوليصة الشحن. */
    static boolean validWaybill(String v) {
        return v != null && v.matches("\\d{12}");
    }

    /** A looser shape, only used when no twelve-digit read was seen. */
    static boolean looseWaybill(String v) {
        return v != null && v.matches("\\d{11,14}");
    }

    /** True when a read looks like money: a decimal with two places. */
    static boolean validValue(String v) {
        return v != null && v.matches("\\d{1,7}\\.\\d{2}");
    }

    /**
     * Rebuilds money from what the reader saw: the integer part, then the
     * separator (a dot or a comma, the sheet prints either), then two digits.
     * Returns null when the read cannot be that shape.
     */
    static String moneyFrom(String raw) {
        if (raw == null) return null;
        String t = raw.trim();
        int at = -1;
        for (int i = t.length() - 1; i >= 0; i--) {
            char c = t.charAt(i);
            if (c == '.' || c == ',') { at = i; break; }
        }
        if (at <= 0) return null;
        String head = t.substring(0, at).replaceAll("[^0-9]", "");
        String tail = t.substring(at + 1).replaceAll("[^0-9]", "");
        if (head.isEmpty() || head.length() > 7) return null;
        if (tail.length() < 2) return null;
        String value = head + "." + tail.substring(0, 2);
        return validValue(value) ? value : null;
    }

    /** True when a read looks like a carton count: one or two digits. */
    static boolean validCount(String v) {
        return v != null && v.matches("\\d{1,2}");
    }

    /** True when a read looks like an Egyptian mobile. */
    static boolean validPhone(String v) {
        return v != null && v.matches("01\\d{9}");
    }

    /**
     * Picks one read out of many: the value the most passes agreed on, and a
     * read whose digits are all inside a longer read is the same number with a
     * digit dropped, so the longer one wins. Ties go to the longer value, then
     * to the higher confidence.
     */
    static String bestRead(java.util.List<String> candidates, java.util.List<Integer> confs) {
        if (candidates == null || candidates.isEmpty()) return null;
        java.util.LinkedHashMap<String, Integer> votes = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, Integer> best = new java.util.LinkedHashMap<>();
        for (int i = 0; i < candidates.size(); i++) {
            String c = candidates.get(i);
            if (c == null || c.isEmpty()) continue;
            int conf = confs != null && i < confs.size() && confs.get(i) != null ? confs.get(i) : -1;
            votes.put(c, votes.containsKey(c) ? votes.get(c) + 1 : 1);
            if (!best.containsKey(c) || conf > best.get(c)) best.put(c, conf);
        }
        if (votes.isEmpty()) return null;
        java.util.List<String> keep = new java.util.ArrayList<>();
        for (String a : votes.keySet()) {
            boolean beaten = false;
            for (String b : votes.keySet()) {
                if (a.equals(b)) continue;
                if (b.length() > a.length() && isInside(digitsOf(a), digitsOf(b))) {
                    beaten = true;
                    break;
                }
            }
            if (!beaten) keep.add(a);
        }
        if (keep.isEmpty()) keep.addAll(votes.keySet());
        String winner = null;
        int winVotes = -1, winLen = -1, winConf = -1;
        for (String c : keep) {
            int v = votes.get(c);
            int cf = best.containsKey(c) ? best.get(c) : -1;
            int len = c.length();
            if (v > winVotes
                    || (v == winVotes && len > winLen)
                    || (v == winVotes && len == winLen && cf > winConf)) {
                winner = c;
                winVotes = v;
                winLen = len;
                winConf = cf;
            }
        }
        return winner;
    }

    /** True when every digit of «a» appears in «b», in order. */
    private static boolean isInside(String a, String b) {
        int i = 0;
        for (int j = 0; j < b.length() && i < a.length(); j++) {
            if (b.charAt(j) == a.charAt(i)) i++;
        }
        return i == a.length();
    }

    private static String addressOf(String t) {
        String s = arabicOnly(t);
        if (s == null) return null;
        if (s.length() < 4) return null;
        return s;
    }

    private static String notesOf(String t) {
        String s = t.replaceAll("\\s+", " ").trim();
        s = s.replaceAll("\\s*\\d{1,3}\\s*$", "");     // a trailing rule digit
        if (s.isEmpty()) return null;
        if (s.length() < 2) return null;
        return s;
    }

    private static String leaderOf(String t) {
        String best = null;
        for (String run : digitRuns(t)) {
            if (run.length() >= 8 && run.length() <= 13) {
                if (best == null || run.length() > best.length()) best = run;
            }
        }
        if (best == null) return null;
        // a leader number is printed with its leading zero and may be shorter
        // than a mobile, so keep the digits as they came
        return best;
    }

    /** Every number written in the cell, cleaned: «01130522683 / 01130522683». */
    static String phoneOf(String t) {
        List<String> found = new ArrayList<>();
        for (String run : digitRuns(t)) {
            if (run.length() < 10 || run.length() > 14) continue;
            String p = run;
            // a printed rule beside the cell adds one digit: an Egyptian mobile
            // is 11 digits starting 01, so anything longer is trimmed to it
            if (p.length() > 11 && p.startsWith("01")) p = p.substring(0, 11);
            if (p.length() == 12 && p.startsWith("20")) p = "0" + p.substring(2);
            if (p.length() == 10 && p.startsWith("1")) p = "0" + p;
            if (p.length() != 11) continue;
            if (found.size() < 2) found.add(p);
        }
        if (found.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (String p : found) {
            if (sb.length() > 0) sb.append(" / ");
            sb.append(p);
        }
        return sb.toString();
    }

    /* ==================== helpers ==================== */

    private static List<String> digitRuns(String t) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        String d = latinDigits(t);
        for (int i = 0; i < d.length(); i++) {
            char c = d.charAt(i);
            if (c >= '0' && c <= '9') {
                cur.append(c);
            } else if (cur.length() > 0) {
                out.add(cur.toString());
                cur.setLength(0);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    private static String digitsOf(String t) {
        StringBuilder sb = new StringBuilder();
        String d = latinDigits(t);
        for (int i = 0; i < d.length(); i++) {
            char c = d.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
        }
        return sb.toString();
    }

    private static boolean isDigits(String w) {
        return w != null && w.matches("[0-9\u0660-\u0669]{1,20}");
    }

    private static boolean isDecimal(String w) {
        return w != null && w.matches("[0-9\u0660-\u0669]{1,9}[.,][0-9\u0660-\u0669]{1,3}");
    }

    private static boolean isArabic(String w) {
        return w != null && w.matches(".*[\u0621-\u064A].*");
    }

    private static String arabicOnly(String t) {
        StringBuilder sb = new StringBuilder();
        boolean space = false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            boolean arabic = c >= '\u0621' && c <= '\u064A';
            if (arabic) {
                if (space && sb.length() > 0) sb.append(' ');
                space = false;
                sb.append(c);
            } else {
                space = true;
            }
        }
        return sb.length() == 0 ? null : sb.toString().trim();
    }

    static String normalise(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\u0629') c = '\u0647';
            if (c == '\u0649') c = '\u064A';
            if (c >= '\u064B' && c <= '\u0652') continue;
            if (c == '\u0640') continue;
            if (c == ' ' || c == '\u00A0') continue;
            sb.append(c);
        }
        return sb.toString();
    }

    private static String latinDigits(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '\u0660' && c <= '\u0669') sb.append((char) ('0' + (c - '\u0660')));
            else if (c == '\u066B') sb.append('.');
            else sb.append(c);
        }
        return sb.toString();
    }

    /** Maps a sheet title or a short key to the field key. */
    private static String keyOf(String name) {
        if (name == null) return null;
        String n = normalise(name);
        if (n.isEmpty()) return null;
        if (n.equals(WAYBILL) || n.contains("بوليصةالشحن") || n.contains("بوليصهالشحن")) return WAYBILL;
        if (n.equals(VALUE) || n.contains("قيمةالمستند") || n.contains("قيمهالمستند")) return VALUE;
        if (n.equals(COUNT) || n.contains("عددالكراتين") || n.equals("عدد")) return COUNT;
        if (n.equals(NAME) || n.contains("الاسم") || n.contains("الإسم") || n.contains("الاسم")) return NAME;
        if (n.equals(AREA) || n.contains("المنطقة") || n.contains("المنطقه")) return AREA;
        if (n.equals(ADDRESS) || n.contains("العنوان")) return ADDRESS;
        if (n.equals(PHONE) || n.contains("التليفون") || n.contains("التلفون")) return PHONE;
        if (n.equals(NOTES) || n.contains("ملاحظات")) return NOTES;
        if (n.equals(LEADER) || n.contains("الليدر")) return LEADER;
        return null;
    }

    /** Two decimals, whatever came in. */
    static String twoDecimals(String s) {
        try {
            return String.format(Locale.US, "%.2f", Double.parseDouble(s));
        } catch (Exception e) {
            return s;
        }
    }
}
