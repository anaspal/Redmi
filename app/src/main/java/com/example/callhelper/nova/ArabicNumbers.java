package com.example.callhelper.nova;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * قراءة الأرقام والأوقات والمدد المنطوقة بالعربية (فصحى ولهجات): «خمسة وعشرين»، «ثلاث مية»،
 * «الساعة خمسة وربع»، «ساعة ونص». كل الكلمات تُمرَّر بعد NovaCommandParser.normalize.
 */
public final class ArabicNumbers {
    private ArabicNumbers() {}

    public static final class Num {
        public final double value;
        public final int next;
        Num(double value, int next) { this.value = value; this.next = next; }
    }

    public static final class Clock {
        public final int hour;
        public final int minute;
        public final int next;
        public final int start;
        Clock(int hour, int minute, int next, int start) {
            this.hour = hour; this.minute = minute; this.next = next; this.start = start;
        }
    }

    public static final class Dur {
        public final long seconds;
        public final int next;
        Dur(long seconds, int next) { this.seconds = seconds; this.next = next; }
    }

    private static final Map<String, Integer> UNITS = new HashMap<>();    // 0..10
    private static final Map<String, Integer> TEENS = new HashMap<>();    // 11..19 بكلمة واحدة
    private static final Map<String, Integer> TENS = new HashMap<>();     // 20..90
    private static final Map<String, Integer> HUNDREDS = new HashMap<>(); // 100..900
    private static final Set<String> TEN_WORD = new HashSet<>(Arrays.asList("عشر", "عشرة", "عشره"));
    private static final Set<String> HUNDRED_WORD = new HashSet<>(Arrays.asList(
            "ميه", "مية", "ماية", "مايه", "مئه", "مئة"));
    private static final Set<String> THOUSAND_WORD = new HashSet<>(Arrays.asList("الف", "الاف"));

    private static final Set<String> SEC_UNITS = new HashSet<>(Arrays.asList(
            "ثانية", "ثانيه", "ثواني", "ثوان", "ثانيتين", "ثانيتان"));
    private static final Set<String> MIN_UNITS = new HashSet<>(Arrays.asList(
            "دقيقة", "دقيقه", "دقايق", "دقائق", "دقيقتين", "دقيقتان"));
    private static final Set<String> HOUR_UNITS = new HashSet<>(Arrays.asList(
            "ساعة", "ساعه", "ساعات", "ساعتين", "ساعتان"));

    private static final Map<String, Integer> PERIODS = new HashMap<>(); // 1 صباح، 2 مساء، 3 ظهر، 4 ليل

    private static void reg(Map<String, Integer> m, int v, String... words) {
        for (String w : words) m.put(w, v);
    }

