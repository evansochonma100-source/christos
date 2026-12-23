package com.christos.prayer;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.HashSet;
import java.util.Set;

public class AlarmScheduler {
    public static final String PREFS_NAME = "christos_prefs";
    public static final String CHANNEL_ID = "christos_hourly_reminders";
    public static final String EXTRA_TYPE = "alarm_type";
    public static final String EXTRA_HOUR = "alarm_hour";
    public static final String EXTRA_IS_SNOOZE = "is_snooze";

    public static final int REQ_PRAYER = 1001;
    public static final int REQ_STUDY = 1002;
    public static final int REQ_SNOOZE = 1003;

    public static final int NOTIF_PRAYER = 2001;
    public static final int NOTIF_STUDY = 2002;
    public static final int NOTIF_TEST = 2003;

    private static final String[] WATCH_VERSES = new String[] {
            "Morning Watch — Commit thy works unto the LORD. (Prov. 16:3)",
            "Midday Watch — Evening, morning, and at noon, will I pray. (Ps. 55:17)",
            "Afternoon Watch — They that wait upon the LORD shall renew their strength. (Isa. 40:31)",
            "Evening Watch — Let my prayer be set forth before thee as incense. (Ps. 141:2)",
            "Night Watch — I will both lay me down in peace, and sleep. (Ps. 4:8)",
            "Dawn Watch — My voice shalt thou hear in the morning, O LORD. (Ps. 5:3)",
            "Still Watch — At midnight I will rise to give thanks unto thee. (Ps. 119:62)"
    };

