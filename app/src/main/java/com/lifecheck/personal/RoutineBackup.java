package com.lifecheck.personal;

import android.util.JsonReader;
import android.util.JsonToken;
import android.util.JsonWriter;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;

final class RoutineBackup {
    private static final String FORMAT = "LifeCheck routines v1";
    private static final int MAX_ROUTINES = 10000;

    static void write(Writer destination, List<RoutineStore.Routine> routines) throws IOException {
        if (routines.size() > MAX_ROUTINES) throw invalid();
        JsonWriter json = new JsonWriter(destination);
        json.setIndent("  ");
        json.beginObject().name("format").value(FORMAT).name("routines").beginArray();
        for (RoutineStore.Routine routine : routines) {
            json.beginObject().name("name").value(routine.name).name("tasks").beginArray();
            for (RoutineStore.Task task : routine.tasks) {
                json.beginObject().name("name").value(task.name).name("seconds").value(java.math.BigDecimal.valueOf(task.durationMs, 3))
                        .name("color").value(RoutineCsv.colorHex(task.color)).endObject();
            }
            json.endArray();
            if (routine.weekdays != 0) json.name("weekdays").value(routine.weekdays);
            if (routine.phase != null) json.name("phase").value(routine.phase);
            json.endObject();
        }
        json.endArray().endObject();
        json.flush();
    }

    static List<RoutineStore.Routine> read(Reader source) throws IOException {
        JsonReader json = new JsonReader(source);
        List<RoutineStore.Routine> routines = new ArrayList<>();
        try {
            json.beginObject();
            if (!"format".equals(json.nextName()) || !FORMAT.equals(json.nextString())
                    || !"routines".equals(json.nextName())) throw invalid();
            json.beginArray();
            while (json.hasNext()) {
                if (routines.size() == MAX_ROUTINES) throw invalid();
                json.beginObject();
                if (!"name".equals(json.nextName())) throw invalid();
                RoutineStore.Routine routine = new RoutineStore.Routine(0, readName(json));
                if (!"tasks".equals(json.nextName())) throw invalid();
                json.beginArray();
                while (json.hasNext()) {
                    json.beginObject();
                    if (!"name".equals(json.nextName())) throw invalid();
                    String name = readName(json);
                    if (!"seconds".equals(json.nextName()) || json.peek() != JsonToken.NUMBER) throw invalid();
                    int milliseconds = Math.max(TaskTiming.MIN, TaskTiming.parse(json.nextString(), 1000));
                    int color = RoutineStore.Task.DEFAULT_COLOR;
                    if (json.hasNext()) {
                        if (!"color".equals(json.nextName())) throw invalid();
                        color = RoutineCsv.parseColor(readName(json));
                    }
                    json.endObject();
                    routine.tasks.add(new RoutineStore.Task(name, milliseconds, color));
                }
                json.endArray();
                while (json.hasNext()) {
                    switch (json.nextName()) {
                        case "weekdays":
                            routine.weekdays = json.nextInt();
                            if (routine.weekdays < 0 || routine.weekdays > 127) throw invalid();
                            break;
                        case "phase":
                            if (json.peek() != JsonToken.NUMBER) throw invalid();
                            routine.phase = new java.math.BigInteger(json.nextString());
                            if (routine.phase.signum() < 0) throw invalid();
                            break;
                        default:
                            throw invalid();
                    }
                }
                json.endObject();
                if (routine.tasks.isEmpty()) throw invalid();
                routines.add(routine);
            }
            json.endArray();
            json.endObject();
            if (json.peek() != JsonToken.END_DOCUMENT) throw invalid();
            return routines;
        } catch (IllegalStateException | NumberFormatException | ArithmeticException badFile) {
            throw invalid();
        }
    }

    private static String readName(JsonReader json) throws IOException {
        if (json.peek() != JsonToken.STRING) throw invalid();
        String name = json.nextString();
        if (name.trim().isEmpty()) throw invalid();
        return name;
    }

    private static IOException invalid() {
        return new IOException("Choose a valid LifeCheck routine backup.");
    }
}
