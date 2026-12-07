package com.lifecheck.wear;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.google.android.gms.wearable.MessageClient;
import com.google.android.gms.wearable.MessageEvent;
import com.google.android.gms.wearable.Node;
import com.google.android.gms.wearable.Wearable;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class WatchActivity extends Activity implements MessageClient.OnMessageReceivedListener {
    private static final String REQUEST = "/lifecheck/watch/v1/request";
    private static final String STATE = "/lifecheck/watch/v1/state";
    private static final String[] SAMPLE = {"Get ready", "Focus", "Wrap up"};
    private static final int[] COLORS = {0xff194e45, 0xff343f75, 0xff733c51};
    private static final int[] DURATIONS = {10, 20, 10};
    private static final int BACKGROUND = 0xff13231d;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable clock = this::tick;
    private final Runnable poll = this::pollPhone;
    private MessageClient messages;
    private LinearLayout page;
    private TextView timer;
    private JSONObject remote;
    private String node;
    private String rendered;
    private String cueTask;
    private long lastResponse;
    private long lastRequest;
    private long deadline;
    private long pausedTime;
    private boolean paused;
    private boolean visible;
    private boolean sample;
    private boolean sampleFinished;
    private int sampleIndex;
    private int lastCue = 4;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        messages = Wearable.getMessageClient(this);
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        messages.addListener(this);
        tick();
        pollPhone();
    }

    @Override protected void onPause() {
        visible = false;
        messages.removeListener(this);
        handler.removeCallbacksAndMessages(null);
        super.onPause();
    }

    private void pollPhone() {
        if (!visible) return;
        if (!sample && !sampleFinished) {
            Wearable.getNodeClient(this).getConnectedNodes().addOnSuccessListener(nodes -> {
                if (!visible) return;
                if (node != null && nodes.stream().noneMatch(device -> device.getId().equals(node))) node = null;
                if (node == null) {
                    for (Node device : nodes) {
                        if (node == null || device.isNearby()) node = device.getId();
                        if (device.isNearby()) break;
                    }
                }
                if (node != null) send("state", 0);
            });
            if (remote != null && SystemClock.elapsedRealtime() - lastResponse > 6500) {
                remote = null;
                render();
            }
        }
        handler.postDelayed(poll, 1500);
    }

    private void send(String command, long routineId) {
        if (node == null) return;
        try {
            JSONObject request = new JSONObject();
            request.put("command", command).put("routineId", routineId);
            request.put("requestTime", SystemClock.elapsedRealtime());
            if (remote != null) {
                request.put("run", remote.optString("run"));
                request.put("index", remote.optInt("index", -1));
                request.put("sequence", remote.optInt("sequence", -1));
            }
            messages.sendMessage(node, REQUEST, request.toString().getBytes(StandardCharsets.UTF_8));
        } catch (JSONException invalid) {
            throw new IllegalStateException(invalid);
        }
    }

    @Override public void onMessageReceived(MessageEvent event) {
        if (!STATE.equals(event.getPath())) return;
        String sender = event.getSourceNodeId();
        byte[] data = event.getData().clone();
        runOnUiThread(() -> {
            if (!visible || sample || sampleFinished || !sender.equals(node)) return;
            try {
                JSONObject update = new JSONObject(new String(data, StandardCharsets.UTF_8));
                long request = update.optLong("requestTime");
                long now = SystemClock.elapsedRealtime();
                if (request < lastRequest || request > now) return;
                lastRequest = request;
                if (remote != null && remote.has("run") && !update.has("run")
                        && remote.optInt("index") + 1 == remote.optInt("total")
                        && !paused && deadline - now < 1700) buzz(true);
                remote = update;
                lastResponse = now;
                paused = update.optBoolean("paused");
                pausedTime = update.optLong("remaining");
                deadline = now + Math.max(0, pausedTime - Math.min(1000, (now - request) / 2));
                render();
            } catch (JSONException ignored) {
                // Ignore messages outside this prototype protocol.
            }
        });
    }

    private void tick() {
        if (sample && !paused && deadline <= SystemClock.elapsedRealtime()) {
            if (sampleIndex + 1 < SAMPLE.length) {
                sampleIndex++;
                deadline += DURATIONS[sampleIndex] * 1000L;
                render();
            } else {
                sample = false;
                sampleFinished = true;
                buzz(true);
                render();
            }
        }
        if (timer != null) {
            long left = paused ? pausedTime : Math.max(0, deadline - SystemClock.elapsedRealtime());
            int seconds = (int) ((left + 999) / 1000);
            timer.setText(String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60));
            if (!paused && seconds >= 1 && seconds <= 3 && seconds < lastCue) {
                lastCue = seconds;
                buzz(false);
            }
        }
        if (visible) handler.postDelayed(clock, 100);
    }

    private void render() {
        boolean running = sample || (remote != null && remote.has("run"));
        String key = sample ? "sample" + sampleIndex + paused : sampleFinished ? "complete"
                : running ? remote.optString("run") + ":" + remote.optInt("index") + ":"
                    + remote.optString("task") + ":" + remote.optInt("color") + ":" + paused
                : remote == null ? "offline" : remote.optJSONArray("routines") + "";
        String taskKey = sample ? "sample:" + sampleIndex : running
                ? remote.optString("run") + ":" + remote.optInt("index") : "";
        if (!taskKey.equals(cueTask)) {
            cueTask = taskKey;
            lastCue = 4;
        }
        if (key.equals(rendered)) return;
        rendered = key;
        timer = null;
        if (running) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        page.setPadding(dp(22), dp(17), dp(22), dp(17));
        scroll.addView(page);
        setContentView(scroll);

        if (!running) {
            scroll.setBackgroundColor(BACKGROUND);
            title(sampleFinished ? "Routine complete" : "LifeCheck", 23, Color.WHITE);
            if (sampleFinished) {
                button(page, "Back to routines", () -> {
                    sampleFinished = false;
                    remote = null;
                    render();
                });
                return;
            }
            if (remote == null) title("Open LifeCheck on your phone", 15, Color.WHITE);
            else {
                JSONArray routines = remote.optJSONArray("routines");
                if (routines != null && routines.length() == 0) title("Create a routine on your phone", 15, Color.WHITE);
                for (int i = 0; routines != null && i < routines.length(); i++) {
                    JSONObject routine = routines.optJSONObject(i);
                    if (routine != null) button(page, routine.optString("name"), () -> send("start", routine.optLong("id")));
                }
            }
            button(page, "Try sample", () -> {
                sample = true;
                sampleIndex = 0;
                paused = false;
                deadline = SystemClock.elapsedRealtime() + DURATIONS[0] * 1000L;
                lastCue = 4;
                render();
            });
            return;
        }

        int background = sample ? COLORS[sampleIndex] : remote.optInt("color", COLORS[0]);
        int foreground = Color.luminance(background) > 0.179f ? Color.BLACK : Color.WHITE;
        scroll.setBackgroundColor(background);
        String taskName = sample ? SAMPLE[sampleIndex] : remote.optString("task");
        int index = sample ? sampleIndex : remote.optInt("index");
        int total = sample ? SAMPLE.length : remote.optInt("total");
        title((index + 1) + " / " + total, 13, foreground);
        TextView task = title(taskName, 19, foreground);
        task.setMaxLines(2);
        task.setEllipsize(TextUtils.TruncateAt.END);
        timer = title("0:00", 37, foreground);
        LinearLayout moves = new LinearLayout(this);
        page.addView(moves, new LinearLayout.LayoutParams(-1, -2));
        Button back = button(moves, "Back", () -> step(-1));
        back.setEnabled(index > 0);
        button(moves, "Next", () -> step(1));
        button(page, paused ? "Resume" : "Pause", this::togglePause);
        if (sample) button(page, "End sample", () -> {
            sample = false;
            remote = null;
            render();
        });
    }

    private void step(int direction) {
        if (!sample) {
            send(direction < 0 ? "back" : "next", 0);
        } else if (sampleIndex + direction >= SAMPLE.length) {
            deadline = SystemClock.elapsedRealtime();
            paused = false;
        } else if (sampleIndex + direction >= 0) {
            sampleIndex += direction;
            pausedTime = DURATIONS[sampleIndex] * 1000L;
            deadline = SystemClock.elapsedRealtime() + pausedTime;
            lastCue = 4;
            render();
        }
    }

    private void togglePause() {
        if (!sample) send("pause", 0);
        else {
            long now = SystemClock.elapsedRealtime();
            if (paused) deadline = now + pausedTime;
            else pausedTime = Math.max(1, deadline - now);
            paused = !paused;
            render();
        }
    }

    private TextView title(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER);
        page.addView(view, new LinearLayout.LayoutParams(-1, -2));
        return view;
    }

    private Button button(LinearLayout parent, String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextColor(Color.WHITE);
        button.setTextSize(13);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(4), 0, dp(4), 0);
        button.setBackgroundTintList(ColorStateList.valueOf(0xff264f43));
        parent.addView(button, parent == page ? new LinearLayout.LayoutParams(-1, dp(42))
                : new LinearLayout.LayoutParams(0, dp(42), 1));
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private void buzz(boolean complete) {
        Vibrator motor = getSystemService(Vibrator.class);
        if (motor == null || !motor.hasVibrator()) return;
        motor.vibrate(complete ? VibrationEffect.createWaveform(new long[]{0, 85, 95, 180}, -1)
                : VibrationEffect.createOneShot(50, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
