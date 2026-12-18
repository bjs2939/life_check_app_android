package com.lifecheck.personal;

import android.content.Context;
import android.os.SystemClock;
import android.provider.Settings;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class RoutineRun {
    String id = UUID.randomUUID().toString();
    String name;
    long routineId;
    final java.util.IdentityHashMap<RoutineStore.Task, Integer> savedPositions = new java.util.IdentityHashMap<>();
    final List<RoutineStore.Task> tasks = new ArrayList<>();
    int index;
    int sequence;
    long deadline;
    long remaining;
    boolean paused;
    int volume = 100;

    void linkInOrder() {
        savedPositions.clear();
        for (int i = 0; i < tasks.size(); i++) savedPositions.put(tasks.get(i), i);
    }

    RoutineStore.Task currentTask() {
        return tasks.get(index);
    }

    long timeLeft(long now) {
        return paused ? remaining : Math.max(0, deadline - now);
    }

    int announcedIndex = -1;
    long announceAt;
    int lastBeep = 4;
    long zeroToneUntil;

    void cue(RunAudio audio, long now) {
        if (announcedIndex != index) {
            announcedIndex = index;
            lastBeep = 4;
            announceAt = Math.max(now, zeroToneUntil);
        }
        if (announceAt != 0 && now >= announceAt) {
            audio.announce(currentTask().name);
            announceAt = 0;
        }
        int seconds = (int) ((timeLeft(now) + 999) / 1000);
        if (!paused && seconds >= 1 && seconds <= 3 && seconds < lastBeep && now >= zeroToneUntil) {
            lastBeep = seconds;
            audio.beep(seconds);
        }
    }

    void zeroCue(RunAudio audio, long now, long due) {
        if (index + 1 < tasks.size() && now - due < 500 && announcedIndex == index) {
            audio.beep(0);
            zeroToneUntil = now + 215;
        }
    }

    void insertSavedTask(int position, RoutineStore.Task task) {
        int insertion = tasks.size();
        for (int i = 0; i < tasks.size(); i++) {
            Integer saved = savedPositions.get(tasks.get(i));
            if (saved != null && saved == position) {
                insertion = i;
                break;
            }
        }
        for (java.util.Map.Entry<RoutineStore.Task, Integer> entry : savedPositions.entrySet()) {
            if (entry.getValue() >= position) entry.setValue(entry.getValue() + 1);
        }
        tasks.add(insertion, task);
        savedPositions.put(task, position);
        if (insertion <= index) {
            if (announcedIndex == index) announcedIndex++;
            index++;
        }
    }

    boolean refactor(java.util.Set<RoutineStore.Task> selected, long now) {
        List<RoutineStore.Task> moved = new ArrayList<>();
        RoutineStore.Task active = currentTask();
        int insertion = index;
        for (int i = 0; i < tasks.size(); i++) {
            RoutineStore.Task task = tasks.get(i);
            if (task != active && selected.contains(task)) {
                moved.add(task);
                if (i < index) insertion--;
            }
        }
        if (moved.isEmpty()) return false;
        tasks.removeAll(moved);
        tasks.addAll(insertion, moved);
        index = insertion;
        announcedIndex = -1;
        remaining = currentTask().durationMs;
        deadline = now + remaining;
        return true;
    }

    boolean moveActiveTask(int shift, long now) {
        int destination = index + shift;
        if (shift == 0 || destination < 0 || destination >= tasks.size()) return false;
        RoutineStore.Task moving = tasks.remove(index);
        tasks.add(destination, moving);
        if (shift < 0) {
            if (announcedIndex == index) announcedIndex = destination;
            index = destination;
        } else {
            announcedIndex = -1;
            remaining = currentTask().durationMs;
            deadline = now + remaining;
        }
        return true;
    }

    String advance(long startNextAt) {
        String finished = currentTask().name;
        index++;
        if (index < tasks.size()) {
            remaining = currentTask().durationMs;
            deadline = startNextAt + remaining;
        }
        return finished;
    }

    void finish(Context context, RoutineStore store, String action, String task, long time, String result) {
        android.database.sqlite.SQLiteDatabase db = store.getWritableDatabase();
        db.beginTransaction();
        try {
            if (action != null) checkpoint(context, store, action, task, time, true);
            checkpoint(context, store, result, null, time, true);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static int bootCount(Context context) {
        return Settings.Global.getInt(context.getContentResolver(), "boot_count", -1);
    }

    void checkpoint(Context context, RoutineStore store, String action, String task, long eventTime, boolean finished) {
        String state = null;
        if (!finished) {
            try {
                JSONObject json = new JSONObject();
                json.put("id", id);
                json.put("name", name);
                json.put("routineId", routineId);
                json.put("index", index);
                json.put("sequence", sequence + 1);
                json.put("paused", paused);
                json.put("volume", volume);
                json.put("remaining", remaining);
                json.put("taskMilliseconds", true);
                json.put("deadline", deadline);
                json.put("boot", bootCount(context));
                json.put("savedElapsed", SystemClock.elapsedRealtime());
                json.put("wallDeadline", System.currentTimeMillis() + deadline - SystemClock.elapsedRealtime());
                JSONArray encodedTasks = new JSONArray();
                for (RoutineStore.Task item : tasks) {
                    Integer position = savedPositions.get(item);
                    encodedTasks.put(new JSONArray().put(item.name).put(item.durationMs).put(item.color)
                            .put(position == null ? -1 : position));
                }
                json.put("tasks", encodedTasks);
                state = json.toString();
            } catch (JSONException error) {
                throw new IllegalStateException(error);
            }
        }
        store.checkpoint(state, id, sequence, name, eventTime, action, task);
        sequence++;
    }

    static RoutineRun restore(Context context, String state) throws JSONException {
        if (state == null) return null;
        JSONObject json = new JSONObject(state);
        RoutineRun restored = new RoutineRun();
        restored.id = json.getString("id");
        restored.name = json.getString("name");
        restored.routineId = json.optLong("routineId", 0);
        restored.index = json.getInt("index");
        restored.sequence = json.getInt("sequence");
        restored.paused = json.getBoolean("paused");
        restored.volume = Math.max(0, Math.min(100, json.optInt("volume", 100)));
        restored.remaining = json.getLong("remaining");
        long elapsed = SystemClock.elapsedRealtime();
        restored.deadline = json.getLong("deadline");
        if (json.getInt("boot") != bootCount(context) || elapsed < json.getLong("savedElapsed")) {
            restored.deadline = elapsed + json.getLong("wallDeadline") - System.currentTimeMillis();
        }
        JSONArray tasks = json.getJSONArray("tasks");
        for (int i = 0; i < tasks.length(); i++) {
            JSONArray task = tasks.getJSONArray(i);
            int duration = json.optBoolean("taskMilliseconds") ? task.getInt(1)
                    : Math.max(TaskTiming.MIN, task.getInt(1) * 1000);
            RoutineStore.Task restoredTask = new RoutineStore.Task(task.getString(0), duration,
                    task.optInt(2, RoutineStore.Task.DEFAULT_COLOR));
            restored.tasks.add(restoredTask);
            int position = task.optInt(3, -1);
            if (position >= 0) restored.savedPositions.put(restoredTask, position);
        }
        if (restored.index < 0 || restored.index >= restored.tasks.size()) throw new JSONException("Invalid task");
        return restored;
    }
}
