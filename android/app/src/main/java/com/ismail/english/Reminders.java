package com.ismail.english;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.util.Calendar;
import java.util.Random;

/**
 * The daily reminders: three slots (morning, afternoon, evening), each with its
 * own pool of messages so he does not read the same sentence every day.
 *
 * Scheduling is AlarmManager RTC_WAKEUP with setAndAllowWhileIdle, which needs
 * no special permission and still fires with the app closed. After every
 * notification the next slot is booked again, and BootReceiver does the same
 * after a phone restart.
 */
public final class Reminders {

    public static final String PREFS = "eng_app";
    public static final String KEY_ON = "reminders_on";
    public static final String KEY_SET = "reminders_set";
    private static final String KEY_LAST = "reminder_last_";

    /** Hours of the three daily reminders (local time). */
    private static final int[] HOURS = {9, 15, 21};

    private static final String[] MORNING = {
            "صباح الخير يا إسماعيل ☀️ خمس دقايق إنجليزي قبل ما يومك يبدأ؟",
            "يوم جديد، وعشر كلمات جداد مستنيينك 📚",
            "قهوتك وكلمتين إنجليزي، وبعدها ابدأ يومك ☕",
            "أحسن بداية: كلمة إنجليزي جديدة قبل ما تنزل 🚀",
            "١٠ كلمات بس، وتبقى سبقت نفسك من امبارح 💪"
    };
    private static final String[] AFTERNOON = {
            "وقفة صغيرة في النص: خمس دقايق إنجليزي وترجع شغلك ⚡",
            "إنجليزي الشغل والمشاوير مستنيك، خمس دقايق كفاية 🚚",
            "لو خلصت ٥ كلمات دلوقتي، هتوصل بالليل مرتاح 😌",
            "خد بريك ٣ دقايق وحل مراجعة سريعة 🧠",
            "فاضل شوية على هدف النهاردة، كمّلهم 📈"
    };
    private static final String[] EVENING = {
            "قبل ما تنام: خمس دقايق إنجليزي وتنام مبسوط 🌙",
            "آخر فرصة النهاردة، كلماتك مستنياك 📖",
            "المراجعة بالليل بتثبّت أكتر، جرّبها 🌜",
            "اقفل يومك بعشر كلمات، وسلسلتك تزيد 🔥",
            "كلمة جديدة النهاردة، ويومك يبقى يوم كسبان ✅"
    };

    private Reminders() {
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context context) {
        return prefs(context).getBoolean(KEY_ON, false);
    }

    /** Turns the reminders on or off and books or cancels the next one. */
    public static boolean setEnabled(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_ON, on).putBoolean(KEY_SET, true).apply();
        if (on) {
            scheduleNext(context);
        } else {
            cancel(context);
        }
        return on;
    }

    static void cancel(Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return;
        }
        am.cancel(pending(context));
    }

    /** Books the next reminder slot after now. Safe to call any number of times. */
    public static void scheduleNext(Context context) {
        if (!enabled(context)) {
            return;
        }
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return;
        }
        long at = nextTrigger();
        PendingIntent pi = pending(context);
        am.cancel(pi);
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, at, pi);
            }
        } catch (SecurityException ignored) {
            // nothing else we can do; the next app start tries again
        }
    }

    private static PendingIntent pending(Context context) {
        Intent intent = new Intent(context, ReminderReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getBroadcast(context, 0, intent, flags);
    }

    private static long nextTrigger() {
        Calendar now = Calendar.getInstance();
        Calendar best = null;
        for (int hour : HOURS) {
            Calendar candidate = Calendar.getInstance();
            candidate.set(Calendar.HOUR_OF_DAY, hour);
            candidate.set(Calendar.MINUTE, 0);
            candidate.set(Calendar.SECOND, 0);
            candidate.set(Calendar.MILLISECOND, 0);
            if (candidate.after(now)) {
                if (best == null || candidate.before(best)) {
                    best = candidate;
                }
            }
        }
        if (best == null) {
            best = Calendar.getInstance();
            best.add(Calendar.DAY_OF_YEAR, 1);
            best.set(Calendar.HOUR_OF_DAY, HOURS[0]);
            best.set(Calendar.MINUTE, 0);
            best.set(Calendar.SECOND, 0);
            best.set(Calendar.MILLISECOND, 0);
        }
        return best.getTimeInMillis();
    }

    /** The message for the slot we are in now, never the same twice in a row. */
    static String messageFor(Context context) {
        Calendar now = Calendar.getInstance();
        int hour = now.get(Calendar.HOUR_OF_DAY);
        int slot;
        String[] pool;
        if (hour < 12) {
            slot = 0;
            pool = MORNING;
        } else if (hour < 18) {
            slot = 1;
            pool = AFTERNOON;
        } else {
            slot = 2;
            pool = EVENING;
        }
        String key = KEY_LAST + slot;
        int last = prefs(context).getInt(key, -1);
        Random random = new Random();
        int pick = random.nextInt(pool.length);
        if (pool.length > 1 && pick == last) {
            pick = (pick + 1 + random.nextInt(pool.length - 1)) % pool.length;
        }
        prefs(context).edit().putInt(key, pick).apply();
        return pool[pick];
    }
}
