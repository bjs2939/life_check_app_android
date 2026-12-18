package com.lifecheck.personal;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;

final class RoutineStore extends SQLiteOpenHelper {
    static final class Task {
        final String name;
        final int durationMs;
        final int undoMs;
        final int color;
        static final int DEFAULT_COLOR = 0xff194e45;

        Task(String name, int durationMs, int color) {
            this(name, durationMs, color, 0);
        }

        Task(String name, int durationMs, int color, int undoMs) {
            this.name = name;
            this.durationMs = durationMs;
            this.color = color;
            this.undoMs = undoMs;
        }

        Task withDuration(int durationMs, int undoMs) {
            return new Task(name, durationMs, color, undoMs);
        }

        Task withName(String name) {
            return new Task(name, durationMs, color, undoMs);
        }

        Task withColor(int color) {
            return new Task(name, durationMs, color, undoMs);
        }
    }

    static final class Routine {
        long id;
        String name;
        int weekdays;
        java.math.BigInteger phase;
        int expectedStart = -1;
        final List<Task> tasks = new ArrayList<>();

        Routine(long id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    RoutineStore(Context context) {
        super(context, "lifecheck.db", null, 8);
    }

    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE routine (id INTEGER PRIMARY KEY, name TEXT NOT NULL, sort_order INTEGER NOT NULL DEFAULT 0, weekdays INTEGER NOT NULL DEFAULT 0, expected_start INTEGER NOT NULL DEFAULT -1, phase TEXT)");
        createTasks(db, "task");
        db.execSQL("CREATE TABLE event (id INTEGER PRIMARY KEY, happened_at INTEGER NOT NULL,"
                + " routine TEXT NOT NULL, action TEXT NOT NULL, task TEXT,"
                + " run_id TEXT, sequence INTEGER, UNIQUE(run_id, sequence))");
        db.execSQL("CREATE TABLE active_run (id INTEGER PRIMARY KEY CHECK(id = 1), state TEXT NOT NULL)");
        createReminders(db);
        createNotes(db);
    }

    private void createTasks(SQLiteDatabase db, String table) {
        db.execSQL("CREATE TABLE " + table + " (routine_id INTEGER REFERENCES routine(id) ON DELETE CASCADE,"
                + " position INTEGER, name TEXT NOT NULL, duration_ms INTEGER NOT NULL,"
                + " color INTEGER NOT NULL, undo_ms INTEGER NOT NULL DEFAULT 0,"
                + " PRIMARY KEY (routine_id, position))");
    }

    private void createReminders(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE reminder (id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + " routine_id INTEGER NOT NULL REFERENCES routine(id) ON DELETE CASCADE,"
                + " hour INTEGER NOT NULL, minute INTEGER NOT NULL, days INTEGER NOT NULL)");
    }

    private void createNotes(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE note (id INTEGER PRIMARY KEY, created_at INTEGER NOT NULL,"
                + " routine TEXT NOT NULL, task TEXT NOT NULL, body TEXT NOT NULL)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 8) db.execSQL("ALTER TABLE routine ADD COLUMN phase TEXT");
        if (oldVersion < 7) db.execSQL("ALTER TABLE routine ADD COLUMN expected_start INTEGER NOT NULL DEFAULT -1");
        if (oldVersion < 6) db.execSQL("ALTER TABLE routine ADD COLUMN weekdays INTEGER NOT NULL DEFAULT 0");
        if (oldVersion < 5) createNotes(db);
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE routine ADD COLUMN sort_order INTEGER NOT NULL DEFAULT 0");
            createReminders(db);
        }
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE task ADD COLUMN color INTEGER NOT NULL DEFAULT " + Task.DEFAULT_COLOR);
        }
        if (oldVersion < 4) {
            createTasks(db, "task_v4");
            db.execSQL("INSERT INTO task_v4 (routine_id, position, name, duration_ms, color)"
                    + " SELECT routine_id, position, name, MAX(" + TaskTiming.MIN + ", seconds * 1000), color FROM task");
            db.execSQL("DROP TABLE task");
            db.execSQL("ALTER TABLE task_v4 RENAME TO task");
        }
    }

    void addNote(long time, String routine, String task, String body) {
        ContentValues values = new ContentValues();
        values.put("created_at", time);
        values.put("routine", routine);
        values.put("task", task);
        values.put("body", body);
        getWritableDatabase().insertOrThrow("note", null, values);
    }

    Cursor notes() {
        return getReadableDatabase().rawQuery(
                "SELECT id, created_at, routine, task, body FROM note ORDER BY routine COLLATE BINARY, id DESC", null);
    }

