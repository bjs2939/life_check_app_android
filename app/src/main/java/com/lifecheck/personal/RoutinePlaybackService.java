package com.lifecheck.personal;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

// Service and activity callbacks share the main looper. Only the visible owner advances the run.
public final class RoutinePlaybackService extends Service {
    static final String OPEN_TIMER = "com.lifecheck.personal.OPEN_TIMER";
    private static final String CHANNEL = "routine_playback";
    private static final int NOTIFICATION_ID = 84;
    private static RoutinePlaybackService instance;
    private static RoutineRun current;
    private static boolean activityVisible;
    private static boolean appForeground;
    private static boolean startPending;
    private static RunAudio audio;
    private static int audioUsers;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::tick;
    private final Runnable stopIfIdle = () -> {
        if (current == null) stopSelf();
    };
    private RoutineStore store;
    private PowerManager.WakeLock wakeLock;
    private long wakeRenewAt;
    private RunAudio output;
    private com.google.android.gms.wearable.MessageClient watchMessages;
    private final com.google.android.gms.wearable.MessageClient.OnMessageReceivedListener watchListener = event -> {
        if (!WatchLink.REQUEST.equals(event.getPath()) || event.getData().length > 4096) return;
        String sender = event.getSourceNodeId();
        byte[] data = event.getData().clone();
        handler.post(() -> handleWatchRequest(sender, data));
    };

    static RunAudio acquireAudio(Context context) {
        if (audio == null) audio = new RunAudio(context.getApplicationContext());
        audioUsers++;
        return audio;
    }

    static void releaseAudio() {
        if (--audioUsers != 0) return;
        audio.close();
        audio = null;
    }

    static RoutineRun current() {
        return current;
    }

    static void setAppForeground(Context context, boolean foreground) {
        appForeground = foreground;
        if (foreground) TaskChangeBanner.clear(context);
    }

    static void setActivityVisible(boolean visible) {
        activityVisible = visible;
        if (instance != null) instance.updateOwner();
    }

    static void publish(RoutineRun run) {
        current = run;
        if (instance != null) instance.updateOwner();
    }

    static boolean ensureStarted(Context context) {
        if (current == null || instance != null || startPending) return true;
        startPending = true;
        Intent intent = new Intent(context, RoutinePlaybackService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
            else context.startService(intent);
            return true;
        } catch (IllegalStateException | SecurityException unavailable) {
            startPending = false;
            return false;
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        store = new RoutineStore(this);
        output = acquireAudio(this);
        watchMessages = com.google.android.gms.wearable.Wearable.getMessageClient(this);
        watchMessages.addListener(watchListener);
        PowerManager power = getSystemService(PowerManager.class);
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LifeCheck:RoutinePlayback");
        wakeLock.setReferenceCounted(false);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIFICATION_ID, notification());
        instance = this;
        startPending = false;
        if (intent == null && current == null) {
            try {
                current = RoutineRun.restore(this, store.activeRun());
                if (current != null) output.setVolume(current.volume);
            } catch (org.json.JSONException invalid) {
                stopSelf();
                return START_NOT_STICKY;
            }
        }
        updateOwner();
        return START_STICKY;
    }

