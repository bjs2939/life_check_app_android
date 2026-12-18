package com.lifecheck.personal;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

public final class RoutineReminders extends BroadcastReceiver {
    private static final String FIRE = "com.lifecheck.personal.REMINDER";
    private static final String FIRE_EXPECTED = "com.lifecheck.personal.EXPECTED_START";
    static final String START_EXPECTED = "com.lifecheck.personal.START_EXPECTED_ROUTINE";
    static final String START = "com.lifecheck.personal.START_REMINDER";
    static final String ID = "reminderId";
    private static final String CHANNEL = "routine_reminders";

    @Override public void onReceive(Context context, Intent intent) {
        if (LifeCheckReminders.FIRE.equals(intent.getAction())) {
            LifeCheckReminders.fire(context, intent);
            return;
        }
        if (AffirmationReminder.FIRE.equals(intent.getAction())) {
            LifeCheckReminders.migrateDailyAffirmation(context);
            return;
        }
        try (RoutineStore store = new RoutineStore(context)) {
            if (FIRE_EXPECTED.equals(intent.getAction())) {
                RoutineStore.Routine routine = store.find(intent.getLongExtra(ID, -1));
                if (routine == null || routine.expectedStart < 0) return;
                if (intent.getIntExtra("expectedStart", -1) != routine.expectedStart
                        || intent.getIntExtra("weekdays", -1) != routine.weekdays) return;
                scheduleExpected(context, routine);
                notify(context, routine.id, routine.name, true);
                return;
            }
            if (!FIRE.equals(intent.getAction())) {
                scheduleAll(context, store);
                return;
            }
            long id = intent.getLongExtra(ID, -1);
            RoutineStore.Reminder reminder = store.reminder(id);
            if (reminder == null) return;
            schedule(context, reminder);
            RoutineStore.Routine routine = store.find(reminder.routineId);
            if (routine != null) notify(context, reminder.id, routine.name, false);
        }
    }

    static void scheduleAll(Context context, RoutineStore store) {
        for (RoutineStore.Reminder reminder : store.reminders()) schedule(context, reminder);
        for (RoutineStore.Routine routine : store.list()) {
            if (routine.expectedStart >= 0) scheduleExpected(context, routine);
        }
        LifeCheckReminders.migrateDailyAffirmation(context);
        LifeCheckReminders.scheduleAll(context);
    }

    static boolean exactAllowed(Context context) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        return Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms();
    }

    static void schedule(Context context, RoutineStore.Reminder reminder) {
        long next = ReminderSchedule.next(System.currentTimeMillis(), reminder.hour, reminder.minute, reminder.days);
        scheduleAlarm(context, alarmIntent(context, reminder.id), next);
    }

    static void scheduleExpected(Context context, RoutineStore.Routine routine) {
        if (routine.expectedStart < 0) {
            cancelExpected(context, routine.id);
            return;
        }
        int days = routine.weekdays == 0 ? ReminderSchedule.EVERY_DAY : routine.weekdays;
        long next = ReminderSchedule.next(System.currentTimeMillis(), routine.expectedStart / 60,
                routine.expectedStart % 60, days);
        Intent intent = expectedAlarm(context, routine.id).putExtra("expectedStart", routine.expectedStart)
                .putExtra("weekdays", routine.weekdays);
        PendingIntent pending = PendingIntent.getBroadcast(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        scheduleAlarm(context, pending, next);
    }

    static void cancelExpected(Context context, long routineId) {
        PendingIntent pending = PendingIntent.getBroadcast(context, 0, expectedAlarm(context, routineId),
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (pending != null) {
            context.getSystemService(AlarmManager.class).cancel(pending);
            pending.cancel();
        }
        context.getSystemService(NotificationManager.class).cancel(expectedTag(routineId), 1);
    }

    static String expectedTag(long id) {
        return "expected:" + id;
    }

    private static Intent expectedAlarm(Context context, long id) {
        return new Intent(context, RoutineReminders.class).setAction(FIRE_EXPECTED)
                .setData(Uri.parse("lifecheck://expected/" + id)).putExtra(ID, id);
    }

    static void scheduleAlarm(Context context, PendingIntent pending, long next) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        try {
            if (exactAllowed(context)) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending);
                return;
            }
        } catch (SecurityException permissionChanged) {
            // Fall back if exact-alarm access changed between checking and scheduling.
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending);
    }

    static void cancel(Context context, long id) {
        PendingIntent pending = alarmIntent(context, id);
        context.getSystemService(AlarmManager.class).cancel(pending);
        pending.cancel();
        context.getSystemService(NotificationManager.class).cancel(Long.toString(id), 1);
    }

    private static PendingIntent alarmIntent(Context context, long id) {
        Intent intent = new Intent(context, RoutineReminders.class).setAction(FIRE)
                .setData(Uri.parse("lifecheck://reminder/" + id)).putExtra(ID, id);
        return PendingIntent.getBroadcast(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void notify(Context context, long id, String name, boolean expected) {
        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                    "Routine reminders", NotificationManager.IMPORTANCE_HIGH));
        }
        Intent intent = new Intent(context, MainActivity.class).setAction(expected ? START_EXPECTED : START)
                .setData(Uri.parse((expected ? "lifecheck://start-expected/" : "lifecheck://start/") + id)).putExtra(ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent start = PendingIntent.getActivity(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, CHANNEL) : new Notification.Builder(context);
        builder.setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("Start " + name).setContentText("Your routine is ready.")
                .setContentIntent(start).setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .addAction(new Notification.Action.Builder(null, "Start routine", start).build());
        if (Build.VERSION.SDK_INT < 26) {
            builder.setDefaults(Notification.DEFAULT_SOUND).setPriority(Notification.PRIORITY_HIGH);
        }
        manager.notify(expected ? expectedTag(id) : Long.toString(id), 1, builder.build());
    }
}