    void deleteNotes(List<Long> ids) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (long id : ids) db.delete("note", "id = ?", new String[]{Long.toString(id)});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    List<Routine> list() {
        List<Routine> routines = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().rawQuery(
                "SELECT id, name, weekdays, expected_start, phase FROM routine ORDER BY sort_order = 0, sort_order, name COLLATE NOCASE, id", null)) {
            while (rows.moveToNext()) routines.add(read(rows.getLong(0), rows.getString(1), rows.getInt(2), rows.getInt(3), rows.getString(4)));
        }
        return routines;
    }

    Routine find(long id) {
        try (Cursor row = getReadableDatabase().rawQuery("SELECT name, weekdays, expected_start, phase FROM routine WHERE id = ?",
                new String[]{Long.toString(id)})) {
            return row.moveToFirst() ? read(id, row.getString(0), row.getInt(1), row.getInt(2), row.getString(3)) : null;
        }
    }

    void arrange(List<Routine> ordered) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (int i = 0; i < ordered.size(); i++) {
                db.execSQL("UPDATE routine SET sort_order = ? WHERE id = ?", new Object[]{i + 1, ordered.get(i).id});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    static final class Reminder {
        final long id, routineId;
        final int hour, minute, days;

        Reminder(long id, long routineId, int hour, int minute, int days) {
            this.id = id;
            this.routineId = routineId;
            this.hour = hour;
            this.minute = minute;
            this.days = days;
        }

        private Reminder(Cursor row) {
            this(row.getLong(0), row.getLong(1), row.getInt(2), row.getInt(3), row.getInt(4));
        }
    }

    List<Reminder> reminders() {
        List<Reminder> reminders = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().rawQuery(
                "SELECT id, routine_id, hour, minute, days FROM reminder ORDER BY hour, minute, id", null)) {
            while (rows.moveToNext()) reminders.add(new Reminder(rows));
        }
        return reminders;
    }

    Reminder reminder(long id) {
        try (Cursor row = getReadableDatabase().rawQuery(
                "SELECT id, routine_id, hour, minute, days FROM reminder WHERE id = ?",
                new String[]{Long.toString(id)})) {
            return row.moveToFirst() ? new Reminder(row) : null;
        }
    }

    Reminder saveReminder(long id, long routineId, int hour, int minute, int days) {
        ContentValues values = new ContentValues();
        values.put("routine_id", routineId);
        values.put("hour", hour);
        values.put("minute", minute);
        values.put("days", days);
        SQLiteDatabase db = getWritableDatabase();
        if (id == 0) id = db.insertOrThrow("reminder", null, values);
        else db.update("reminder", values, "id = ?", new String[]{Long.toString(id)});
        return new Reminder(id, routineId, hour, minute, days);
    }

    void deleteReminder(long id) {
        getWritableDatabase().delete("reminder", "id = ?", new String[]{Long.toString(id)});
    }

    private Routine read(long id, String name, int weekdays, int expectedStart, String phase) {
        Routine routine = new Routine(id, name);
        routine.weekdays = weekdays;
        routine.expectedStart = expectedStart;
        if (phase != null) routine.phase = new java.math.BigInteger(phase);
        try (Cursor rows = getReadableDatabase().rawQuery(
                "SELECT name, duration_ms, color, undo_ms FROM task WHERE routine_id = ? ORDER BY position",
                new String[]{Long.toString(id)})) {
            while (rows.moveToNext()) routine.tasks.add(new Task(rows.getString(0), rows.getInt(1), rows.getInt(2), rows.getInt(3)));
        }
        return routine;
    }

    void save(Routine routine) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues values = new ContentValues();
            values.put("name", routine.name);
            values.put("weekdays", routine.weekdays);
            values.put("expected_start", routine.expectedStart);
            values.put("phase", routine.phase == null ? null : routine.phase.toString());
            long id = routine.id;
            if (id == 0) {
                id = db.insertOrThrow("routine", null, values);
            } else {
                String[] key = {Long.toString(id)};
                db.update("routine", values, "id = ?", key);
                db.delete("task", "routine_id = ?", key);
            }
            for (int i = 0; i < routine.tasks.size(); i++) {
                Task task = routine.tasks.get(i);
                values.clear();
                values.put("routine_id", id);
                values.put("position", i);
                values.put("name", task.name);
                values.put("duration_ms", task.durationMs);
                values.put("undo_ms", task.undoMs);
                values.put("color", task.color);
                db.insertOrThrow("task", null, values);
            }
            db.setTransactionSuccessful();
            routine.id = id;
        } finally {
            db.endTransaction();
        }
    }

    int restore(List<Routine> backup) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            java.util.Set<List<Object>> existing = new java.util.HashSet<>();
            for (Routine routine : list()) existing.add(routineContents(routine));
            int added = 0;
            for (Routine routine : backup) {
                if (existing.add(routineContents(routine))) {
                    save(routine);
                    added++;
                }
            }
            db.setTransactionSuccessful();
            return added;
        } finally {
            db.endTransaction();
        }
    }

    private List<Object> routineContents(Routine routine) {
        List<Object> contents = new ArrayList<>();
        contents.add(routine.name);
        contents.add(routine.weekdays);
        contents.add(routine.phase);
        for (Task task : routine.tasks) {
            contents.add(task.name);
            contents.add(task.durationMs);
            contents.add(task.color);
        }
        return contents;
    }

    void delete(Routine routine) {
        getWritableDatabase().delete("routine", "id = ?", new String[]{Long.toString(routine.id)});
    }

    String activeRun() {
        try (Cursor row = getReadableDatabase().rawQuery("SELECT state FROM active_run", null)) {
            return row.moveToFirst() ? row.getString(0) : null;
        }
    }

    void checkpoint(String state, String runId, int sequence, String name, long time,
            String action, String task) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (action != null) {
                ContentValues event = new ContentValues();
                event.put("happened_at", time);
                event.put("routine", name);
                event.put("action", action);
                event.put("task", task);
                event.put("run_id", runId);
                event.put("sequence", sequence);
                db.insertOrThrow("event", null, event);
            }
            if (state == null) {
                db.delete("active_run", null, null);
            } else {
                ContentValues active = new ContentValues();
                active.put("id", 1);
                active.put("state", state);
                db.replaceOrThrow("active_run", null, active);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void saveLevelUp(Routine routine, String details) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            save(routine);
            ContentValues event = new ContentValues();
            event.put("happened_at", System.currentTimeMillis());
            event.put("routine", routine.name);
            event.put("action", "Level Up");
            event.put("task", details);
            db.insertOrThrow("event", null, event);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    Cursor history(boolean levelUps) {
        String filter = levelUps ? " WHERE action = ?" : "";
        return getReadableDatabase().rawQuery(
                "SELECT happened_at, routine, action, task FROM event" + filter + " ORDER BY id DESC LIMIT 150",
                levelUps ? new String[]{"Level Up"} : null);
    }
}