    private Notification notification() {
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "Active routine",
                    NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
            builder = new Notification.Builder(this, CHANNEL);
        } else {
            builder = new Notification.Builder(this).setPriority(Notification.PRIORITY_LOW);
        }
        Intent intent = new Intent(this, MainActivity.class).setAction(OPEN_TIMER)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent open = PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return builder.setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("LifeCheck routine")
                .setContentText("Tap to return to your timer")
                .setContentIntent(open).setOngoing(true).setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PRIVATE).build();
    }

    private void updateOwner() {
        handler.removeCallbacks(tick);
        handler.removeCallbacks(stopIfIdle);
        if (current == null) {
            TaskChangeBanner.clear(this);
            handler.postDelayed(stopIfIdle, RunAudio.COMPLETION_AUDIO_MS);
        } else if (!activityVisible && !current.paused) {
            updateWakeLock(SystemClock.elapsedRealtime());
            handler.post(tick);
        } else {
            releaseWakeLock();
        }
    }

    private void warnLargeRoutine(RoutineRun run) {
        if (run.tasks.size() > 300) android.widget.Toast.makeText(this,
                run.tasks.size() + " tasks. Splitting this routine is recommended.", android.widget.Toast.LENGTH_LONG).show();
    }

    private void tick() {
        RoutineRun run = current;
        if (activityVisible || run == null || run.paused) {
            updateOwner();
            return;
        }
        long now = SystemClock.elapsedRealtime();
        int initial = run.index;
        while (run.deadline <= now) {
            long due = run.deadline;
            run.zeroCue(output, now, due);
            String task = run.advance(due);
            long timestamp = System.currentTimeMillis() - (now - due);
            if (run.index >= run.tasks.size()) {
                run.finish(this, store, "Timer finished", task, timestamp, "Finished");
                warnLargeRoutine(run);
                output.routineComplete(timestamp);
                publish(null);
                return;
            }
            run.checkpoint(this, store, "Timer finished", task, timestamp, false);
        }
        if (!appForeground && run.index != initial) TaskChangeBanner.show(this, run);
        updateWakeLock(now);
        run.cue(output, now);
        long left = run.deadline - now;
        long wait = Math.max(1, (left - 1) % 1000 + 1);
        long nextCue = Math.max(run.announceAt, run.zeroToneUntil);
        if (nextCue > now) wait = Math.min(wait, nextCue - now);
        handler.postDelayed(tick, wait);
    }

    private void handleWatchRequest(String node, byte[] data) {
        if (activityVisible) return;
        try {
            org.json.JSONObject request = WatchLink.request(data);
            RoutineRun run = current;
            long now = SystemClock.elapsedRealtime();
            int initial = run == null ? -1 : run.index;
            if (WatchLink.matches(run, request) && (run.paused || run.deadline > now)) {
                String action = null;
                String task = run.currentTask().name;
                switch (request.optString("command")) {
                    case "pause":
                        if (run.paused) run.deadline = now + run.remaining;
                        else run.remaining = Math.max(1, run.timeLeft(now));
                        run.paused = !run.paused;
                        if (run.paused) output.silence();
                        action = run.paused ? "Paused" : "Resumed";
                        break;
                    case "back":
                        if (run.index > 0) {
                            output.silence();
                            run.index--;
                            run.remaining = run.currentTask().durationMs;
                            run.deadline = now + run.remaining;
                            task = run.currentTask().name;
                            action = "Returned to previous task";
                        }
                        break;
                    case "next":
                        output.silence();
                        task = run.advance(now);
                        if (run.index >= run.tasks.size()) {
                            long time = System.currentTimeMillis();
                            run.finish(this, store, "Skipped", task, time, "Finished");
                            warnLargeRoutine(run);
                            output.routineComplete(time);
                            publish(null);
                        } else action = "Skipped";
                        break;
                    default:
                        break;
                }
                if (action != null) {
                    run.checkpoint(this, store, action, task, System.currentTimeMillis(), false);
                    updateOwner();
                }
            }
            if (!appForeground && current != null && current.index != initial) TaskChangeBanner.show(this, current);
            WatchLink.sendState(watchMessages, node, request, current, store);
        } catch (org.json.JSONException ignored) {
            // Ignore messages outside the watch protocol.
        }
    }

    private void updateWakeLock(long now) {
        if (!wakeLock.isHeld() || now >= wakeRenewAt) {
            wakeLock.acquire(120000L);
            wakeRenewAt = now + 60000L;
        }
    }

    private void releaseWakeLock() {
        if (wakeLock.isHeld()) wakeLock.release();
        wakeRenewAt = 0;
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    @Override public void onDestroy() {
        if (instance == this) instance = null;
        handler.removeCallbacksAndMessages(null);
        releaseWakeLock();
        watchMessages.removeListener(watchListener);
        releaseAudio();
        store.close();
        super.onDestroy();
    }
}
