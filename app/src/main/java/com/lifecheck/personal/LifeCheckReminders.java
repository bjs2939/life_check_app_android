package com.lifecheck.personal;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class LifeCheckReminders {
    static final String FIRE = "com.lifecheck.personal.LIFE_REMINDER";
    private static final String CHANNEL = "lifecheck_reminders";
    static final int[] DEFAULT_LEADS = {60, 30, 15, 5, 0};

    static final class Reminder {
        final String id, title, message, revision;
        final int year, month, day, hour, minute, repeat;
        final int[] leads;

        Reminder(String id, String title, String message, int year, int month, int day, int hour,
                int minute, int repeat, int[] leads) {
            this(id, title, message, year, month, day, hour, minute, repeat, leads, UUID.randomUUID().toString());
        }

        private Reminder(String id, String title, String message, int year, int month, int day, int hour,
                int minute, int repeat, int[] leads, String revision) {
            this.id = id;
            this.title = title;
            this.message = message;
            this.year = year;
            this.month = month;
            this.day = day;
            this.hour = hour;
            this.minute = minute;
            this.repeat = repeat;
            this.leads = leads.clone();
            this.revision = revision;
        }

        long next(int slot, long now) {
            return ReminderOccurrence.nextAlert(now, year, month, day, hour, minute, repeat, leads[slot]);
        }
    }

    static List<Reminder> list(Context context) {
        List<Reminder> reminders = new ArrayList<>();
        try {
            JSONArray rows = new JSONArray(prefs(context).getString("reminders", "[]"));
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                JSONArray offsets = row.getJSONArray("leads");
                if (offsets.length() == 0 || offsets.length() > 5) continue;
                int[] leads = new int[offsets.length()];
                for (int j = 0; j < leads.length; j++) leads[j] = offsets.getInt(j);
                reminders.add(new Reminder(row.getString("id"), row.getString("title"), row.getString("message"),
                        row.getInt("year"), row.getInt("month"), row.getInt("day"), row.getInt("hour"),
                        row.getInt("minute"), row.getInt("repeat"), leads, row.getString("revision")));
            }
        } catch (JSONException invalid) {
            // Preferences contain only records created by the reminder editor.
        }
        return reminders;
    }

    static void save(Context context, Reminder updated) {
        List<Reminder> reminders = list(context);
        for (int i = reminders.size() - 1; i >= 0; i--) {
            if (reminders.get(i).id.equals(updated.id)) reminders.remove(i);
        }
        reminders.add(updated);
        write(context, reminders);
        schedule(context, updated);
    }

    static void delete(Context context, Reminder removed) {
        List<Reminder> reminders = list(context);
        for (int i = reminders.size() - 1; i >= 0; i--) {
            if (reminders.get(i).id.equals(removed.id)) reminders.remove(i);
        }
        write(context, reminders);
        for (int slot = 0; slot < removed.leads.length; slot++) {
            PendingIntent pending = alarm(context, removed, slot, 0);
            context.getSystemService(AlarmManager.class).cancel(pending);
            pending.cancel();
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("lifecheck_calendar_reminders", Context.MODE_PRIVATE);
    }

    private static void write(Context context, List<Reminder> reminders) {
        JSONArray rows = new JSONArray();
        try {
            for (Reminder reminder : reminders) {
                JSONArray leads = new JSONArray();
                for (int minutes : reminder.leads) leads.put(minutes);
                rows.put(new JSONObject().put("id", reminder.id).put("title", reminder.title)
                        .put("message", reminder.message).put("revision", reminder.revision)
                        .put("year", reminder.year).put("month", reminder.month).put("day", reminder.day)
                        .put("hour", reminder.hour).put("minute", reminder.minute).put("repeat", reminder.repeat)
                        .put("leads", leads));
            }
        } catch (JSONException unexpected) {
            throw new IllegalStateException(unexpected);
        }
        prefs(context).edit().putString("reminders", rows.toString()).apply();
    }

    static void migrateDailyAffirmation(Context context) {
        SharedPreferences legacy = AffirmationReminder.settings(context);
        if (!legacy.getBoolean("enabled", false)) return;
        String text = legacy.getString("message", "").trim();
        if (!text.isEmpty()) {
            java.util.Calendar today = java.util.Calendar.getInstance();
            boolean alreadyMoved = false;
            for (Reminder reminder : list(context)) {
                if ("legacy-daily-affirmation".equals(reminder.id)) alreadyMoved = true;
            }
            if (!alreadyMoved) {
                save(context, new Reminder("legacy-daily-affirmation", "Daily affirmation", text,
                        today.get(java.util.Calendar.YEAR), today.get(java.util.Calendar.MONTH),
                        today.get(java.util.Calendar.DAY_OF_MONTH), legacy.getInt("hour", 8),
                        legacy.getInt("minute", 0), 1, new int[]{0}));
            }
        }
        legacy.edit().putBoolean("enabled", false).apply();
        AffirmationReminder.schedule(context);
    }

    static void scheduleAll(Context context) {
        for (Reminder reminder : list(context)) schedule(context, reminder);
    }

    private static void schedule(Context context, Reminder reminder) {
        for (int slot = 0; slot < reminder.leads.length; slot++) scheduleSlot(context, reminder, slot);
    }

    private static void scheduleSlot(Context context, Reminder reminder, int slot) {
        long next = reminder.next(slot, System.currentTimeMillis());
        PendingIntent pending = alarm(context, reminder, slot, next);
        if (next > 0) RoutineReminders.scheduleAlarm(context, pending, next);
        else {
            context.getSystemService(AlarmManager.class).cancel(pending);
            pending.cancel();
        }
    }

    private static PendingIntent alarm(Context context, Reminder reminder, int slot, long time) {
        Intent intent = new Intent(context, RoutineReminders.class).setAction(FIRE)
                .setData(Uri.parse("lifecheck://life-reminders/" + reminder.id + "/" + slot))
                .putExtra("id", reminder.id).putExtra("slot", slot)
                .putExtra("revision", reminder.revision).putExtra("time", time);
        return PendingIntent.getBroadcast(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void fire(Context context, Intent intent) {
        long time = intent.getLongExtra("time", -1);
        int slot = intent.getIntExtra("slot", -1);
        if (time < 0 || slot < 0 || slot >= 5) return;
        for (Reminder reminder : list(context)) {
            if (!reminder.id.equals(intent.getStringExtra("id"))
                    || !reminder.revision.equals(intent.getStringExtra("revision")) || slot >= reminder.leads.length) continue;
            scheduleSlot(context, reminder, slot);
            notify(context, reminder, slot, time);
            return;
        }
    }

    private static void notify(Context context, Reminder reminder, int slot, long time) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled() || (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED)) return;
        Notification.Builder notification;
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                    "LifeCheck reminders and affirmations", NotificationManager.IMPORTANCE_DEFAULT));
            notification = new Notification.Builder(context, CHANNEL);
        } else {
            notification = new Notification.Builder(context).setDefaults(Notification.DEFAULT_SOUND);
        }
        String detail = reminder.leads[slot] == 0 ? "Scheduled time" : reminder.leads[slot] + " min before";
        String body = reminder.message.isEmpty() ? detail : reminder.message;
        Intent open = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openApp = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE);
        notification.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(reminder.title)
                .setContentText(body).setStyle(new Notification.BigTextStyle().bigText(body))
                .setSubText(detail).setWhen(time).setContentIntent(openApp)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(false);
        manager.notify("life:" + reminder.id + ":" + slot + ":" + time, 1, notification.build());
    }
}
