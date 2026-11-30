package com.example.callhelper;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;
import java.util.Calendar;
import java.util.Locale;

/**
 * أنماط تشغيل ريدمي:
 *  - MANUAL: كما كان (المفتاح اليدوي أو AirWake).
 *  - ALWAYS: شغّالة طول الوقت (لا تتأثر بإيماءة AirWake).
 *  - SCHEDULED: تشتغل تلقائياً بساعة البداية وتطفي بساعة النهاية، مع تحية عند كل منهما.
 */
public final class NovaSchedule {
    private static final String TAG = "NovaSchedule";
    private NovaSchedule() {}

    public static final String PREF_MODE = "nova_run_mode";
    public static final String PREF_START_MIN = "nova_sched_start_min";
    public static final String PREF_END_MIN = "nova_sched_end_min";

    public static final String MODE_MANUAL = "manual";
    public static final String MODE_ALWAYS = "always";
    public static final String MODE_SCHEDULED = "scheduled";

    public static final int DEFAULT_START_MIN = 7 * 60;    // 7:00 ص
    public static final int DEFAULT_END_MIN = 22 * 60;     // 10:00 م

    public static final String ACTION_START = "com.example.callhelper.NOVA_SCHED_START";
    public static final String ACTION_END = "com.example.callhelper.NOVA_SCHED_END";

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
    }

    public static String mode(Context c) {
        String m = sp(c).getString(PREF_MODE, MODE_MANUAL);
        return (MODE_ALWAYS.equals(m) || MODE_SCHEDULED.equals(m)) ? m : MODE_MANUAL;
    }

    public static void setMode(Context c, String mode) {
        sp(c).edit().putString(PREF_MODE, mode).apply();
        if (MODE_SCHEDULED.equals(mode)) schedule(c); else cancel(c);
    }

    public static int startMin(Context c) { return sp(c).getInt(PREF_START_MIN, DEFAULT_START_MIN); }
    public static int endMin(Context c) { return sp(c).getInt(PREF_END_MIN, DEFAULT_END_MIN); }

    public static void setTimes(Context c, int startMin, int endMin) {
        sp(c).edit().putInt(PREF_START_MIN, startMin).putInt(PREF_END_MIN, endMin).apply();
        if (MODE_SCHEDULED.equals(mode(c))) schedule(c);
    }

    /** مثال: 7:00 ص / 10:00 م */
    public static String format(int minOfDay) {
        int h = minOfDay / 60, m = minOfDay % 60;
        int h12 = h % 12 == 0 ? 12 : h % 12;
        return String.format(Locale.US, "%d:%02d %s", h12, m, h < 12 ? "ص" : "م");
    }

    /** هل الوقت الحالي داخل فترة التشغيل؟ يدعم الفترة التي تعبر منتصف الليل. */
    public static boolean inWindow(Context c) {
        Calendar now = Calendar.getInstance();
        int cur = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        int s = startMin(c), e = endMin(c);
        if (s == e) return true;
        return s < e ? (cur >= s && cur < e) : (cur >= s || cur < e);
    }

    /** يضبط حالة ريدمي (مفعّلة/متوقفة) بصمت حسب النمط الحالي، بدون تحية. */
    public static void reconcile(Context c) {
        String m = mode(c);
        if (MODE_ALWAYS.equals(m)) {
            sp(c).edit().putBoolean(MainActivity.PREF_NOVA_ENABLED, true).apply();
        } else if (MODE_SCHEDULED.equals(m)) {
            sp(c).edit().putBoolean(MainActivity.PREF_NOVA_ENABLED, inWindow(c)).apply();
        }
    }

    // ---------------- المنبّهات ----------------

    private static PendingIntent pi(Context c, String action, int req) {
        Intent i = new Intent(c, NovaScheduleReceiver.class).setAction(action);
        return PendingIntent.getBroadcast(c, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static long nextTime(int minOfDay) {
        Calendar t = Calendar.getInstance();
        t.set(Calendar.HOUR_OF_DAY, minOfDay / 60);
        t.set(Calendar.MINUTE, minOfDay % 60);
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        if (t.getTimeInMillis() <= System.currentTimeMillis() + 1000) t.add(Calendar.DAY_OF_YEAR, 1);
        return t.getTimeInMillis();
    }

    /** يجدول منبّه البداية ومنبّه النهاية القادمين (إذا كان النمط «مجدولة»). */
    public static void schedule(Context c) {
        try {
            cancel(c);
            if (!MODE_SCHEDULED.equals(mode(c))) return;
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            set(am, nextTime(startMin(c)), pi(c, ACTION_START, 21));
            set(am, nextTime(endMin(c)), pi(c, ACTION_END, 22));
        } catch (Exception e) { Log.e(TAG, "schedule", e); }
    }

    private static void set(AlarmManager am, long t, PendingIntent p) {
        boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
        try {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, p);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, p);
        } catch (SecurityException se) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, p);
        }
        Log.d(TAG, "alarm at " + new java.util.Date(t) + " exact=" + exact);
    }

    public static void cancel(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            am.cancel(pi(c, ACTION_START, 21));
            am.cancel(pi(c, ACTION_END, 22));
        } catch (Exception e) { Log.e(TAG, "cancel", e); }
    }
}