    static {
        reg(UNITS, 0, "صفر");
        reg(UNITS, 1, "واحد", "واحده", "واحدة", "وحده", "وحدة", "احدي", "احد");
        reg(UNITS, 2, "اثنين", "اثنان", "اثنتين", "اثنتان", "ثنتين", "تنين", "اتنين", "اثنتي", "اثني", "اثنا");
        reg(UNITS, 3, "ثلاثة", "ثلاثه", "ثلاث", "تلاتة", "تلاته", "تلات", "تلت");
        reg(UNITS, 4, "اربعة", "اربعه", "اربع");
        reg(UNITS, 5, "خمسة", "خمسه", "خمس");
        reg(UNITS, 6, "ستة", "سته", "ست");
        reg(UNITS, 7, "سبعة", "سبعه", "سبع");
        reg(UNITS, 8, "ثمانية", "ثمانيه", "ثماني", "ثمان", "تمانية", "تمانيه", "تماني", "تمان", "تمنية");
        reg(UNITS, 9, "تسعة", "تسعه", "تسع");
        reg(UNITS, 10, "عشرة", "عشره", "عشر");

        reg(TEENS, 11, "احدعشر", "احداشر", "حداشر", "احدىعشر");
        reg(TEENS, 12, "اثناشر", "اطناشر", "طناشر", "اثنعش");
        reg(TEENS, 13, "ثلاثطاشر", "تلتاشر", "تلطاشر", "تلاتاشر", "ثلاثةعشر", "ثلثطاشر", "تلتطعش");
        reg(TEENS, 14, "اربعتاشر", "اربعطاشر", "اربعتعش", "اربعةعشر");
        reg(TEENS, 15, "خمستاشر", "خمسطاشر", "خمستعش", "خمسةعشر");
        reg(TEENS, 16, "ستاشر", "سطاشر", "ستعش", "ستةعشر", "سطعش");
        reg(TEENS, 17, "سبعتاشر", "سبعطاشر", "سبعتعش", "سبعةعشر");
        reg(TEENS, 18, "تمنتاشر", "تمنطاشر", "ثمانتاشر", "ثمنطاشر", "تمنطعش", "ثمانيةعشر");
        reg(TEENS, 19, "تسعتاشر", "تسعطاشر", "تسعتعش", "تسعةعشر");

        reg(TENS, 20, "عشرين", "عشرون");
        reg(TENS, 30, "ثلاثين", "ثلاثون", "تلاتين", "تلاتون");
        reg(TENS, 40, "اربعين", "اربعون");
        reg(TENS, 50, "خمسين", "خمسون");
        reg(TENS, 60, "ستين", "ستون");
        reg(TENS, 70, "سبعين", "سبعون");
        reg(TENS, 80, "ثمانين", "ثمانون", "تمانين", "تمانون", "تمنين");
        reg(TENS, 90, "تسعين", "تسعون");

        reg(HUNDREDS, 100, "ميه", "مية", "ماية", "مايه", "مئه", "مئة");
        reg(HUNDREDS, 200, "ميتين", "مايتين", "ميتان", "مايتان");
        reg(HUNDREDS, 300, "ثلاثمية", "ثلاثميه", "ثلاثماية", "تلتمية", "تلاتمية", "تلتميه", "ثلثمية");
        reg(HUNDREDS, 400, "اربعمية", "اربعميه", "اربعماية", "ربعمية");
        reg(HUNDREDS, 500, "خمسمية", "خمسميه", "خمسماية");
        reg(HUNDREDS, 600, "ستمية", "ستميه", "ستماية");
        reg(HUNDREDS, 700, "سبعمية", "سبعميه", "سبعماية");
        reg(HUNDREDS, 800, "ثمانمية", "ثمانميه", "ثمانماية", "تمنمية", "تمنميه");
        reg(HUNDREDS, 900, "تسعمية", "تسعميه", "تسعماية");

        reg(PERIODS, 1, "صباحا", "صباح", "الصبح", "صبحا", "الفجر", "فجرا", "الصباح");
        reg(PERIODS, 2, "مساء", "مساءا", "مسا", "المسا", "المساء", "عصرا", "العصر", "المغرب");
        reg(PERIODS, 3, "ظهرا", "الظهر", "الضهر", "ضهرا");
        reg(PERIODS, 4, "ليلا", "بالليل", "الليل", "الليلة");
    }

    // ---------------------------------------------------------------- أدوات