    public static void ensureChannel(Context ctx) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return;

        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "Hourly Prayer & Bible Study",
                NotificationManager.IMPORTANCE_HIGH
        );
        channel.setDescription("Reminds you every hour mark to pray and study the Bible.");
        channel.enableVibration(true);
        channel.setVibrationPattern(new long[] { 0, 280, 180, 280 });
        Uri soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        channel.setSound(soundUri, attrs);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(channel);
    }

    public static void saveSettingsJson(Context ctx, String json) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString("settings_json", json).apply();
        scheduleNextAlarms(ctx);
    }

    public static JSONObject loadSettings(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String raw = prefs.getString("settings_json", null);
        try {
            if (raw != null && !raw.isEmpty()) {
                return new JSONObject(raw);
            }
        } catch (Exception ignored) {
        }
        JSONObject def = new JSONObject();
        try {
            def.put("enabled", true);
            def.put("prayerMinutes", 15);
            def.put("studyMinutes", 15);
            def.put("studyCadence", "half-hour");
            def.put("dailyStudyHour", 7);
            def.put("allDay", false);
            def.put("startHour", 6);
            def.put("endHour", 22);
            def.put("mutedHours", new JSONArray());
        } catch (Exception ignored) {
        }
        return def;
    }

    private static Set<Integer> getMutedHours(JSONObject s) {
        Set<Integer> muted = new HashSet<>();
        JSONArray arr = s.optJSONArray("mutedHours");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                muted.add(arr.optInt(i, -1));
            }
        }
        return muted;
    }

    private static boolean isHourAllowed(int hour, JSONObject s, Set<Integer> muted) {
        if (muted.contains(hour)) return false;
        if (s.optBoolean("allDay", false)) return true;
        int start = s.optInt("startHour", 6);
        int end = s.optInt("endHour", 22);
        if (start <= end) {
            return hour >= start && hour <= end;
        }
        return hour >= start || hour <= end;
    }

    private static int getStudyMinuteForHour(int hour, JSONObject s) {
        String cadence = s.optString("studyCadence", "half-hour");
        if ("half-hour".equals(cadence)) return 30;
        if ("back-to-back".equals(cadence)) {
            return Math.min(55, Math.max(5, s.optInt("prayerMinutes", 15)));
        }
        if ("daily".equals(cadence) && hour == s.optInt("dailyStudyHour", 7)) return 15;
        return -1;
    }

    public static void scheduleNextAlarms(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        cancelPending(ctx, am, REQ_PRAYER, "prayer");
        cancelPending(ctx, am, REQ_STUDY, "study");

        JSONObject s = loadSettings(ctx);
        if (!s.optBoolean("enabled", true)) {
            return;
        }

        Set<Integer> muted = getMutedHours(s);
        long now = System.currentTimeMillis();

        Calendar nextPrayer = findNextSlot(now, "prayer", s, muted);
        if (nextPrayer != null) {
            scheduleExactSafe(ctx, am, nextPrayer.getTimeInMillis(), REQ_PRAYER, "prayer", nextPrayer.get(Calendar.HOUR_OF_DAY), false);
        }

        Calendar nextStudy = findNextSlot(now, "study", s, muted);
        if (nextStudy != null) {
            scheduleExactSafe(ctx, am, nextStudy.getTimeInMillis(), REQ_STUDY, "study", nextStudy.get(Calendar.HOUR_OF_DAY), false);
        }
    }

    private static Calendar findNextSlot(long nowMs, String type, JSONObject s, Set<Integer> muted) {
        Calendar base = Calendar.getInstance();
        base.setTimeInMillis(nowMs);
        base.set(Calendar.SECOND, 0);
        base.set(Calendar.MILLISECOND, 0);

        for (int offsetH = 0; offsetH <= 48; offsetH++) {
            Calendar slot = (Calendar) base.clone();
            slot.set(Calendar.MINUTE, 0);
            slot.add(Calendar.HOUR_OF_DAY, offsetH);
            int hour = slot.get(Calendar.HOUR_OF_DAY);
            if (!isHourAllowed(hour, s, muted)) continue;

            if ("study".equals(type)) {
                int sm = getStudyMinuteForHour(hour, s);
                if (sm < 0) continue;
                slot.set(Calendar.MINUTE, sm);
            }

            if (slot.getTimeInMillis() > nowMs + 2500L) {
                return slot;
            }
        }
        return null;
    }

    public static void scheduleSnooze(Context ctx, String type, int hour) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long triggerAt = System.currentTimeMillis() + 5L * 60L * 1000L;
        scheduleExactSafe(ctx, am, triggerAt, REQ_SNOOZE, type, hour, true);
    }

    private static void cancelPending(Context ctx, AlarmManager am, int reqCode, String type) {
        Intent intent = new Intent(ctx, AlarmReceiver.class);
        intent.putExtra(EXTRA_TYPE, type);
        PendingIntent pi = PendingIntent.getBroadcast(
                ctx, reqCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        am.cancel(pi);
    }

    private static void scheduleExactSafe(Context ctx, AlarmManager am, long triggerMs, int reqCode, String type, int hour, boolean isSnooze) {
        Intent intent = new Intent(ctx, AlarmReceiver.class);
        intent.putExtra(EXTRA_TYPE, type);
        intent.putExtra(EXTRA_HOUR, hour);
        intent.putExtra(EXTRA_IS_SNOOZE, isSnooze);

        PendingIntent pi = PendingIntent.getBroadcast(
                ctx, reqCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi);
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi);
                }
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi);
            }
        } catch (SecurityException se) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi);
        }
    }

    public static void postReminderNotification(Context ctx, String type, int hour, boolean isTest) {
        ensureChannel(ctx);
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        JSONObject s = loadSettings(ctx);
        boolean isStudy = "study".equals(type);
        int mins = isStudy ? s.optInt("studyMinutes", 15) : s.optInt("prayerMinutes", 15);

        String title = isStudy
                ? "Christos — Bible Study (" + mins + "m)"
                : "Christos — Time to Pray (" + mins + "m)";
        String body = isStudy
                ? "Pause for " + mins + " minutes in Scripture. Tap to begin your study watch."
                : pickWatchVerse(hour);
        if (isTest) {
            title = "Christos Test — " + (isStudy ? "Bible Study" : "Time to Pray");
            body = "Hourly Android reminders are working! Tap to open Christos.";
        }

        Intent openIntent = new Intent(ctx, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        openIntent.putExtra(EXTRA_TYPE, type);
        openIntent.putExtra(EXTRA_HOUR, hour);
        int openReq = isStudy ? 3002 : (isTest ? 3003 : 3001);
        PendingIntent contentPi = PendingIntent.getActivity(
                ctx, openReq, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent snoozeIntent = new Intent(ctx, SnoozeReceiver.class);
        snoozeIntent.putExtra(EXTRA_TYPE, type);
        snoozeIntent.putExtra(EXTRA_HOUR, hour);
        snoozeIntent.putExtra("notif_id", isTest ? NOTIF_TEST : (isStudy ? NOTIF_STUDY : NOTIF_PRAYER));
        PendingIntent snoozePi = PendingIntent.getBroadcast(
                ctx, isStudy ? 4002 : 4001, snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Notification.Builder b = new Notification.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_cross)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setPriority(Notification.PRIORITY_HIGH)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setContentIntent(contentPi)
                .addAction(new Notification.Action.Builder(null, "Begin " + mins + "m", contentPi).build())
                .addAction(new Notification.Action.Builder(null, "Snooze 5m", snoozePi).build());

        int notifId = isTest ? NOTIF_TEST : (isStudy ? NOTIF_STUDY : NOTIF_PRAYER);
        nm.notify(notifId, b.build());
    }

    private static String pickWatchVerse(int hour) {
        if (hour >= 5 && hour <= 7) return WATCH_VERSES[5];
        if (hour >= 8 && hour <= 11) return WATCH_VERSES[0];
        if (hour >= 12 && hour <= 14) return WATCH_VERSES[1];
        if (hour >= 15 && hour <= 17) return WATCH_VERSES[2];
        if (hour >= 18 && hour <= 20) return WATCH_VERSES[3];
        if (hour >= 21 && hour <= 23) return WATCH_VERSES[4];
        return WATCH_VERSES[6];
    }
}
