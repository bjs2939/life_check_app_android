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
import android.os.Build;

final class AffirmationReminder {
    static final String FIRE = "com.lifecheck.personal.AFFIRMATION";
    private static final String CHANNEL = "affirmation_reminders";
    private static final int NOTIFICATION_ID = 87;

    static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("affirmations", Context.MODE_PRIVATE);
    }

    private static PendingIntent alarm(Context context) {
        return PendingIntent.getBroadcast(context, 0,
                new Intent(context, RoutineReminders.class).setAction(FIRE),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void schedule(Context context) {
        SharedPreferences saved = settings(context);
        PendingIntent alarm = alarm(context);
        if (!saved.getBoolean("enabled", false)) {
            context.getSystemService(AlarmManager.class).cancel(alarm);
            return;
        }
        long next = ReminderSchedule.next(System.currentTimeMillis(), saved.getInt("hour", 8),
                saved.getInt("minute", 0), 0b1111111);
        RoutineReminders.scheduleAlarm(context, alarm, next);
    }

    static void fire(Context context) {
        SharedPreferences saved = settings(context);
        if (!saved.getBoolean("enabled", false)) return;
        schedule(context);
        String message = saved.getString("message", "").trim();
        if (!message.isEmpty()) notify(context, message);
    }

    static boolean notify(Context context, String message) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled() || (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)) {
            return false;
        }
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                    "Affirmation reminders", NotificationManager.IMPORTANCE_DEFAULT));
            builder = new Notification.Builder(context, CHANNEL);
        } else {
            builder = new Notification.Builder(context).setDefaults(Notification.DEFAULT_SOUND);
        }
        builder.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("LifeCheck affirmation")
                .setContentText(message).setStyle(new Notification.BigTextStyle().bigText(message))
                .setShowWhen(false).setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true);
        manager.notify(NOTIFICATION_ID, builder.build());
        return true;
    }
}
