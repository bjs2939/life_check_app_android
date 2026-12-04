package com.lifecheck.personal;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class RoutineCsv {
    private static final String HEADER = "routine,task,seconds,color";

    static final int MAX_TASKS = 200;

    static RoutineStore.Routine read(Reader source, String filename) throws IOException {
        BufferedReader reader = new BufferedReader(source);
        String line = reader.readLine();
        if (line == null) throw new IOException("The CSV is empty.");
        line = line.replaceFirst("^\uFEFF", "");
        int number = 1;
        while (line != null && line.trim().isEmpty()) {
            line = reader.readLine();
            number++;
        }
        if (line == null) throw new IOException("The CSV is empty.");

        List<String> first = fields(line);
        boolean named = first.equals(Arrays.asList("routine", "task", "seconds"))
                || first.equals(Arrays.asList("routine", "task", "seconds", "color"));
        boolean hasHeader = named || first.equals(Arrays.asList("task", "seconds"))
                || first.equals(Arrays.asList("task", "seconds", "color"));
        boolean hasColor = first.size() == (named ? 4 : 3);
        int columnCount = (named ? 3 : 2) + (hasColor ? 1 : 0);
        if (hasHeader) {
            line = reader.readLine();
            number++;
        }
        String fileRoutine = filename.replaceFirst("(?i)\\.csv$", "").trim();
        if (fileRoutine.isEmpty()) fileRoutine = "Imported routine";
        RoutineStore.Routine routine = null;
        for (; line != null; line = reader.readLine(), number++) {
            if (line.trim().isEmpty()) continue;
            List<String> row = fields(line);
            int taskIndex = named ? 1 : 0;
            if (row.size() != columnCount || row.get(taskIndex).isEmpty()
                    || (named && row.get(0).isEmpty())) {
                throw new IOException("Check the task and columns on row " + number + ".");
            }
            String name = named ? row.get(0) : fileRoutine;
            if (routine == null) routine = new RoutineStore.Routine(0, name);
            if (!routine.name.equals(name)) throw new IOException("Use one routine per CSV.");
            if (routine.tasks.size() >= MAX_TASKS) throw new IOException("Maximum 200 tasks per routine.");
            int milliseconds;
            try {
                milliseconds = TaskTiming.parse(row.get(taskIndex + 1));
            } catch (NumberFormatException | ArithmeticException invalid) {
                throw new IOException("Row " + number + " needs 3 to 86400 seconds, e.g. 5.5 or 1:35.");
            }
            int color = hasColor ? parseColor(row.get(taskIndex + 2)) : RoutineStore.Task.DEFAULT_COLOR;
            routine.tasks.add(new RoutineStore.Task(row.get(taskIndex), milliseconds, color));
        }
        if (routine == null) throw new IOException("Add at least one task.");
        return routine;
    }

    private static List<String> fields(String line) throws IOException {
        List<String> fields = new ArrayList<>();
        int index = 0;
        while (true) {
            StringBuilder value = new StringBuilder();
            if (index < line.length() && line.charAt(index) == '"') {
                index++;
                boolean closed = false;
                while (index < line.length()) {
                    char character = line.charAt(index++);
                    if (character != '"') {
                        value.append(character);
                    } else if (index < line.length() && line.charAt(index) == '"') {
                        value.append('"');
                        index++;
                    } else {
                        closed = true;
                        break;
                    }
                }
                if (!closed || (index < line.length() && line.charAt(index) != ',')) {
                    throw new IOException("Check the quotes in your CSV.");
                }
            } else {
                while (index < line.length() && line.charAt(index) != ',') {
                    char character = line.charAt(index++);
                    if (character == '"') throw new IOException("Check the quotes in your CSV.");
                    value.append(character);
                }
            }
            fields.add(value.toString().trim());
            if (index == line.length()) return fields;
            index++;
        }
    }

    static void write(Writer writer, RoutineStore.Routine routine) throws IOException {
        writer.write(HEADER + "\r\n");
        for (RoutineStore.Task task : routine.tasks) {
            writer.write(quote(routine.name) + "," + quote(task.name) + "," + TaskTiming.seconds(task.durationMs) + "," + colorHex(task.color) + "\r\n");
        }
    }

    static int parseColor(String value) throws IOException {
        if (value.isEmpty()) return RoutineStore.Task.DEFAULT_COLOR;
        if (!value.matches("#[0-9a-fA-F]{6}")) throw new IOException("Use colors like #194E45.");
        return 0xff000000 | Integer.parseInt(value.substring(1), 16);
    }

    static String colorHex(int color) {
        return String.format(java.util.Locale.ROOT, "#%06X", color & 0xffffff);
    }

    private static String quote(String value) {
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
}