    private static String westernDigits(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '٠' && c <= '٩') c = (char) ('0' + c - '٠');
            else if (c >= '۰' && c <= '۹') c = (char) ('0' + c - '۰');
            b.append(c);
        }
        return b.toString();
    }

    private static Double digitsValue(String w) {
        String s = westernDigits(w);
        if (!s.matches("\\d+([.,٫]\\d+)?")) return null;
        try { return Double.parseDouble(s.replace(',', '.').replace('٫', '.')); }
        catch (NumberFormatException e) { return null; }
    }

    private static boolean isNumberWord(String w) {
        return UNITS.containsKey(w) || TEENS.containsKey(w) || TENS.containsKey(w) || HUNDREDS.containsKey(w)
                || THOUSAND_WORD.contains(w) || w.equals("الفين") || w.equals("الفان") || digitsValue(w) != null;
    }

    private static boolean isKnownWord(String w) {
        return isNumberWord(w) || fracValue(w) > 0 || SEC_UNITS.contains(w) || MIN_UNITS.contains(w)
                || HOUR_UNITS.contains(w) || w.equals("الا") || PERIODS.containsKey(w);
    }

    /** يحذف واو العطف الملتصقة («وعشرين» ← «عشرين») إذا كان ما بعدها كلمة معروفة. */
    private static String bare(String w) {
        if (w == null) return "";
        if (isKnownWord(w)) return w;
        if (w.length() > 1 && w.charAt(0) == 'و') {
            String rest = w.substring(1);
            if (isKnownWord(rest)) return rest;
        }
        return w;
    }

    private static double fracValue(String w) {
        switch (w) {
            case "نص": case "نصف": return 0.5;
            case "ربع": return 0.25;
            case "ثلث": return 1.0 / 3.0;
            default: return 0;
        }
    }

    // ---------------------------------------------------------------- الأرقام

    private static final class Atom {
        final double value; final int next; final char kind;
        Atom(double value, int next, char kind) { this.value = value; this.next = next; this.kind = kind; }
    }

    private static Atom readAtom(String[] t, int i) {
        int n = t.length;
        if (i >= n) return null;
        String w = bare(t[i]);
        Double dv = digitsValue(w);
        if (dv != null) return new Atom(dv, i + 1, 'U');
        if (THOUSAND_WORD.contains(w)) return new Atom(0, i + 1, 'K');
        if (w.equals("الفين") || w.equals("الفان")) return new Atom(2000, i + 1, 'X');
        Integer v = HUNDREDS.get(w);
        if (v != null) return new Atom(v, i + 1, 'H');
        v = TEENS.get(w);
        if (v != null) return new Atom(v, i + 1, 'T');
        v = TENS.get(w);
        if (v != null) return new Atom(v, i + 1, 'T');
        v = UNITS.get(w);
        if (v != null) {
            int j = i + 1;
            if (v >= 1 && v <= 9 && j < n) {
                String nx = bare(t[j]);
                if (TEN_WORD.contains(nx)) return new Atom(10 + v, j + 1, 'T');
                if (HUNDRED_WORD.contains(nx)) return new Atom(v * 100, j + 1, 'H');
            }
            return new Atom(v, j, v >= 10 ? 'T' : 'U');
        }
        return null;
    }

    /** يقرأ رقماً يبدأ من t[start]. combine=false: كلمة رقم واحدة فقط (للساعة). */
    public static Num readNumber(String[] t, int start, boolean combine) {
        double total = 0, group = 0;
        boolean any = false;
        int i = start;
        while (i < t.length) {
            Atom a = readAtom(t, i);
            if (a == null) break;
            if (!combine) {
                if (a.kind == 'K') break;
                return new Num(a.value, a.next);
            }
            if (a.kind == 'K') {
                total += (group == 0 ? 1 : group) * 1000;
                group = 0;
            } else if (a.kind == 'X') {
                total += 2000;
            } else {
                // رقمان متتاليان من نفس الخانة (مثل «خمسة» ثم «ستة») لا يُجمعان
                if (any && a.kind == 'U' && group % 10 != 0 && group != 0) break;
                group += a.value;
            }
            any = true;
            i = a.next;
        }
        return any ? new Num(total + group, i) : null;
    }

    // ---------------------------------------------------------------- الوقت

    /** يبحث عن وقت («الساعة خمسة وربع مساء» أو 17:30) في أي مكان داخل الكلمات. */
    public static Clock findClock(String[] t) {
        for (int i = 0; i < t.length; i++) {
            String w = t[i];
            if (w.equals("الساعة") || w.equals("الساعه")) {
                Clock c = readClock(t, i);
                if (c != null) return c;
            }
        }
        for (int i = 0; i < t.length; i++) {
            Clock c = readClock(t, i);
            if (c != null) return c;
        }
        return null;
    }

    private static boolean isColonTime(String w) {
        return westernDigits(w).matches("\\d{1,2}[:٫]\\d{2}");
    }

    public static Clock readClock(String[] t, int start) {
        int n = t.length;
        int i = start;
        final int spanStart = start;
        if (i < n && (t[i].equals("الساعة") || t[i].equals("الساعه"))) i++;
        if (i >= n) return null;
        int hour, minute = 0, next;
        String first = westernDigits(t[i]);
        if (isColonTime(first)) {
            String[] hm = first.split("[:٫]");
            hour = Integer.parseInt(hm[0]);
            minute = Integer.parseInt(hm[1]);
            next = i + 1;
        } else {
            Atom a = readAtom(t, i);
            if (a == null || a.kind == 'K' || a.kind == 'X' || a.kind == 'H') return null;
            if (a.value < 0 || a.value > 24 || a.value != Math.floor(a.value)) return null;
            hour = (int) a.value;
            next = a.next;
            // الدقائق: «و...» أو «الا ...» أو رقم تالٍ
            if (next < n) {
                String w = t[next];
                String b = bare(w);
                if (b.equals("الا")) {
                    int j = next + 1;
                    int sub = -1;
                    if (j < n) {
                        double f = fracValue(bare(t[j]));
                        if (f > 0) { sub = (int) Math.round(f * 60); j++; }
                        else {
                            Num m = readNumber(t, j, true);
                            if (m != null && m.value > 0 && m.value < 60) { sub = (int) m.value; j = m.next; }
                        }
                    }
                    if (sub > 0) {
                        hour = hour == 0 ? 23 : hour - 1;
                        minute = 60 - sub;
                        next = j;
                    }
                } else if (w.length() > 0 && (w.equals("و") || (w.charAt(0) == 'و' && !isNumberWord(w)))) {
                    int j = w.equals("و") ? next + 1 : next;
                    if (j < n) {
                        String mw = bare(t[j]);
                        double f = fracValue(mw);
                        if (f > 0) { minute = (int) Math.round(f * 60); next = j + 1; }
                        else {
                            Num m = readNumber(t, j, true);
                            if (m != null && m.value >= 0 && m.value < 60) { minute = (int) m.value; next = m.next; }
                        }
                    }
                } else {
                    Double d = digitsValue(w);
                    if (d != null && d >= 0 && d < 60 && d == Math.floor(d)) { minute = (int) (double) d; next = next + 1; }
                }
            }
        }
        // صباحاً / مساءً ...
        int period = 0;
        for (int k = next; k < Math.min(n, next + 3); k++) {
            Integer p = PERIODS.get(t[k]);
            if (p != null) { period = p; next = k + 1; break; }
        }
        switch (period) {
            case 1: if (hour == 12) hour = 0; break;
            case 2: if (hour < 12) hour += 12; break;
            case 3: if (hour >= 1 && hour <= 5) hour += 12; break;
            case 4:
                if (hour == 12) hour = 0;
                else if (hour >= 6 && hour < 12) hour += 12;
                break;
            default: break;
        }
        if (hour == 24) hour = 0;
        if (hour < 0 || hour > 23 || minute < 0 || minute > 59) return null;
        return new Clock(hour, minute, next, spanStart);
    }

    // ---------------------------------------------------------------- المدد

    private static long unitSeconds(String w) {
        if (SEC_UNITS.contains(w)) return 1;
        if (MIN_UNITS.contains(w)) return 60;
        if (HOUR_UNITS.contains(w)) return 3600;
        return 0;
    }

    private static boolean isDual(String w) {
        return w.endsWith("تين") || w.endsWith("تان");
    }

    /** مدة تبدأ من t[start]: «خمس دقائق»، «ساعة ونص»، «ربع ساعة»، «دقيقتين». */
    public static Dur readDuration(String[] t, int start) {
        long total = 0;
        boolean any = false;
        int i = start;
        int n = t.length;
        long lastUnit = 0;
        while (i < n) {
            String w = bare(t[i]);
            double f = fracValue(w);
            if (f > 0 && i + 1 < n) {
                long u = unitSeconds(bare(t[i + 1]));
                if (u > 0) { total += Math.round(f * u); lastUnit = u; i += 2; any = true; continue; }
            }
            if (f > 0 && any && lastUnit > 0) {
                total += Math.round(f * lastUnit);
                lastUnit = 0;
                i++;
                continue;
            }
            long u = unitSeconds(w);
            if (u > 0) {
                total += (isDual(w) ? 2 : 1) * u;
                lastUnit = u;
                i++;
                any = true;
                continue;
            }
            Num q = readNumber(t, i, true);
            if (q != null && q.next < n) {
                long u2 = unitSeconds(bare(t[q.next]));
                if (u2 > 0) {
                    total += Math.round(q.value * u2);
                    lastUnit = u2;
                    i = q.next + 1;
                    any = true;
                    continue;
                }
            }
            break;
        }
        return any ? new Dur(total, i) : null;
    }

    /** أول مدة في الجملة (تبحث من كل موضع). 0 إذا لا توجد. */
    public static long findDurationSeconds(String[] t) {
        Dur d = findDuration(t);
        return d == null ? 0 : d.seconds;
    }

    public static Dur findDuration(String[] t) {
        for (int i = 0; i < t.length; i++) {
            Dur d = readDuration(t, i);
            if (d != null && d.seconds > 0) return new Dur(d.seconds, d.next);
        }
        return null;
    }

    /** يرجع بداية موضع المدة (لاستبعادها من نص التذكير). */
    public static int findDurationStart(String[] t) {
        for (int i = 0; i < t.length; i++) {
            Dur d = readDuration(t, i);
            if (d != null && d.seconds > 0) return i;
        }
        return -1;
    }

    // ---------------------------------------------------------------- تنسيق للنطق

    public static String formatDuration(long seconds) {
        long h = seconds / 3600, m = (seconds % 3600) / 60, s = seconds % 60;
        StringBuilder b = new StringBuilder();
        if (h > 0) b.append(unitText(h, "ساعة", "ساعتين", "ساعات"));
        if (m > 0) { if (b.length() > 0) b.append(" و"); b.append(unitText(m, "دقيقة", "دقيقتين", "دقائق")); }
        if (s > 0) { if (b.length() > 0) b.append(" و"); b.append(unitText(s, "ثانية", "ثانيتين", "ثوانٍ")); }
        return b.length() == 0 ? "لحظات" : b.toString();
    }

    private static String unitText(long n, String one, String two, String many) {
        if (n == 1) return one;
        if (n == 2) return two;
        return n + " " + many;
    }
}
