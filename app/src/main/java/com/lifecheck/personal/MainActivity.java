package com.lifecheck.personal;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.PopupMenu;
import android.provider.OpenableColumns;

import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public class MainActivity extends Activity {
    private static final int IMPORT = 1;
    private static final int EXPORT = 2;
    private static final int BACKUP = 3;
    private static final int RESTORE = 4;
    private static final String DEFAULT_SECONDS = "90";
    private static final int ACCENT = 0xff215b50;
    private static final int[] TASK_COLORS = {
        0xff194e45, 0xff286b53, 0xff417633, 0xff617428, 0xff8aaa42,
        0xff76531b, 0xff9a681e, 0xffc48224, 0xffdf9b3d, 0xfff4cc66,
        0xff6c3827, 0xff9b442a, 0xffb94937, 0xffd56153, 0xfff39790,
        0xff733c51, 0xff93435d, 0xffaa527e, 0xffc973a6, 0xffe9a5ca,
        0xff423865, 0xff5f4588, 0xff795ab0, 0xff9a7fc5, 0xffc1a9e1,
        0xff343f75, 0xff254d83, 0xff286e90, 0xff4796ab, 0xff92c9d7,
        0xff121820, 0xff414a59, 0xff868d99, 0xffc9ced6, 0xfff3f5f7, 0xfffff0d5,
        0xff006b70, 0xff00a39b, 0xff61dfbc, 0xffa8f28f, 0xffdae84e, 0xffffe941,
        0xffff7b22, 0xffff4160, 0xfff34fbc, 0xff9c34f2, 0xff4169ff, 0xff28c5ff
    };
    private boolean dark;
    private final java.util.Random random = new java.util.Random();
    private final java.util.LinkedHashMap<String, Integer> colorRules = new java.util.LinkedHashMap<>();
    private boolean exactAlarms;
    private static final String[] DAYS = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
    private int ink, muted, paper, cardColor;
    private LinearLayout root;
    private ScrollView scroll;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::updateCountdown;
    private RoutineStore store;
    private RunAudio audio;
    private int visibleTask = -1;
    private boolean backgroundPlaybackWarning;
    private LinearLayout page;
    private LinearLayout taskRows;
    private EditorTaskDrag editorTaskDrag;
    private EditText routineName;
    private EditText taskSearch;
    private TextView noTaskMatches;
    private RoutineStore.Routine exportRoutine;
    private RoutineRun run;
    private TextView countdown;
    private Button pauseButton;
    private android.widget.SeekBar runVolume;
    private TextView runVolumeLabel;
    private com.google.android.gms.wearable.MessageClient watchMessages;
    private final com.google.android.gms.wearable.MessageClient.OnMessageReceivedListener watchListener = event -> {
        if (!WatchLink.REQUEST.equals(event.getPath()) || event.getData().length > 4096) return;
        String sender = event.getSourceNodeId();
        byte[] data = event.getData().clone();
        runOnUiThread(() -> handleWatchRequest(sender, data));
    };
    private boolean resumed;
    private boolean editingRun;
    private boolean editingOtherRoutine;
    private boolean viewingRunUtility;
    private Button activeRunBanner;
    private final Runnable refreshRunBanner = this::updateRunBanner;
    private int editorWeekdays;
    private EditText editorPhase;
    private int editorExpectedStart;
    private boolean pausedBeforeEdit;
    private String screen = "home";

    @Override public void onCreate(Bundle saved) {
        dark = getPreferences(MODE_PRIVATE).getBoolean("darkMode", true);
        setTheme(dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(saved);
        ink = dark ? 0xffe8f3ee : 0xff18312b;
        muted = dark ? 0xffb2c8bf : 0xff4c645d;
        paper = dark ? 0xff101a17 : 0xfff4f7f2;
        cardColor = dark ? 0xff1c2a25 : Color.WHITE;
        store = new RoutineStore(this);
        watchMessages = com.google.android.gms.wearable.Wearable.getMessageClient(this);
        RoutinePlaybackService.setActivityVisible(true);
        audio = RoutinePlaybackService.acquireAudio(this);
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        if (saved != null) restoreExport(saved);
        loadColorRules();
        exactAlarms = RoutineReminders.exactAllowed(this);
        RoutineReminders.scheduleAll(this, store);
        run = RoutinePlaybackService.current();
        if (run == null) {
            restoreRun();
            RoutinePlaybackService.publish(run);
        }
        if (run == null || (saved != null && saved.getBoolean("showMainMenu"))) home();
        else {
            settle();
            if (run != null) runner();
        }
        handleReminder(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (RoutinePlaybackService.OPEN_TIMER.equals(intent.getAction())) openActiveTimer();
        else handleReminder(intent);
    }

    private void handleReminder(Intent intent) {
        boolean expected = RoutineReminders.START_EXPECTED.equals(intent.getAction());
        if (!expected && !RoutineReminders.START.equals(intent.getAction())) return;
        long id = intent.getLongExtra(RoutineReminders.ID, -1);
        intent.removeExtra(RoutineReminders.ID);
        RoutineStore.Reminder reminder = expected ? null : store.reminder(id);
        if (!expected && reminder == null) return;
        android.app.NotificationManager manager = getSystemService(android.app.NotificationManager.class);
        manager.cancel(expected ? RoutineReminders.expectedTag(id) : Long.toString(id), 1);
        RoutineStore.Routine routine = store.find(expected ? id : reminder.routineId);
        if (routine == null || (expected && routine.expectedStart < 0)) return;
        RoutineRun active = RoutinePlaybackService.current();
        if (expected && active != null && active.routineId == routine.id) openActiveTimer();
        else requestRoutineStart(routine);
    }

    private void requestRoutineStart(RoutineStore.Routine routine) {
        if (routine.tasks.isEmpty()) return;
        RoutineRun active = RoutinePlaybackService.current();
        if (active == null) {
            start(routine);
            return;
        }
        new AlertDialog.Builder(this).setTitle("Start " + routine.name + "?")
                .setMessage("This will end " + active.name + " and start a new run.")
                .setNegativeButton("Keep current run", null)
                .setPositiveButton("Start", (dialog, which) -> {
                    run = RoutinePlaybackService.current();
                    if (run != null && run != active) {
                        requestRoutineStart(routine);
                        return;
                    }
                    if (run != null) {
                        audio.silence();
                        finish(null, null, System.currentTimeMillis(), "Ended early");
                    }
                    start(routine);
                }).show();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("showMainMenu", "home".equals(screen));
        if (exportRoutine == null) return;
        out.putString("exportName", exportRoutine.name);
        ArrayList<String> names = new ArrayList<>();
        int[] seconds = new int[exportRoutine.tasks.size()];
        int[] colors = new int[seconds.length];
        for (int i = 0; i < seconds.length; i++) {
            names.add(exportRoutine.tasks.get(i).name);
            seconds[i] = exportRoutine.tasks.get(i).durationMs;
            colors[i] = exportRoutine.tasks.get(i).color;
        }
        out.putStringArrayList("exportNames", names);
        out.putIntArray("exportDurationMs", seconds);
        out.putIntArray("exportColors", colors);
    }

    private void restoreExport(Bundle saved) {
        ArrayList<String> names = saved.getStringArrayList("exportNames");
        int[] seconds = saved.getIntArray("exportDurationMs");
        int[] colors = saved.getIntArray("exportColors");
        if (names == null || seconds == null || names.size() != seconds.length) return;
        exportRoutine = new RoutineStore.Routine(0, saved.getString("exportName"));
        for (int i = 0; i < seconds.length; i++) {
            exportRoutine.tasks.add(new RoutineStore.Task(names.get(i), seconds[i],
                    colors == null || i >= colors.length ? RoutineStore.Task.DEFAULT_COLOR : colors[i]));
        }
    }

    @Override protected void onResume() {
        super.onResume();
        RoutinePlaybackService.setAppForeground(this, true);
        watchMessages.addListener(watchListener);
        resumed = true;
        LifeCheckReminders.scheduleAll(this);
        boolean allowed = RoutineReminders.exactAllowed(this);
        if (allowed != exactAlarms) {
            exactAlarms = allowed;
            RoutineReminders.scheduleAll(this, store);
            if ("reminders".equals(screen)) remindersScreen();
            else if ("lifeReminders".equals(screen)) lifeCheckRemindersScreen();
        }
        RoutinePlaybackService.setActivityVisible("run".equals(screen) || editingRun);
        RoutineRun active = RoutinePlaybackService.current();
        if (run != null && active == null && "run".equals(screen)) {
            String name = run.name;
            long routineId = run.routineId;
            run = null;
            showRunSummary(name, routineId, "Finished");
        } else if (active != null) {
            boolean redraw = run != active || visibleTask != active.index;
            run = active;
            startBackgroundPlayback();
            if ("run".equals(screen)) {
                if (redraw) runner();
                else updateCountdown();
            }
        }
        if ("home".equals(screen)) updateRunBanner();
    }

    @Override protected void onPause() {
        watchMessages.removeListener(watchListener);
        resumed = false;
        handler.removeCallbacksAndMessages(null);
        RoutinePlaybackService.setAppForeground(this, false);
        RoutinePlaybackService.setActivityVisible(false);
        super.onPause();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        RoutinePlaybackService.releaseAudio();
        store.close();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if ("home".equals(screen)) super.onBackPressed();
        else if ("run".equals(screen)) confirmStop();
        else if ("edit".equals(screen)) confirmDiscardEditor();
        else if (viewingRunUtility && ("notes".equals(screen) || "lifeReminders".equals(screen))) returnFromRunUtility();
        else home();
    }

    private void frame(String destination, int background) {
        handler.removeCallbacks(refreshRunBanner);
        activeRunBanner = null;
        screen = destination;
        int bars = destination.equals("run") && readableText(background) == Color.WHITE ? background : ACCENT;
        getWindow().setStatusBarColor(bars);
        getWindow().setNavigationBarColor(bars);
        if (destination.equals("run")) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(background);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(background);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(16), dp(20), dp(20));
        page.setFocusableInTouchMode(true);
        scroll.addView(page);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView text(LinearLayout parent, String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setPadding(0, dp(5), 0, dp(5));
        parent.addView(view, new LinearLayout.LayoutParams(-1, -2));
        return view;
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private Button button(LinearLayout parent, String label, Runnable action) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextSize(14);
        button.setTextColor(Color.WHITE);
        button.setBackgroundTintList(ColorStateList.valueOf(ACCENT));
        boolean horizontal = parent.getOrientation() == LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams layout = horizontal
                ? new LinearLayout.LayoutParams(0, -2, 1)
                : new LinearLayout.LayoutParams(-1, -2);
        layout.setMargins(dp(2), 0, dp(2), 0);
        parent.addView(button, layout);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(cardColor);
        shape.setCornerRadius(dp(14));
        card.setBackground(shape);
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.setMargins(0, dp(8), 0, dp(4));
        page.addView(card, layout);
        return card;
    }

    private void home() {
        frame("home", paper);
        RoutinePlaybackService.setActivityVisible(false);
        LinearLayout banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.VERTICAL);
        banner.setPadding(dp(18), dp(4), dp(18), 0);
        root.addView(banner, 0, new LinearLayout.LayoutParams(-1, -2));
        activeRunBanner = button(banner, "", this::openActiveTimer);
        updateRunBanner();
        LinearLayout header = row(page);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(header, "LifeCheck", 36, ink, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        Button options = button(header, "⋯", () -> {});
        options.setLayoutParams(new LinearLayout.LayoutParams(dp(56), -2));
        options.setContentDescription("LifeCheck options");
        options.setOnClickListener(view -> mainMenu(options));
        text(page, "Routines", 20, muted, false);
        LinearLayout actions = row(page);
        button(actions, "New routine", () -> editor(new RoutineStore.Routine(0, "")));
        button(actions, "Import CSV", this::importCsv);
        button(page, "History", this::history);
        LinearLayout backup = row(page);
        button(backup, "Back up routines", this::backupRoutines);
        button(backup, "Restore routines", this::restoreRoutines);

        List<RoutineStore.Routine> routines = store.list();
        int today = (java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7;
        routines.sort(java.util.Comparator
                .comparingInt((RoutineStore.Routine routine) -> ReminderSchedule.upcomingDay(routine.weekdays, today))
                .thenComparing(routine -> routine.phase, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));
        if (routines.isEmpty()) {
            text(page, "Build a routine from tasks and durations.", 16, muted, false);
            button(page, "Try a sample routine", () -> {
                RoutineStore.Routine sample = new RoutineStore.Routine(0, "Quick test");
                sample.tasks.add(new RoutineStore.Task("Get ready", 15000, RoutineStore.Task.DEFAULT_COLOR));
                sample.tasks.add(new RoutineStore.Task("Focus", 30000, RoutineStore.Task.DEFAULT_COLOR));
                sample.tasks.add(new RoutineStore.Task("Wrap up", 15000, RoutineStore.Task.DEFAULT_COLOR));
                saveRoutine(sample);
                home();
            });
        }
        for (RoutineStore.Routine routine : routines) {
            LinearLayout card = card();
            text(card, routine.name, 22, ink, true);
            if (routine.weekdays != 0 || routine.phase != null) {
                String schedule = routine.weekdays == 0 ? "Any day" : reminderDays(routine.weekdays);
                if (routine.phase != null) schedule += " · Phase " + routine.phase;
                text(card, schedule, 15, muted, false);
            }
            long seconds = 0;
            for (RoutineStore.Task task : routine.tasks) seconds += task.durationMs;
            text(card, routine.tasks.size() + " tasks  ·  " + formatTime((seconds + 999) / 1000), 15, muted, false);
            button(card, "Start", () -> requestRoutineStart(routine));
            Button more = button(card, "⋯", () -> {});
            more.setContentDescription("Options for " + routine.name);
            more.setOnClickListener(view -> routineMenu(more, routine));
        }
    }

    private void mainMenu(Button anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, dark ? "Switch to light mode" : "Switch to dark mode");
        menu.getMenu().add(0, 2, 1, "Routine notifications");
        menu.getMenu().add(0, 3, 2, "Auto colors");
        menu.getMenu().add(0, 4, 3, "Arrange routines");
        menu.getMenu().add(0, 5, 4, "Notes");
        menu.getMenu().add(0, 7, 6, "R7");
        menu.getMenu().add(0, 8, 7, "Reminders & Affirmations");
        menu.getMenu().add(0, 9, 8, "Add note");
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    getPreferences(MODE_PRIVATE).edit().putBoolean("darkMode", !dark).apply();
                    recreate();
                    return true;
                case 2: remindersScreen(); return true;
                case 3: autoColors(); return true;
                case 4: arrangeRoutines(); return true;
                case 5: notesScreen(); return true;
                case 7: createR7Task(); return true;
                case 8: lifeCheckRemindersScreen(); return true;
                case 9: addNote("General", "Note"); return true;
                default: return false;
            }
        });
        menu.show();
    }

    private void lifeCheckRemindersScreen() {
        frame("lifeReminders", paper);
        text(page, "Reminders & Affirmations", 29, ink, true);
        button(page, "New reminder", () -> editLifeCheckReminder(null));
        button(page, "Default notification times", this::editReminderDefaults);
        button(page, "Send test notification", () -> {
            if (LifeCheckReminders.notificationsAllowed(this)) LifeCheckReminders.testNotification(this);
            else message("Enable LifeCheck and R&A notifications first.");
        });
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            button(page, "Notification sound", this::openReminderSoundSettings);
        }
        if (!getSystemService(android.app.NotificationManager.class).areNotificationsEnabled()) {
            button(page, "Enable notifications", this::enableNotifications);
        }
        if (!exactAlarms && android.os.Build.VERSION.SDK_INT >= 31) {
            text(page, "Allow exact alarms for precise alert times.", 15, muted, false);
            button(page, "Allow exact alarms", () -> startActivity(new Intent(
                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName()))));
        }
        for (LifeCheckReminders.Reminder reminder : LifeCheckReminders.list(this)) {
            LinearLayout card = card();
            text(card, reminder.message, 20, ink, true);
            text(card, calendarDate(reminder.year, reminder.month, reminder.day) + " · "
                    + reminderTime(reminder.hour, reminder.minute) + " · " + ReminderOccurrence.REPEAT[reminder.repeat],
                    15, muted, false);
            if (reminder.repeat != 0) text(card, reminder.repeatLimit == 0 ? "Unlimited repeats" : "Repeat " + reminder.repeatLimit + " times", 14, muted, false);
            long next = Long.MAX_VALUE;
            for (int i = 0; i < reminder.leads.length; i++) {
                long time = reminder.next(i, System.currentTimeMillis());
                if (time > 0) next = Math.min(next, time);
            }
            text(card, next == Long.MAX_VALUE ? "No upcoming alerts" : "Next alert " + DateFormat.getDateTimeInstance().format(new Date(next)), 14, muted, false);
            LinearLayout controls = row(card);
            button(controls, "Edit", () -> editLifeCheckReminder(reminder));
            button(controls, "Delete", () -> new AlertDialog.Builder(this).setTitle("Delete this reminder?")
                    .setNegativeButton("Cancel", null).setPositiveButton("Delete", (dialog, which) -> {
                        LifeCheckReminders.delete(this, reminder);
                        lifeCheckRemindersScreen();
                    }).show());
        }
        if (viewingRunUtility) button(page, "Back to timer", this::returnFromRunUtility);
        else button(page, "Back to routines", this::home);
    }

    private String calendarDate(int year, int month, int day) {
        java.util.Calendar date = java.util.Calendar.getInstance();
        date.clear();
        date.set(year, month, day);
        return DateFormat.getDateInstance(DateFormat.MEDIUM).format(date.getTime());
    }

    private void editLifeCheckReminder(LifeCheckReminders.Reminder existing) {
        java.util.Calendar tomorrow = java.util.Calendar.getInstance();
        tomorrow.add(java.util.Calendar.DAY_OF_MONTH, 1);
        int defaultTime = LifeCheckReminders.randomDefault(this) ? random.nextInt(1440) : LifeCheckReminders.defaultTime(this);
        int[] values = existing == null
                ? new int[]{tomorrow.get(java.util.Calendar.YEAR), tomorrow.get(java.util.Calendar.MONTH),
                    tomorrow.get(java.util.Calendar.DAY_OF_MONTH), defaultTime / 60, defaultTime % 60}
                : new int[]{existing.year, existing.month, existing.day, existing.hour, existing.minute};
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(18), dp(8), dp(18), dp(12));
        EditText body = field(fields, "Message or affirmation", existing == null ? "" : existing.message, false);
        body.setSingleLine(false);
        body.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        body.setMinLines(2);
        Button date = button(fields, calendarDate(values[0], values[1], values[2]), () -> {});
        date.setOnClickListener(view -> new android.app.DatePickerDialog(this, (picker, y, m, d) -> {
            values[0] = y; values[1] = m; values[2] = d;
            date.setText(calendarDate(y, m, d));
        }, values[0], values[1], values[2]).show());
        reminderTimeControls(fields, values, 3, true);

        text(fields, "Repeat", 15, ink, true);
        android.widget.Spinner repeat = new android.widget.Spinner(this);
        android.widget.ArrayAdapter<String> choices = new android.widget.ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, ReminderOccurrence.REPEAT);
        choices.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        repeat.setAdapter(choices);
        repeat.setSelection(existing == null ? 0 : existing.repeat);
        fields.addView(repeat, new LinearLayout.LayoutParams(-1, dp(48)));
        LinearLayout limitRow = row(fields);
        text(limitRow, "Repeat times", 14, ink, true).setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        EditText repeatLimit = field(limitRow, "Repeat times", Integer.toString(existing == null || existing.repeatLimit == 0 ? 100 : existing.repeatLimit), true);
        repeatLimit.setInputType(InputType.TYPE_CLASS_NUMBER);
        repeatLimit.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.CheckBox unlimited = new android.widget.CheckBox(this);
        unlimited.setText("Unlimited");
        unlimited.setChecked(existing != null && existing.repeatLimit == 0);
        limitRow.addView(unlimited);
        repeatLimit.setEnabled(!unlimited.isChecked());
        unlimited.setOnCheckedChangeListener((view, checked) -> repeatLimit.setEnabled(!checked));

        int[] initial = existing == null || existing.leads.length != 5
                ? LifeCheckReminders.defaultLeads(this) : existing.leads;
        EditText[] offsets = reminderOffsetFields(fields, initial);

        ScrollView bodyScroll = new ScrollView(this);
        bodyScroll.addView(fields);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(existing == null ? "New reminder" : "Edit reminder")
                .setView(bodyScroll).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String message = body.getText().toString().trim();
            if (message.isEmpty()) {
                body.setError("Enter a message.");
                return;
            }
            int[] leads = readReminderOffsets(offsets);
            if (leads == null) return;
            int limit = 0;
            if (!unlimited.isChecked()) {
                try { limit = Integer.parseInt(repeatLimit.getText().toString().trim()); }
                catch (NumberFormatException invalid) { limit = 0; }
                if (limit < 1) {
                    repeatLimit.setError("Enter at least 1");
                    return;
                }
            }
            LifeCheckReminders.Reminder reminder = new LifeCheckReminders.Reminder(
                    existing == null ? UUID.randomUUID().toString() : existing.id,
                    message, values[0], values[1], values[2], values[3], values[4],
                    repeat.getSelectedItemPosition(), leads, limit);
            long now = System.currentTimeMillis();
            boolean upcoming = false;
            for (int i = 0; i < leads.length; i++) upcoming |= reminder.next(i, now) > 0;
            if (!upcoming) {
                message("Choose a future reminder time.");
                return;
            }
            LifeCheckReminders.save(this, reminder);
            dialog.dismiss();
            lifeCheckRemindersScreen();
            if (android.os.Build.VERSION.SDK_INT >= 33
                    && !getSystemService(android.app.NotificationManager.class).areNotificationsEnabled()
                    && !getPreferences(MODE_PRIVATE).getBoolean("askedNotifications", false)) enableNotifications();
        }));
        dialog.show();
    }

    private void reminderTimeControls(LinearLayout fields, int[] values, int hourIndex, boolean randomize) {
        int minuteIndex = hourIndex + 1;
        LinearLayout controls = row(fields);
        Button time = button(controls, reminderTime(values[hourIndex], values[minuteIndex]), () -> {});
        time.setOnClickListener(view -> new android.app.TimePickerDialog(this, (picker, h, m) -> {
            values[hourIndex] = h;
            values[minuteIndex] = m;
            time.setText(reminderTime(h, m));
        }, values[hourIndex], values[minuteIndex], android.text.format.DateFormat.is24HourFormat(this)).show());
        if (randomize) button(controls, "Random time", () -> {
            int current = values[hourIndex] * 60 + values[minuteIndex];
            int selected = java.util.concurrent.ThreadLocalRandom.current().nextInt(1439);
            if (selected >= current) selected++;
            values[hourIndex] = selected / 60;
            values[minuteIndex] = selected % 60;
            time.setText(reminderTime(values[hourIndex], values[minuteIndex]));
        });
    }

    private EditText[] reminderOffsetFields(LinearLayout fields, int[] initial) {
        text(fields, "Five alerts · minutes before the time", 16, ink, true);
        text(fields, "Use 0 for an alert at the scheduled time.", 14, muted, false);
        EditText[] offsets = new EditText[5];
        LinearLayout alerts = row(fields);
        for (int i = 0; i < offsets.length; i++) {
            offsets[i] = field(alerts, "Alert " + (i + 1), Integer.toString(initial[i]), true);
            offsets[i].setContentDescription("Alert " + (i + 1) + " minutes before");
            offsets[i].setInputType(InputType.TYPE_CLASS_NUMBER);
            offsets[i].setSelectAllOnFocus(true);
            offsets[i].setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        }

        return offsets;
    }

    private int[] readReminderOffsets(EditText[] offsets) {
        int[] leads = new int[offsets.length];
        java.util.Set<Integer> used = new java.util.HashSet<>();
        for (int i = 0; i < leads.length; i++) {
            try { leads[i] = Integer.parseInt(offsets[i].getText().toString().trim()); }
            catch (NumberFormatException invalid) { leads[i] = -1; }
            if (leads[i] < 0 || leads[i] > 10080 || !used.add(leads[i])) {
                offsets[i].setError("Use a different value between 0 and 10080.");
                return null;
            }
        }
        return leads;
    }

    private void editReminderDefaults() {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(18), dp(8), dp(18), dp(12));
        int minutes = LifeCheckReminders.defaultTime(this);
        int[] time = {minutes / 60, minutes % 60};
        android.widget.CheckBox randomDefault = new android.widget.CheckBox(this);
        randomDefault.setText("Random time for new reminders");
        randomDefault.setChecked(LifeCheckReminders.randomDefault(this));
        fields.addView(randomDefault);
        text(fields, "Scheduled time when random time is off", 16, ink, true);
        reminderTimeControls(fields, time, 0, false);
        EditText[] offsets = reminderOffsetFields(fields, LifeCheckReminders.defaultLeads(this));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Default notification times")
                .setView(fields).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int[] leads = readReminderOffsets(offsets);
            if (leads == null) return;
            LifeCheckReminders.saveDefaults(this, time[0] * 60 + time[1], leads, randomDefault.isChecked());
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void openReminderSoundSettings() {
        LifeCheckReminders.ensureChannel(this);
        try {
            startActivity(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                    .putExtra(Settings.EXTRA_CHANNEL_ID, LifeCheckReminders.CHANNEL));
        } catch (android.content.ActivityNotFoundException unavailable) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        }
    }

    private void remindersScreen() {
        frame("reminders", paper);
        text(page, "Routine notifications", 30, ink, true);
        android.app.NotificationManager manager = getSystemService(android.app.NotificationManager.class);
        if (!manager.areNotificationsEnabled()) {
            button(page, "Enable notifications", this::enableNotifications);
        }
        if (!exactAlarms && android.os.Build.VERSION.SDK_INT >= 31) {
            text(page, "Allow exact alarms to get reminders at the scheduled time.", 15, muted, false);
            button(page, "Allow exact alarms", () -> startActivity(new Intent(
                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName()))));
        }
        List<RoutineStore.Routine> routines = store.list();
        if (!routines.isEmpty()) button(page, "Add reminder", () -> reminderEditor(routines, null));
        else text(page, "Create a routine to schedule a reminder.", 16, muted, false);
        for (RoutineStore.Reminder reminder : store.reminders()) {
            RoutineStore.Routine routine = store.find(reminder.routineId);
            if (routine == null) continue;
            LinearLayout card = card();
            text(card, "Start " + routine.name, 20, ink, true);
            text(card, reminderTime(reminder.hour, reminder.minute) + " · " + reminderDays(reminder.days),
                    16, muted, false);
            LinearLayout actions = row(card);
            button(actions, "Edit", () -> reminderEditor(routines, reminder));
            button(actions, "Delete", () -> {
                store.deleteReminder(reminder.id);
                RoutineReminders.cancel(this, reminder.id);
                remindersScreen();
            });
        }
        button(page, "Back to routines", this::home);
    }

    private void enableNotifications() {
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED
                && !getPreferences(MODE_PRIVATE).getBoolean("askedNotifications", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("askedNotifications", true).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 20);
        } else {
            Intent settings = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                settings = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            }
            startActivityForResult(settings, 21);
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == 20 && "reminders".equals(screen)) remindersScreen();
        if (request == 20 && "lifeReminders".equals(screen)) lifeCheckRemindersScreen();
    }

    private String reminderTime(int hour, int minute) {
        java.util.Calendar time = java.util.Calendar.getInstance();
        time.set(java.util.Calendar.HOUR_OF_DAY, hour);
        time.set(java.util.Calendar.MINUTE, minute);
        return android.text.format.DateFormat.getTimeFormat(this).format(time.getTime());
    }

    private String reminderDays(int days) {
        if (days == ReminderSchedule.WEEKDAYS) return "Weekdays";
        if (days == ReminderSchedule.EVERY_DAY) return "Every day";
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < DAYS.length; i++) {
            if ((days & 1 << i) != 0) labels.add(DAYS[i]);
        }
        return android.text.TextUtils.join(", ", labels);
    }

    private void reminderEditor(List<RoutineStore.Routine> routines, RoutineStore.Reminder existing) {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(20), dp(8), dp(20), dp(8));
        text(fields, "Routine", 16, ink, true);
        android.widget.Spinner spinner = new android.widget.Spinner(this);
        List<String> names = new ArrayList<>();
        int selected = 0;
        for (int i = 0; i < routines.size(); i++) {
            RoutineStore.Routine routine = routines.get(i);
            names.add(routine.name);
            if (existing != null && routine.id == existing.routineId) selected = i;
        }
        android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(selected);
        fields.addView(spinner, new LinearLayout.LayoutParams(-1, dp(48)));
        int[] time = existing == null ? new int[]{7, 0} : new int[]{existing.hour, existing.minute};
        Button timeButton = button(fields, reminderTime(time[0], time[1]), () -> {});
        timeButton.setOnClickListener(view -> new android.app.TimePickerDialog(this,
                (picker, hour, minute) -> {
                    time[0] = hour;
                    time[1] = minute;
                    timeButton.setText(reminderTime(hour, minute));
                }, time[0], time[1], android.text.format.DateFormat.is24HourFormat(this)).show());

        int initialDays = existing == null ? ReminderSchedule.WEEKDAYS : existing.days;
        android.widget.CheckBox[] boxes = new android.widget.CheckBox[DAYS.length];
        LinearLayout choiceRow = null;
        for (int i = 0; i < DAYS.length; i++) {
            if (i % 3 == 0) choiceRow = row(fields);
            boxes[i] = new android.widget.CheckBox(this);
            boxes[i].setText(DAYS[i]);
            boxes[i].setChecked((initialDays & 1 << i) != 0);
            choiceRow.addView(boxes[i], new LinearLayout.LayoutParams(0, -2, 1));
        }
        ScrollView body = new ScrollView(this);
        body.addView(fields);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(existing == null ? "Add reminder" : "Edit reminder")
                .setView(body).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int days = 0;
            for (int i = 0; i < boxes.length; i++) if (boxes[i].isChecked()) days |= 1 << i;
            if (days == 0) {
                message("Select at least one day.");
                return;
            }
            if (existing != null) RoutineReminders.cancel(this, existing.id);
            RoutineStore.Reminder reminder = store.saveReminder(existing == null ? 0 : existing.id,
                    routines.get(spinner.getSelectedItemPosition()).id, time[0], time[1], days);
            RoutineReminders.schedule(this, reminder);
            dialog.dismiss();
            remindersScreen();
            if (!getSystemService(android.app.NotificationManager.class).areNotificationsEnabled()
                    && android.os.Build.VERSION.SDK_INT >= 33
                    && !getPreferences(MODE_PRIVATE).getBoolean("askedNotifications", false)) {
                enableNotifications();
            }
        }));
        dialog.show();
    }

    private void arrangeRoutines() {
        frame("arrange", paper);
        text(page, "Arrange routines", 30, ink, true);
        text(page, "Hold and drag a routine to move it.", 16, muted, false);
        List<RoutineStore.Routine> routines = store.list();
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        page.addView(list);
        arrangementRows(list, routines);
        button(page, "Save order", () -> {
            store.arrange(routines);
            home();
        });
        button(page, "Cancel", this::home);
    }

    private void arrangementRows(LinearLayout list, List<RoutineStore.Routine> routines) {
        list.removeAllViews();
        for (int i = 0; i < routines.size(); i++) {
            RoutineStore.Routine routine = routines.get(i);
            LinearLayout item = row(list);
            item.setGravity(Gravity.CENTER_VERTICAL);
            TextView handle = text(item, "☰  " + routine.name, 18, ink, true);
            handle.setLayoutParams(new LinearLayout.LayoutParams(0, dp(56), 1));
            handle.setGravity(Gravity.CENTER_VERTICAL);
            handle.setOnLongClickListener(view -> view.startDrag(null,
                    new android.view.View.DragShadowBuilder(view), routine, 0));
            item.setOnDragListener((view, event) -> {
                if (!(event.getLocalState() instanceof RoutineStore.Routine)) return false;
                switch (event.getAction()) {
                    case android.view.DragEvent.ACTION_DRAG_ENTERED:
                        view.setBackgroundColor(cardColor);
                        return true;
                    case android.view.DragEvent.ACTION_DRAG_EXITED:
                    case android.view.DragEvent.ACTION_DRAG_ENDED:
                        view.setBackgroundColor(Color.TRANSPARENT);
                        return true;
                    case android.view.DragEvent.ACTION_DROP:
                        RoutineStore.Routine moving = (RoutineStore.Routine) event.getLocalState();
                        if (moving != routine && routines.remove(moving)) {
                            int target = routines.indexOf(routine);
                            if (event.getY() >= view.getHeight() / 2f) target++;
                            routines.add(target, moving);
                            list.post(() -> arrangementRows(list, routines));
                        }
                        return true;
                    default: return true;
                }
            });
            final int index = i;
            if (i > 0) orderButton(item, "↑", "Move up", () -> {
                java.util.Collections.swap(routines, index, index - 1);
                arrangementRows(list, routines);
            });
            if (i + 1 < routines.size()) orderButton(item, "↓", "Move down", () -> {
                java.util.Collections.swap(routines, index, index + 1);
                arrangementRows(list, routines);
            });
        }
    }

    private void orderButton(LinearLayout item, String arrow, String label, Runnable move) {
        Button button = button(item, arrow, move);
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(48), -2));
        button.setMinimumWidth(0);
        button.setContentDescription(label);
    }

    private void routineMenu(Button anchor, RoutineStore.Routine routine) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, "Edit");
        menu.getMenu().add(0, 2, 1, "Export");
        menu.getMenu().add(0, 3, 2, "Reduce all by 5%");
        if (hasReduction(routine)) menu.getMenu().add(0, 5, 3, "Undo last 5% reduction");
        menu.getMenu().add(0, 6, 4, "Increment reps");
        menu.getMenu().add(0, 7, 5, "Copy Routine");
        menu.getMenu().add(0, 8, 6, "Level Up");
        menu.getMenu().add(0, 4, 7, "Delete");
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    RoutineRun active = RoutinePlaybackService.current();
                    if (active != null && active.routineId == routine.id) {
                        run = active;
                        RoutinePlaybackService.setActivityVisible(resumed);
                        editRunningRoutine();
                    } else {
                        editor(routine);
                    }
                    return true;
                case 2: exportCsv(routine); return true;
                case 3: confirmReduction(routine); return true;
                case 4: confirmDelete(routine); return true;
                case 5: undoReduction(routine); return true;
                case 6: incrementReps(routine); return true;
                case 7: copyRoutine(routine); return true;
                case 8: confirmLevelUp(routine, this::home); return true;
                default: return false;
            }
        });
        menu.show();
    }

    private void copyRoutine(RoutineStore.Routine source) {
        java.util.Set<String> names = new java.util.HashSet<>();
        for (RoutineStore.Routine routine : store.list()) names.add(routine.name.toLowerCase(Locale.ROOT));
        int number = 2;
        String name;
        do {
            name = source.name + " (" + number++ + ")";
        } while (names.contains(name.toLowerCase(Locale.ROOT)));

        RoutineStore.Routine copy = new RoutineStore.Routine(0, name);
        copy.weekdays = source.weekdays;
        copy.phase = source.phase;
        for (RoutineStore.Task task : source.tasks) {
            copy.tasks.add(new RoutineStore.Task(task.name, task.durationMs, task.color));
        }
        saveRoutine(copy);
        home();
        message("Created " + name + ".");
    }

    private void confirmReduction(RoutineStore.Routine routine) {
        new AlertDialog.Builder(this).setTitle("Reduce all by 5%?")
                .setMessage("Shorten tasks in " + routine.name + ". Each task keeps at least 3 seconds.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Reduce and save", (dialog, which) -> {
                    boolean changes = false;
                    for (RoutineStore.Task task : routine.tasks) {
                        if (TaskTiming.reduce(task.durationMs) != task.durationMs) changes = true;
                    }
                    if (!changes) {
                        message("Tasks are already at the minimum duration.");
                        return;
                    }
                    for (int i = 0; i < routine.tasks.size(); i++) {
                        RoutineStore.Task task = routine.tasks.get(i);
                        int shorter = TaskTiming.reduce(task.durationMs);
                        routine.tasks.set(i, task.withDuration(shorter, shorter != task.durationMs ? task.durationMs : 0));
                    }
                    saveRoutine(routine);
                    home();
                    message("Routine durations saved.");
                }).show();
    }

    private void confirmLevelUp(RoutineStore.Routine routine, Runnable finished) {
        new AlertDialog.Builder(this).setTitle("Level Up?")
                .setMessage("Reduce durations by 5% and add one to each rep count in " + routine.name + ".")
                .setNegativeButton("Cancel", null).setPositiveButton("Level Up", (dialog, which) -> {
                    int shortenedTasks = 0;
                    int increasedRepTasks = 0;
                    boolean shortened = false;
                    for (RoutineStore.Task task : routine.tasks) shortened |= TaskTiming.reduce(task.durationMs) != task.durationMs;
                    for (int i = 0; i < routine.tasks.size(); i++) {
                        RoutineStore.Task task = routine.tasks.get(i);
                        String name = TaskTiming.incrementReps(task.name);
                        int duration = TaskTiming.reduce(task.durationMs);
                        if (!name.equals(task.name)) increasedRepTasks++;
                        if (duration != task.durationMs) shortenedTasks++;
                        int undo = shortened ? (duration == task.durationMs ? 0 : task.durationMs) : task.undoMs;
                        routine.tasks.set(i, task.withName(name).withDuration(duration, undo));
                    }
                    if (shortenedTasks == 0 && increasedRepTasks == 0) {
                        message("No durations or reps to change.");
                        return;
                    }
                    store.saveLevelUp(routine, shortenedTasks + " shortened · " + increasedRepTasks + " with more reps");
                    warnLargeRoutine(routine.tasks.size());
                    message("Routine leveled up.");
                    finished.run();
                }).show();
    }

    private boolean hasReduction(RoutineStore.Routine routine) {
        for (RoutineStore.Task task : routine.tasks) if (task.undoMs != 0) return true;
        return false;
    }

    private void undoReduction(RoutineStore.Routine routine) {
        for (int i = 0; i < routine.tasks.size(); i++) {
            RoutineStore.Task task = routine.tasks.get(i);
            if (task.undoMs != 0) routine.tasks.set(i, task.withDuration(task.undoMs, 0));
        }
        saveRoutine(routine);
        home();
        message("Previous durations restored.");
    }

    private void incrementReps(RoutineStore.Routine routine) {
        boolean changed = false;
        for (int i = 0; i < routine.tasks.size(); i++) {
            RoutineStore.Task task = routine.tasks.get(i);
            String name = TaskTiming.incrementReps(task.name);
            if (!name.equals(task.name)) {
                routine.tasks.set(i, task.withName(name));
                changed = true;
            }
        }
        if (changed) {
            saveRoutine(routine);
            message("Reps incremented.");
        } else {
            message("No rep numbers found, such as _12_.");
        }
    }

    private EditText field(LinearLayout parent, String hint, String value, boolean numeric) {
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setInputType(numeric ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setTextColor(ink);
        field.setHintTextColor(muted);
        field.setText(value);
        field.setHint(hint);
        parent.addView(field, new LinearLayout.LayoutParams(-1, -2));
        return field;
    }

    private void editor(RoutineStore.Routine routine) {
        frame("edit", paper);
        android.widget.FrameLayout editorViewport = addEditorNavigation();
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.VERTICAL);
        toolbar.setPadding(dp(20), dp(8), dp(20), dp(4));
        toolbar.setElevation(dp(5));
        toolbar.setBackgroundColor(cardColor);
        root.addView(toolbar, 0, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout controls = row(toolbar);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        Button collapse = button(controls, "⌄", () -> {});
        collapse.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        collapse.setMinimumWidth(0);
        collapse.setPadding(0, 0, 0, 0);
        collapse.setTextSize(23);
        collapse.setContentDescription("Expand editor header");

        android.widget.FrameLayout heading = new android.widget.FrameLayout(this);
        controls.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        TextView title = new TextView(this);
        title.setText(editingRun ? "Edit current run" : routine.id == 0 ? "New routine" : "Edit routine");
        title.setTextSize(25);
        title.setTextColor(ink);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setPadding(dp(8), 0, dp(8), 0);
        heading.addView(title);

        Button add = new Button(this);
        add.setText("+");
        add.setTextSize(28);
        add.setTextColor(Color.WHITE);
        add.setContentDescription("Add task at bottom");
        add.setMinWidth(0);
        add.setMinimumWidth(0);
        add.setMinHeight(0);
        add.setMinimumHeight(0);
        add.setPadding(0, 0, 0, 0);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(ACCENT);
        add.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(0x44ffffff), circle, null));
        add.setElevation(dp(4));
        controls.addView(add, new LinearLayout.LayoutParams(dp(52), dp(52)));
        add.setOnClickListener(view -> {
            int before = taskRows.getChildCount();
            addEditorTask(null);
            if (taskRows.getChildCount() > before) {
                focusEditorTaskName(before);
            }
        });

        LinearLayout searchControls = row(toolbar);
        taskSearch = field(searchControls, "Find Task", "", false);
        taskSearch.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        taskSearch.setInputType(InputType.TYPE_CLASS_TEXT);
        Button go = button(searchControls, "Go to", this::pickEditorTask);
        go.setLayoutParams(new LinearLayout.LayoutParams(dp(82), -2));
        title.setVisibility(android.view.View.GONE);
        searchControls.setVisibility(android.view.View.GONE);
        collapse.setOnClickListener(view -> {
            boolean hide = title.getVisibility() == android.view.View.VISIBLE;
            if (hide) {
                if (taskSearch.hasFocus()) {
                    getSystemService(android.view.inputmethod.InputMethodManager.class)
                            .hideSoftInputFromWindow(taskSearch.getWindowToken(), 0);
                    taskSearch.clearFocus();
                }
                taskSearch.setText("");
            }
            int visibility = hide ? android.view.View.GONE : android.view.View.VISIBLE;
            title.setVisibility(visibility);
            searchControls.setVisibility(visibility);
            collapse.setText(hide ? "⌄" : "⌃");
            collapse.setContentDescription(hide ? "Expand editor header" : "Collapse editor header");
        });
        routineName = field(page, "Routine name", routine.name, false);
        editorWeekdays = routine.weekdays;
        Button weekdays = button(page, weekdayLabel(), () -> {});
        weekdays.setOnClickListener(view -> chooseRoutineWeekdays(weekdays));
        editorPhase = field(page, "Phase (optional)", routine.phase == null ? "" : routine.phase.toString(), true);
        editorPhase.setInputType(InputType.TYPE_CLASS_NUMBER);
        editorExpectedStart = routine.expectedStart;
        Button startTime = button(page, expectedStartLabel(), () -> {});
        startTime.setOnClickListener(view -> chooseExpectedStart(startTime));
        text(page, editingRun ? (run.routineId == 0 ? "This older run is paused while you edit. Changes apply to this run only." : "Changes save to the routine. The timer is paused while you edit.")
                : "Tasks run from top to bottom. Enter durations in seconds.", 15, muted, false);
        expandedEditorTask = null;
        taskRows = new LinearLayout(this);
        taskRows.setOrientation(LinearLayout.VERTICAL);
        page.addView(taskRows);
        editorTaskDrag = new EditorTaskDrag(root, editorViewport, scroll, taskRows, dark ? 0xff79dbc1 : ACCENT);

        noTaskMatches = text(page, "No matching tasks", 15, muted, false);
        noTaskMatches.setVisibility(android.view.View.GONE);
        taskSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                filterTasks();
            }
            @Override public void afterTextChanged(Editable value) {}
        });
        Button save = button(page, editingRun ? (run.routineId == 0 ? "Apply to this run" : "Save and return to timer") : "Save routine", () -> saveEditor(routine.id));
        button(page, "Cancel", this::confirmDiscardEditor);
        if (routine.id != 0 && !editingOtherRoutine) {
            button(page, "Delete routine", () -> confirmDelete(routine));
        }
        Button r7 = button(toolbar, "R7-This Routine", this::createEditorR7Task);
        loadEditorRows(routine.tasks, add, go, save, r7);
    }

    private String expectedStartLabel() {
        return editorExpectedStart < 0 ? "Expected Start Time · Off"
                : "Expected Start Time · " + reminderTime(editorExpectedStart / 60, editorExpectedStart % 60);
    }

    private void chooseExpectedStart(Button button) {
        int initial = editorExpectedStart < 0 ? 480 : editorExpectedStart;
        android.app.TimePickerDialog picker = new android.app.TimePickerDialog(this, (view, hour, minute) -> {
            editorExpectedStart = hour * 60 + minute;
            button.setText(expectedStartLabel());
        }, initial / 60, initial % 60, android.text.format.DateFormat.is24HourFormat(this));
        picker.setTitle("Expected Start Time");
        picker.setButton(AlertDialog.BUTTON_NEUTRAL, "Turn off", (dialog, which) -> {
            editorExpectedStart = -1;
            button.setText(expectedStartLabel());
        });
        picker.show();
    }

    private void scheduleEditedExpectedStart(RoutineStore.Routine routine) {
        RoutineReminders.scheduleExpected(this, routine);
        if (routine.expectedStart >= 0 && android.os.Build.VERSION.SDK_INT >= 33
                && !getSystemService(android.app.NotificationManager.class).areNotificationsEnabled()
                && !getPreferences(MODE_PRIVATE).getBoolean("askedNotifications", false)) enableNotifications();
    }

    private String weekdayLabel() {
        return editorWeekdays == 0 ? "Routine days · Any day" : "Routine days · " + reminderDays(editorWeekdays);
    }

    private void chooseRoutineWeekdays(Button button) {
        boolean[] selected = new boolean[DAYS.length];
        for (int i = 0; i < DAYS.length; i++) selected[i] = (editorWeekdays & 1 << i) != 0;
        new AlertDialog.Builder(this).setTitle("Routine days")
                .setMultiChoiceItems(DAYS, selected, (dialog, which, checked) -> selected[which] = checked)
                .setNegativeButton("Cancel", null).setPositiveButton("Apply", (dialog, which) -> {
                    editorWeekdays = 0;
                    for (int i = 0; i < selected.length; i++) if (selected[i]) editorWeekdays |= 1 << i;
                    button.setText(weekdayLabel());
                }).show();
    }

    private void loadEditorRows(List<RoutineStore.Task> tasks, Button add, Button go, Button save, Button r7) {
        if (tasks.isEmpty()) {
            addEditorTask(null);
            return;
        }
        LinearLayout loadingRows = taskRows;
        LinearLayout editorRoot = root;
        int initialTask = editingRun ? run.index : -1;
        TextView status = text(page, "Loading tasks…", 15, muted, false);
        loadingRows.setVisibility(android.view.View.GONE);
        add.setEnabled(false);
        r7.setEnabled(false);
        go.setEnabled(false);
        save.setEnabled(false);
        taskSearch.setEnabled(false);
        editorRoot.postOnAnimation(new Runnable() {
            private int loaded;

            @Override public void run() {
                if (root != editorRoot || !editorRoot.isAttachedToWindow()) return;
                long until = SystemClock.uptimeMillis() + 8;
                int batchEnd = Math.min(loaded + 12, tasks.size());
                do {
                    addEditorTask(tasks.get(loaded++));
                } while (loaded < batchEnd && SystemClock.uptimeMillis() < until);
                if (loaded < tasks.size()) {
                    editorRoot.postOnAnimation(this);
                    return;
                }
                loadingRows.setVisibility(android.view.View.VISIBLE);
                status.setVisibility(android.view.View.GONE);
                add.setEnabled(true);
                r7.setEnabled(true);
                go.setEnabled(true);
                save.setEnabled(true);
                taskSearch.setEnabled(true);
                if (initialTask >= 0) revealEditorTask(loadingRows.getChildAt(initialTask));
            }
        });
    }

    private android.widget.FrameLayout addEditorNavigation() {
        ScrollView editorScroll = scroll;
        editorScroll.setVerticalScrollBarEnabled(false);
        root.removeView(editorScroll);
        LinearLayout body = row(root);
        body.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1));
        android.widget.FrameLayout viewport = new android.widget.FrameLayout(this);
        body.addView(viewport, new LinearLayout.LayoutParams(0, -1, 1));
        viewport.addView(editorScroll, new android.widget.FrameLayout.LayoutParams(-1, -1));

        LinearLayout rail = new LinearLayout(this);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setBackgroundColor(cardColor);
        body.addView(rail, new LinearLayout.LayoutParams(dp(46), -1));
        Button top = button(rail, "⇈", () -> editorScroll.smoothScrollTo(0, 0));
        top.setContentDescription("Go to top");
        top.setMinimumWidth(0);
        top.setPadding(0, 0, 0, 0);
        top.setTextSize(21);
        rail.addView(new EditorScrollThumb(editorScroll, muted), new LinearLayout.LayoutParams(-1, 0, 1));
        Button bottom = button(rail, "⇊", () -> editorScroll.smoothScrollTo(0, editorScroll.getChildAt(0).getHeight()));
        bottom.setContentDescription("Go to bottom");
        bottom.setMinimumWidth(0);
        bottom.setPadding(0, 0, 0, 0);
        bottom.setTextSize(21);
        return viewport;
    }

    private void confirmDiscardEditor() {
        new AlertDialog.Builder(this).setTitle("Discard changes?")
                .setMessage("Your unsaved edits will be lost.")
                .setNegativeButton("Keep editing", null)
                .setPositiveButton("Discard", (dialog, which) -> {
                    if (editingRun) leaveRunEditor(null, null, 0, false, 0);
                    else if (editingOtherRoutine) returnFromOtherEditor();
                    else home();
                }).show();
    }

    private void confirmDelete(RoutineStore.Routine routine) {
        new AlertDialog.Builder(this).setTitle("Delete " + routine.name + "?")
                .setMessage("This also deletes its scheduled reminders.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dialog, which) -> {
                    List<RoutineStore.Reminder> reminders = store.reminders();
                    store.delete(routine);
                    RoutineReminders.cancelExpected(this, routine.id);
                    for (RoutineStore.Reminder reminder : reminders) {
                        if (reminder.routineId == routine.id) RoutineReminders.cancel(this, reminder.id);
                    }
                    home();
                }).show();
    }

    private EditorTaskCard expandedEditorTask;

    private final class EditorTaskCard extends LinearLayout {
        private final GradientDrawable shape = new GradientDrawable();
        private final TextView summary;
        private final RoutineStore.Task original;
        private final int initialColor;
        private LinearLayout details;
        private EditText name;
        private EditorClock duration;
        private Button color;

        EditorTaskCard(RoutineStore.Task task) {
            super(MainActivity.this);
            original = task;
            initialColor = task == null ? randomColor() : task.color;
            setOrientation(VERTICAL);
            setPadding(dp(10), dp(6), dp(10), dp(6));
            shape.setCornerRadius(dp(12));
            setBackground(shape);
            setTaskColor(initialColor);
            LinearLayout actions = row(this);
            actions.setGravity(Gravity.CENTER_VERTICAL);
            summary = text(actions, "", 16, ink, true);
            summary.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            summary.setMaxLines(2);
            summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
            summary.setOnClickListener(view -> {
                if (expandedEditorTask == this) close();
                else {
                    open();
                    revealEditorTask(this);
                }
            });
            Button handle = editorCardAction(actions, "═", "Drag to reorder task");
            editorTaskDrag.attachHandle(handle, this);
            Button more = editorCardAction(actions, "⋯", "Task options");
            more.setOnClickListener(view -> editorTaskMenu(more, this));
            updateSummary();
        }

        void open() {
            if (expandedEditorTask == this) return;
            if (expandedEditorTask != null) expandedEditorTask.close();
            expandedEditorTask = this;
            if (details == null) {
                details = new LinearLayout(MainActivity.this);
                details.setOrientation(VERTICAL);
                details.setTag(this);
                addView(details);
                name = field(details, "Task name", nameValue(), false);
                duration = new EditorClock(original == null ? 90000 : original.durationMs);
                details.addView(duration, new LinearLayout.LayoutParams(-1, -2));
                color = colorButton(details, initialColor);
                useAutoColor(name, color);
            } else {
                addView(details);
            }
        }

        void close() {
            if (expandedEditorTask != this) return;
            expandedEditorTask = null;
            removeView(details);
            updateSummary();
            if (taskSearch.length() != 0) filterTasks();
        }

        String nameValue() {
            return name == null ? (original == null ? "" : original.name) : name.getText().toString();
        }

        RoutineStore.Task read() {
            if (details == null && original != null) return original;
            if (details == null) open();
            return readEditorTask(name, duration, (int) color.getTag(), editingRun ? original : null);
        }

        void updateSummary() {
            String label = nameValue().trim();
            int ms = original == null ? 90000 : original.durationMs;
            if (duration != null) {
                try { ms = duration.readDuration(); }
                catch (NumberFormatException | ArithmeticException ignored) { ms = -1; }
            }
            String time = ms < 0 ? "Check time" : TaskTiming.seconds(ms) + " s";
            summary.setText((label.isEmpty() ? "New task" : label) + " · " + time);
        }

        void setTaskColor(int color) {
            shape.setColor(blendCardColor(color, dark ? 28 : 24));
            shape.setStroke(dp(3), color);
        }
    }

    private Button editorCardAction(LinearLayout row, String symbol, String description) {
        Button action = button(row, symbol, () -> {});
        action.setLayoutParams(new LinearLayout.LayoutParams(dp(46), dp(44)));
        action.setMinWidth(0);
        action.setMinimumWidth(0);
        action.setPadding(0, 0, 0, 0);
        action.setContentDescription(description);
        return action;
    }

    private int blendCardColor(int color, int percent) {
        int base = 100 - percent;
        return Color.rgb((Color.red(cardColor) * base + Color.red(color) * percent) / 100,
                (Color.green(cardColor) * base + Color.green(color) * percent) / 100,
                (Color.blue(cardColor) * base + Color.blue(color) * percent) / 100);
    }

    private void addEditorTask(RoutineStore.Task task) {
        addEditorTask(task, taskRows.getChildCount());
    }

    private void addEditorTask(RoutineStore.Task task, int position) {
        EditorTaskCard item = new EditorTaskCard(task);
        LinearLayout.LayoutParams itemLayout = new LinearLayout.LayoutParams(-1, -2);
        itemLayout.bottomMargin = dp(8);
        taskRows.addView(item, position, itemLayout);
    }

    private void focusEditorTaskName(int position) {
        taskSearch.setText("");
        EditorTaskCard item = (EditorTaskCard) taskRows.getChildAt(position);
        item.open();
        EditText name = item.name;
        name.requestFocus();
        name.post(() -> {
            if (!name.hasFocus() || !name.isAttachedToWindow()) return;
            scroll.smoothScrollTo(0, taskRows.getTop() + item.getTop());
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .showSoftInput(name, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        });
    }

    private void editorTaskMenu(Button anchor, EditorTaskCard item) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, "Add task above");
        menu.getMenu().add(0, 2, 1, "Add task below");
        menu.getMenu().add(0, 4, 2, "Split Task");
        menu.getMenu().add(0, 5, 3, "Move __ <<");
        menu.getMenu().add(0, 6, 4, "Move __ >>");
        menu.getMenu().add(0, 3, 5, "Remove task");
        menu.setOnMenuItemClickListener(option -> {
            int index = taskRows.indexOfChild(item);
            if (option.getItemId() == 3) {
                item.close();
                taskRows.removeView(item);
                filterTasks();
            } else if (option.getItemId() == 4) {
                splitEditorTask(item);
            } else if (option.getItemId() == 5 || option.getItemId() == 6) {
                moveEditorTask(item, option.getItemId() == 5 ? -1 : 1);
            } else {
                int before = taskRows.getChildCount();
                int position = index + (option.getItemId() == 2 ? 1 : 0);
                addEditorTask(null, position);
                if (taskRows.getChildCount() > before) {
                    focusEditorTaskName(position);
                }
            }
            return true;
        });
        menu.show();
    }

    private void moveEditorTask(LinearLayout item, int direction) {
        int index = taskRows.indexOfChild(item);
        int max = direction < 0 ? index : taskRows.getChildCount() - 1 - index;
        if (max <= 0) {
            message("No tasks in that direction.");
            return;
        }
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(20), dp(6), dp(20), 0);
        EditText count = field(fields, "Number of tasks", "1", true);
        count.setInputType(InputType.TYPE_CLASS_NUMBER);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(direction < 0 ? "Move __ <<" : "Move __ >>")
                .setView(fields).setNegativeButton("Cancel", null).setPositiveButton("Move", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int amount;
            try { amount = Integer.parseInt(count.getText().toString().trim()); }
            catch (NumberFormatException invalid) { amount = 0; }
            if (amount < 1 || amount > max) {
                count.setError("Enter 1 to " + max);
                return;
            }
            taskRows.removeView(item);
            taskRows.addView(item, index + direction * amount);
            taskSearch.setText("");
            dialog.dismiss();
            revealEditorTask(item);
        }));
        dialog.show();
    }

    private void splitEditorTask(EditorTaskCard item) {
        item.open();
        EditText name = item.name;
        EditorClock duration = item.duration;
        Button color = item.color;
        RoutineStore.Task original = readEditorTask(name, duration, (int) color.getTag(), null);
        if (original == null) return;
        splitTaskDialog(original, (first, second) -> {
            int position = taskRows.indexOfChild(item);
            if (position < 0) return false;
            name.setText(first.name);
            duration.setDuration(first.durationMs);
            showColor(color, first.color);
            item.updateSummary();
            addEditorTask(second, position + 1);
            taskSearch.setText("");
            filterTasks();
            return true;
        }, null);
    }

    private interface SplitSelection {
        boolean accept(RoutineStore.Task first, RoutineStore.Task second);
    }

    private void splitTaskDialog(RoutineStore.Task task, SplitSelection save, Runnable onDismiss) {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(20), dp(8), dp(20), dp(8));
        text(fields, "First task", 16, ink, true);
        EditText firstName = field(fields, "First task name", task.name, false);
        EditText firstTime = field(fields, "First task seconds", TaskTiming.seconds(task.durationMs), true);
        text(fields, "Second task", 16, ink, true);
        EditText secondName = field(fields, "Second task name", task.name, false);
        EditText secondTime = field(fields, "Second task seconds", TaskTiming.seconds(task.durationMs), true);
        ScrollView dialogScroll = new ScrollView(this);
        dialogScroll.addView(fields);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Split Task")
                .setView(dialogScroll).setNegativeButton("Cancel", null).setPositiveButton("Split", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(view -> {
                    RoutineStore.Task first = readTask(firstName, firstTime, task.color);
                    RoutineStore.Task second = readTask(secondName, secondTime, task.color);
                    if (first == null || second == null) return;
                    if (first.name.equalsIgnoreCase(second.name)) {
                        secondName.setError("Give the two tasks different names");
                        secondName.requestFocus();
                        return;
                    }
                    int color;
                    do { color = randomColor(); } while (color == first.color);
                    if (save.accept(first, second.withColor(color))) dialog.dismiss();
                }));
        if (onDismiss != null) dialog.setOnDismissListener(ignored -> onDismiss.run());
        dialog.show();
    }

    private void filterTasks() {
        String query = TaskSearch.normalize(taskSearch.getText().toString());
        String[] words = query.isEmpty() ? new String[0] : query.split(" ");
        boolean anyVisible = false;
        for (int i = 0; i < taskRows.getChildCount(); i++) {
            EditorTaskCard item = (EditorTaskCard) taskRows.getChildAt(i);
            boolean matches = words.length == 0 || TaskSearch.matches(item.nameValue(), words);
            item.setVisibility(matches ? android.view.View.VISIBLE : android.view.View.GONE);
            anyVisible |= matches;
        }
        noTaskMatches.setVisibility(!query.isEmpty() && !anyVisible
                ? android.view.View.VISIBLE : android.view.View.GONE);
    }

    private final class EditorClock extends LinearLayout {
        private final EditText minutes;
        private final EditText seconds;

        EditorClock(int milliseconds) {
            super(MainActivity.this);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            minutes = field(this, "Minutes", "", true);
            minutes.setInputType(InputType.TYPE_CLASS_NUMBER);
            minutes.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            TextView colon = text(this, ":", 24, ink, true);
            colon.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
            seconds = field(this, "Seconds", "", true);
            seconds.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            minutes.setContentDescription("Duration minutes");
            seconds.setContentDescription("Duration seconds");
            setDuration(milliseconds);
            android.view.View.OnFocusChangeListener normalize = (view, focused) -> {
                if (!focused) {
                    try { setDuration(readDuration()); }
                    catch (NumberFormatException | ArithmeticException ignored) {
                        // Keep invalid input visible for correction.
                    }
                }
            };
            minutes.setOnFocusChangeListener(normalize);
            seconds.setOnFocusChangeListener(normalize);
        }

        int readDuration() {
            return TaskTiming.parseEditorClock(minutes.getText().toString().trim(), seconds.getText().toString().trim());
        }

        void setDuration(int milliseconds) {
            minutes.setText(Integer.toString(milliseconds / 60000));
            int remainder = milliseconds % 60000;
            String value = TaskTiming.seconds(remainder);
            seconds.setText(remainder < 10000 ? "0" + value : value);
            seconds.setError(null);
        }
    }

    private RoutineStore.Task readEditorTask(EditText name, EditorClock clock, int color, RoutineStore.Task original) {
        String label = name.getText().toString().trim();
        if (label.isEmpty()) {
            name.setError("Enter a task name");
            return null;
        }
        try {
            int duration = clock.readDuration();
            if (duration >= TaskTiming.MIN || (original != null && duration == original.durationMs)) {
                clock.setDuration(duration);
                return new RoutineStore.Task(label, duration, color);
            }
        } catch (NumberFormatException | ArithmeticException ignored) {
            // Report the allowed range on the input.
        }
        clock.seconds.setError("Enter a duration from 0:03 to 1440:00");
        return null;
    }

    private RoutineStore.Task readTask(EditText name, EditText time, int color) {
        String label = name.getText().toString().trim();
        if (label.isEmpty()) {
            name.setError("Enter a task name");
            return null;
        }
        try {
            int milliseconds = TaskTiming.parse(time.getText().toString().trim().replace(',', '.'));
            return new RoutineStore.Task(label, milliseconds, color);
        } catch (NumberFormatException | ArithmeticException ignored) {
            // Show the same duration guidance for blank and out-of-range input.
        }
        time.setError("Enter 3 to 86400 seconds, e.g. 5.5");
        return null;
    }

    private void editRunningRoutine() {
        if (run == null || !stillCurrent(run, run.index)) return;
        handler.removeCallbacksAndMessages(null);
        audio.silence();
        pausedBeforeEdit = run.paused;
        run.remaining = Math.max(1, timeLeft());
        run.paused = true;
        editingRun = true;
        checkpoint(null, null, System.currentTimeMillis(), false);
        RoutineStore.Routine draft = new RoutineStore.Routine(0, run.name);
        draft.tasks.addAll(run.tasks);
        RoutineStore.Routine saved = run.routineId == 0 ? null : store.find(run.routineId);
        if (saved != null) {
            draft.weekdays = saved.weekdays;
            draft.phase = saved.phase;
            draft.expectedStart = saved.expectedStart;
        }
        editor(draft);
    }

    private void leaveRunEditor(RoutineStore.Routine draft, RoutineStore.Routine savedDraft,
            int resumeIndex, boolean sameTask, long firstRemaining) {
        editingRun = false;
        if (draft != null) {
            run.name = draft.name;
            run.tasks.clear();
            run.tasks.addAll(draft.tasks);
            run.index = resumeIndex;
            if (savedDraft != null) run.linkInOrder();
            run.remaining = firstRemaining > 0 ? firstRemaining : currentTask().durationMs;
            if (!sameTask) {
                run.announcedIndex = -1;
            } else {
                run.announcedIndex = resumeIndex;
                run.lastBeep = 4;
            }
        }
        run.paused = pausedBeforeEdit;
        run.deadline = SystemClock.elapsedRealtime() + run.remaining;
        saveRunChanges(savedDraft, draft == null ? null : "Edited current run", null);
        if (savedDraft != null) scheduleEditedExpectedStart(savedDraft);
        else if (draft != null) warnLargeRoutine(draft.tasks.size());
        runner();
    }

    private boolean warnAboutDuplicateTasks() {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < taskRows.getChildCount(); i++) {
            EditorTaskCard row = (EditorTaskCard) taskRows.getChildAt(i);
            String name = row.nameValue().trim();
            if (name.isEmpty() || seen.add(name.toLowerCase(Locale.ROOT))) continue;

            int duplicateIndex = i;
            AlertDialog warning = new AlertDialog.Builder(this).setTitle("Duplicate task name")
                    .setMessage("“" + name + "” appears more than once. Rename the second copy to save.")
                    .setPositiveButton("Rename task", null).create();
            warning.setOnDismissListener(dialog -> {
                if (!"edit".equals(screen) || row.getParent() != taskRows) return;
                focusEditorTaskName(duplicateIndex);
                row.name.setSelection(row.name.length());
            });
            warning.show();
            return true;
        }
        return false;
    }

    private void saveEditor(long id) {
        if (warnAboutDuplicateTasks()) return;
        String name = routineName.getText().toString().trim();
        if (name.isEmpty()) {
            routineName.setError("Enter a routine name");
            return;
        }
        RoutineStore.Routine routine = new RoutineStore.Routine(id, name);
        String phase = editorPhase.getText().toString().trim();
        if (!phase.isEmpty()) {
            if (!phase.matches("[0-9]+")) {
                editorPhase.setError("Enter a whole number");
                editorPhase.requestFocus();
                return;
            }
            routine.phase = new java.math.BigInteger(phase);
        }
        routine.weekdays = editorWeekdays;
        routine.expectedStart = editorExpectedStart;
        RoutineStore.Routine stored = editingRun && run.routineId != 0 ? store.find(run.routineId) : null;
        RoutineStore.Routine savedDraft = stored == null ? null : new RoutineStore.Routine(stored.id, name);
        if (savedDraft != null) {
            savedDraft.weekdays = editorWeekdays;
            savedDraft.phase = routine.phase;
            savedDraft.expectedStart = editorExpectedStart;
        }
        int resumeIndex = -1;
        boolean sameTask = false;
        long firstRemaining = 0;
        for (int i = 0; i < taskRows.getChildCount(); i++) {
            EditorTaskCard item = (EditorTaskCard) taskRows.getChildAt(i);
            RoutineStore.Task original = item.original;
            RoutineStore.Task task = item.read();
            if (task == null) {
                taskSearch.setText("");
                item.open();
                revealEditorTask(item);
                return;
            }
            if (savedDraft != null) {
                RoutineStore.Task saved = original == null ? null : savedTask(stored, original);
                if (saved != null && original.durationMs == task.durationMs) {
                    savedDraft.tasks.add(saved.withName(task.name).withColor(task.color));
                } else {
                    savedDraft.tasks.add(task);
                }
            }
            if (editingRun && original == currentTask()) {
                long adjusted = Math.max(1, Math.min(TaskTiming.MAX,
                        run.remaining + task.durationMs - original.durationMs));
                resumeIndex = i;
                firstRemaining = adjusted;
                sameTask = task.name.equals(original.name);
            } else if (original != null && original.durationMs == task.durationMs) {
                task = task.withDuration(task.durationMs, original.undoMs);
            }
            routine.tasks.add(task);
        }
        if (routine.tasks.isEmpty()) {
            message("Add at least one task.");
            return;
        }
        if (editingRun) {
            if (resumeIndex < 0) resumeIndex = Math.min(run.index, routine.tasks.size() - 1);
            leaveRunEditor(routine, savedDraft, resumeIndex, sameTask, firstRemaining);
        }
        else {
            saveRoutine(routine);
            scheduleEditedExpectedStart(routine);
            if (editingOtherRoutine) returnFromOtherEditor();
            else home();
        }
    }

    private void editOtherRoutine() {
        if (run == null) return;
        RoutineRun owner = run;
        List<RoutineStore.Routine> choices = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (RoutineStore.Routine routine : store.list()) {
            if (routine.id != owner.routineId) {
                choices.add(routine);
                labels.add(routine.name);
            }
        }
        AlertDialog.Builder picker = new AlertDialog.Builder(this).setTitle("Edit Other Routine")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Make New Routine", (dialog, which) ->
                        openOtherRoutineEditor(owner, new RoutineStore.Routine(0, "")));
        if (choices.isEmpty()) {
            picker.setMessage("Create a new routine while your timer runs.");
        } else {
            picker.setItems(labels.toArray(new String[0]), (dialog, which) ->
                    openOtherRoutineEditor(owner, choices.get(which)));
        }
        picker.show();
    }

    private void openOtherRoutineEditor(RoutineRun owner, RoutineStore.Routine routine) {
        RoutineRun active = RoutinePlaybackService.current();
        if (active == null && run == null) {
            editor(routine);
            return;
        }
        if (run != owner || active != owner) return;
        if (!RoutinePlaybackService.ensureStarted(this)) {
            message("Android could not keep the timer running while you edit.");
            return;
        }
        editingOtherRoutine = true;
        handler.removeCallbacks(tick);
        RoutinePlaybackService.setActivityVisible(false);
        editor(routine);
    }

    private void returnFromOtherEditor() {
        editingOtherRoutine = false;
        RoutinePlaybackService.setActivityVisible(resumed);
        RoutineRun previous = run;
        run = RoutinePlaybackService.current();
        if (run != null) runner();
        else if (previous != null) showRunSummary(previous.name, previous.routineId, "Finished");
        else home();
    }

    private void openMainMenuDuringRun() {
        if (run == null || !RoutinePlaybackService.ensureStarted(this)) return;
        handler.removeCallbacks(tick);
        home();
    }

    private void updateRunBanner() {
        if (activeRunBanner == null) return;
        handler.removeCallbacks(refreshRunBanner);
        RoutineRun active = RoutinePlaybackService.current();
        ((View) activeRunBanner.getParent()).setVisibility(active == null ? View.GONE : View.VISIBLE);
        if (active == null) return;
        activeRunBanner.setText((active.paused ? "Routine paused" : "Routine in progress")
                + " · Return to timer\n" + active.name);
        if (resumed) handler.postDelayed(refreshRunBanner, 1000);
    }

    private void openActiveTimer() {
        if ("edit".equals(screen)) {
            confirmDiscardEditor();
            return;
        }
        run = RoutinePlaybackService.current();
        if (run == null) {
            updateRunBanner();
            return;
        }
        viewingRunUtility = false;
        RoutinePlaybackService.setActivityVisible(resumed);
        runner();
    }

    private void start(RoutineStore.Routine routine) {
        if (routine.tasks.isEmpty()) return;
        editingRun = false;
        editingOtherRoutine = false;
        viewingRunUtility = false;
        RoutinePlaybackService.setActivityVisible(resumed);
        run = new RoutineRun();
        audio.setVolume(run.volume);
        run.name = routine.name;
        run.routineId = routine.id;
        run.tasks.addAll(routine.tasks);
        run.linkInOrder();
        run.deadline = SystemClock.elapsedRealtime() + currentTask().durationMs;
        checkpoint("Started", null, System.currentTimeMillis(), false);
        RoutinePlaybackService.publish(run);
        if (resumed) startBackgroundPlayback();
        runner();
    }

    private void handleWatchRequest(String node, byte[] data) {
        if (!resumed || editingOtherRoutine || viewingRunUtility
                || (!"run".equals(screen) && RoutinePlaybackService.current() != null)) return;
        try {
            JSONObject request = WatchLink.request(data);
            String command = request.optString("command");
            if ("start".equals(command) && RoutinePlaybackService.current() == null && ("home".equals(screen) || "summary".equals(screen))) {
                RoutineStore.Routine routine = store.find(request.optLong("routineId"));
                if (routine != null) start(routine);
            } else if ("run".equals(screen) && WatchLink.matches(run, request)) {
                switch (command) {
                    case "back": previousTask(); break;
                    case "next": advanceManually("Skipped"); break;
                    case "pause": togglePause(); break;
                    default: break;
                }
            }
            WatchLink.sendState(watchMessages, node, request, run, store);
        } catch (JSONException ignored) {
            // Ignore malformed messages from an older prototype.
        }
    }

    private void startBackgroundPlayback() {
        if (!RoutinePlaybackService.ensureStarted(this) && !backgroundPlaybackWarning) {
            backgroundPlaybackWarning = true;
            message("Android did not start background playback. Keep LifeCheck open for audio.");
        }
    }

    private RoutineStore.Task currentTask() {
        return run.currentTask();
    }

    private void runner() {
        visibleTask = run.index;
        int background = currentTask().color;
        int foreground = readableText(background);
        frame("run", background);
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(20), dp(8), dp(20), dp(4));
        root.addView(controls, 0, new LinearLayout.LayoutParams(-1, -2));
        addVolumeSlider(controls, foreground);

        LinearLayout playback = row(controls);
        Button previous = button(playback, "Back", this::previousTask);
        previous.setEnabled(run.index > 0);
        pauseButton = button(playback, run.paused ? "Resume" : "Pause ||", this::togglePause);
        button(playback, "Next", () -> advanceManually("Skipped"));

        text(page, run.name, 22, foreground, true);
        text(page, "Task " + (run.index + 1) + " of " + run.tasks.size(), 18, foreground, false);
        TextView task = text(page, currentTask().name, 43, foreground, true);
        task.setGravity(Gravity.CENTER);
        task.setPadding(0, dp(34), 0, dp(8));
        countdown = text(page, "", 76, foreground, true);
        countdown.setGravity(Gravity.CENTER);
        countdown.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        String next = run.index + 1 < run.tasks.size()
                ? "Next: " + run.tasks.get(run.index + 1).name : "Last task";
        TextView upcoming = text(page, next, 20, foreground, false);
        upcoming.setGravity(Gravity.CENTER);
        if (run.index + 2 < run.tasks.size()) {
            TextView after = text(page, "After: " + run.tasks.get(run.index + 2).name, 17, foreground, false);
            after.setGravity(Gravity.CENTER);
            after.setPadding(0, dp(2), 0, dp(18));
        } else upcoming.setPadding(0, 0, 0, dp(18));
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(dp(20), dp(4), dp(20), dp(16));
        root.addView(footer, new LinearLayout.LayoutParams(-1, -2));
        button(footer, "TX.75", () -> changeTaskTime(75, "TX.75"));
        Button more = button(footer, "⋯", () -> {});
        more.setLayoutParams(new LinearLayout.LayoutParams(dp(64), dp(48)));
        more.setContentDescription("Routine timer options");
        more.setOnClickListener(view -> timerMenu());
        button(footer, "TX2", () -> changeTaskTime(200, "TX2"));
        updateCountdown();
    }

    private static final class TimerOption {
        final String label;
        final Runnable action;
        final boolean requiresSameTask;

        TimerOption(String label, Runnable action, boolean requiresSameTask) {
            this.label = label;
            this.action = action;
            this.requiresSameTask = requiresSameTask;
        }
    }

    private void timerMenu() {
        RoutineRun expected = run;
        if (expected == null) return;
        int task = expected.index;
        TimerOption[] options = {
                new TimerOption("Add next task", this::addNextTask, true),
                new TimerOption("Add note", this::addRunNote, true),
                new TimerOption("Delete task", this::deleteRunningTask, true),
                new TimerOption("Edit color", this::editRunningColor, true),
                new TimerOption("Edit Other Routine", this::editOtherRoutine, false),
                new TimerOption("Edit routine", this::editRunningRoutine, false),
                new TimerOption("Edit task name", this::renameRunningTask, true),
                new TimerOption("End routine", this::confirmStop, false),
                new TimerOption("Go to task", this::pickRunningTask, false),
                new TimerOption("Main Menu", this::openMainMenuDuringRun, false),
                new TimerOption("Move <<", () -> moveRunningTask(-1), true),
                new TimerOption("Move >>", () -> moveRunningTask(1), true),
                new TimerOption("Move __ <<", () -> moveTaskByCount(-1), true),
                new TimerOption("Move __ >>", () -> moveTaskByCount(1), true),
                new TimerOption("R7", this::createR7Task, false),
                new TimerOption("R7-This Routine", () -> createR7Task(true), false),
                new TimerOption("Refactor", this::refactorTasks, false),
                new TimerOption("Reminders & Affirmations", this::viewRunReminders, false),
                new TimerOption("Half-Rep", this::halfRep, true),
                new TimerOption("Settings", this::playbackSettings, false),
                new TimerOption("Split Task", this::splitRunningTask, true),
                new TimerOption("View Notes", this::viewRunNotes, false)
        };
        java.util.Arrays.sort(options, (first, second) -> first.label.compareToIgnoreCase(second.label));
        String[] labels = new String[options.length];
        for (int i = 0; i < options.length; i++) labels[i] = options[i].label;
        new AlertDialog.Builder(this).setTitle("Routine controls").setItems(labels, (dialog, which) -> {
            if (run != expected) return;
            TimerOption option = options[which];
            if (run.index != task && option.requiresSameTask) {
                message("The active task changed. Open the menu again for the new task.");
                return;
            }
            option.action.run();
        }).setNegativeButton("Cancel", null).show();
    }

    private void playbackSettings() {
        LinearLayout options = new LinearLayout(this);
        options.setOrientation(LinearLayout.VERTICAL);
        options.setPadding(dp(20), dp(8), dp(20), dp(8));
        playbackSwitch(options, "Speak task names", "voice");
        playbackSwitch(options, "Countdown beeps and finish chime", "beeps");
        playbackSwitch(options, "Lower other audio while speaking", "duck");
        if (!getSystemService(android.app.NotificationManager.class).areNotificationsEnabled()) {
            button(options, "Enable task notifications", this::enableNotifications);
        }
        new AlertDialog.Builder(this).setTitle("Settings").setView(options)
                .setPositiveButton("Done", null).show();
    }

    private void playbackSwitch(LinearLayout options, String label, String key) {
        android.widget.Switch control = new android.widget.Switch(this);
        control.setText(label);
        control.setMinHeight(dp(52));
        control.setChecked(audio.enabled(key));
        control.setOnCheckedChangeListener((view, checked) -> audio.setEnabled(key, checked));
        options.addView(control, new LinearLayout.LayoutParams(-1, -2));
    }

    private interface TaskPick {
        void select(int index);
    }

    private void pickTask(List<String> names, String initialQuery, boolean requireGo, TaskPick picked, Runnable cancelled) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), 0, dp(16), dp(4));
        EditText query = field(content, "Find Task", initialQuery, false);
        android.widget.ListView list = new android.widget.ListView(this);
        content.addView(list, new LinearLayout.LayoutParams(-1, dp(320)));
        List<Integer> matches = new ArrayList<>();
        int[] selected = {-1};
        int[] destination = {-1};
        android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(
                this, requireGo ? android.R.layout.simple_list_item_single_choice : android.R.layout.simple_list_item_1,
                new ArrayList<>());
        list.setAdapter(adapter);
        Runnable filter = () -> {
            matches.clear();
            selected[0] = -1;
            list.clearChoices();
            adapter.setNotifyOnChange(false);
            adapter.clear();
            String normalized = TaskSearch.normalize(query.getText().toString());
            String[] words = normalized.isEmpty() ? new String[0] : normalized.split(" ");
            for (int i = 0; i < names.size(); i++) {
                if (TaskSearch.matches(names.get(i), words)) {
                    matches.add(i);
                    adapter.add((i + 1) + ".  " + names.get(i));
                }
            }
            adapter.notifyDataSetChanged();
        };
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { filter.run(); }
            @Override public void afterTextChanged(Editable value) {}
        });
        filter.run();
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle("Go to task")
                .setView(content).setNegativeButton("Cancel", null);
        if (requireGo) {
            list.setChoiceMode(android.widget.ListView.CHOICE_MODE_SINGLE);
            builder.setPositiveButton("Go to", null);
        }
        AlertDialog dialog = builder.create();
        if (requireGo) dialog.setOnShowListener(ignored ->
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                    if (selected[0] < 0) {
                        message("Select a task first.");
                        return;
                    }
                    destination[0] = selected[0];
                    dialog.dismiss();
                }));
        list.setOnItemClickListener((parent, view, position, id) -> {
            int index = matches.get(position);
            if (requireGo) selected[0] = index;
            else {
                destination[0] = index;
                dialog.dismiss();
            }
        });
        dialog.setOnDismissListener(ignored -> {
            if (destination[0] >= 0) picked.select(destination[0]);
            else if (cancelled != null) cancelled.run();
        });
        dialog.show();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }

    private void pickEditorTask() {
        getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(taskSearch.getWindowToken(), 0);
        page.requestFocus();
        List<String> names = new ArrayList<>();
        for (int i = 0; i < taskRows.getChildCount(); i++) {
            EditorTaskCard item = (EditorTaskCard) taskRows.getChildAt(i);
            names.add(item.nameValue());
        }
        pickTask(names, taskSearch.getText().toString(), false, index -> {
            taskSearch.setText("");
            page.requestFocus();
            revealEditorTask(taskRows.getChildAt(index));
        }, null);
    }

    private void revealEditorTask(android.view.View item) {
        ScrollView targetScroll = scroll;
        LinearLayout targetRows = taskRows;
        targetScroll.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                if (scroll != targetScroll || item.getParent() != targetRows) {
                    targetScroll.getViewTreeObserver().removeOnPreDrawListener(this);
                    return true;
                }
                if (!targetScroll.hasWindowFocus() || item.getHeight() == 0) return true;
                targetScroll.getViewTreeObserver().removeOnPreDrawListener(this);
                android.graphics.Rect bounds = new android.graphics.Rect(0, 0, item.getWidth(), item.getHeight());
                targetScroll.offsetDescendantRectToMyCoords(item, bounds);
                targetScroll.scrollTo(0, bounds.top);
                return true;
            }
        });
        targetScroll.requestLayout();
        targetScroll.invalidate();
    }

    private void pickRunningTask() {
        if (run == null || !stillCurrent(run, run.index)) return;
        RoutineRun expected = run;
        boolean paused = expected.paused;
        expected.remaining = Math.max(1, timeLeft());
        expected.paused = true;
        checkpoint(null, null, System.currentTimeMillis(), false);
        runner();
        List<String> names = new ArrayList<>();
        for (RoutineStore.Task task : expected.tasks) names.add(task.name);
        pickTask(names, "", true, index -> finishTaskPicker(expected, paused, index),
                () -> finishTaskPicker(expected, paused, -1));
    }

    private void finishTaskPicker(RoutineRun expected, boolean paused, int index) {
        if (run != expected) return;
        run.paused = paused;
        if (index >= 0 && index < run.tasks.size() && index != run.index) {
            jumpToTask(index, "Jumped to task");
        } else {
            run.deadline = SystemClock.elapsedRealtime() + run.remaining;
            checkpoint(null, null, System.currentTimeMillis(), false);
            runner();
        }
    }

    private void refactorTasks() {
        if (run == null || !stillCurrent(run, run.index)) return;
        if (run.tasks.size() < 2) {
            message("There are no other tasks to move.");
            return;
        }
        RoutineRun owner = run;
        boolean wasPaused = owner.paused;
        owner.remaining = Math.max(1, timeLeft());
        owner.paused = true;
        checkpoint(null, null, System.currentTimeMillis(), false);
        runner();

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(4), dp(16), dp(8));
        EditText query = field(content, "Find tasks", "", false);
        ScrollView results = new ScrollView(this);
        content.addView(results, new LinearLayout.LayoutParams(-1, dp(290)));
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        results.addView(rows);
        List<android.widget.CheckBox> boxes = new ArrayList<>();
        List<RoutineStore.Task> tasks = new ArrayList<>();
        for (int i = 0; i < owner.tasks.size(); i++) {
            if (i == owner.index) continue;
            RoutineStore.Task task = owner.tasks.get(i);
            android.widget.CheckBox box = new android.widget.CheckBox(this);
            box.setText((i + 1) + ". " + task.name);
            box.setTextColor(ink);
            box.setMinHeight(dp(44));
            rows.addView(box);
            boxes.add(box);
            tasks.add(task);
        }
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void afterTextChanged(Editable text) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                String normalized = TaskSearch.normalize(text.toString());
                String[] words = normalized.isEmpty() ? new String[0] : normalized.split(" ");
                for (int i = 0; i < boxes.size(); i++) {
                    boolean matches = words.length == 0 || TaskSearch.matches(tasks.get(i).name, words);
                    boxes.get(i).setVisibility(matches ? android.view.View.VISIBLE : android.view.View.GONE);
                }
            }
        });

        boolean[] applied = {false};
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Refactor")
                .setMessage("Move selected tasks ahead of the current task in this run.")
                .setView(content).setNegativeButton("Cancel", null).setPositiveButton("Refactor", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            java.util.Set<RoutineStore.Task> selected = new java.util.HashSet<>();
            for (int i = 0; i < boxes.size(); i++) if (boxes.get(i).isChecked()) selected.add(tasks.get(i));
            if (selected.isEmpty()) {
                message("Select at least one task.");
                return;
            }
            if (run == owner && owner.refactor(selected, SystemClock.elapsedRealtime())) {
                applied[0] = true;
                owner.paused = wasPaused;
                audio.silence();
                checkpoint("Refactored current run", currentTask().name, System.currentTimeMillis(), false);
                runner();
            }
            dialog.dismiss();
        }));
        dialog.setOnDismissListener(ignored -> {
            if (!applied[0]) finishTaskPicker(owner, wasPaused, -1);
        });
        dialog.show();
    }

    private void jumpToTask(int index, String action) {
        audio.silence();
        run.index = index;
        run.announcedIndex = -1;
        run.remaining = currentTask().durationMs;
        run.deadline = SystemClock.elapsedRealtime() + run.remaining;
        checkpoint(action, currentTask().name, System.currentTimeMillis(), false);
        runner();
    }

    private void addVolumeSlider(LinearLayout parent, int foreground) {
        TextView label = text(parent, "Voice and beeps volume  " + audio.volume() + "%", 16, foreground, true);
        runVolumeLabel = label;
        android.widget.SeekBar volume = new android.widget.SeekBar(this);
        runVolume = volume;
        volume.setContentDescription("Voice and beeps volume");
        volume.setMax(100);
        volume.setProgress(audio.volume());
        volume.setProgressTintList(ColorStateList.valueOf(foreground));
        volume.setThumbTintList(ColorStateList.valueOf(foreground));
        parent.addView(volume, new LinearLayout.LayoutParams(-1, dp(44)));
        volume.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar bar, int value, boolean fromUser) {
                if (!fromUser || run == null) return;
                run.volume = value;
                audio.setVolume(value);
                label.setText("Voice and beeps volume  " + value + "%");
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar bar) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar bar) {
                if (run != null) checkpoint(null, null, System.currentTimeMillis(), false);
            }
        });
    }

    private long timeLeft() {
        return run.timeLeft(SystemClock.elapsedRealtime());
    }

    private void updateCountdown() {
        handler.removeCallbacks(tick);
        if (run == null || !"run".equals(screen)) return;
        int prior = run.index;
        settle();
        if (run == null) return;
        if (run.index != prior) {
            runner();
            return;
        }
        pauseButton.setText(run.paused ? "Resume" : "Pause ||");
        long remaining = timeLeft();
        long seconds = (remaining + 999) / 1000;
        countdown.setTextSize(seconds >= 3600 ? 52 : 76);
        countdown.setText(seconds >= 3600 ? formatTime(seconds)
                : String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60));
        if (resumed) {
            run.cue(audio, SystemClock.elapsedRealtime());
            if (runVolume.getProgress() != audio.volume()) {
                runVolume.setProgress(audio.volume());
                runVolumeLabel.setText("Voice and beeps volume  " + audio.volume() + "%");
            }
            if (!run.paused) handler.postDelayed(tick, Math.max(1, (remaining - 1) % 100 + 1));
        }
    }

    private static String formatTime(long seconds) {
        if (seconds >= 3600) {
            return String.format(Locale.US, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
        }
        return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60);
    }

    private void settle() {
        long now = SystemClock.elapsedRealtime();
        while (run != null && !run.paused && run.deadline <= now) {
            long due = run.deadline;
            if (resumed) run.zeroCue(audio, now, due);
            advance("Timer finished", due, System.currentTimeMillis() - (now - due));
        }
    }

    private boolean stillCurrent(RoutineRun expected, int index) {
        settle();
        if (run == expected && run.index == index) return true;
        if (run != null) runner();
        return false;
    }

    private void previousTask() {
        if (run == null || !stillCurrent(run, run.index) || run.index == 0) return;
        audio.silence();
        run.index--;
        run.remaining = currentTask().durationMs;
        long now = System.currentTimeMillis();
        run.deadline = SystemClock.elapsedRealtime() + run.remaining;
        checkpoint("Returned to previous task", currentTask().name, now, false);
        runner();
    }

    private void advanceManually(String action) {
        if (!stillCurrent(run, run.index)) return;
        audio.silence();
        advance(action, SystemClock.elapsedRealtime(), System.currentTimeMillis());
        if (run != null) runner();
    }

    private void advance(String action, long startNextAt, long eventTime) {
        String finishedTask = run.advance(startNextAt);
        if (run.index >= run.tasks.size()) {
            // Persist the completed task and final run event in one database transaction.
            finish(action, finishedTask, eventTime, "Finished");
            return;
        }
        checkpoint(action, finishedTask, eventTime, false);
    }

    private void finish(String action, String task, long time, String result) {
        run.finish(this, store, action, task, time, result);
        warnLargeRoutine(run.tasks.size());
        if ("Finished".equals(result)) audio.routineComplete(time);
        String name = run.name;
        long routineId = run.routineId;
        run = null;
        RoutinePlaybackService.publish(null);
        showRunSummary(name, routineId, result);
    }

    private void showRunSummary(String name, long routineId, String result) {
        frame("summary", paper);
        text(page, result.equals("Finished") ? "Routine complete" : "Routine ended", 32, ink, true);
        text(page, name, 19, muted, false);
        button(page, "Back to routines", this::home);
        if (routineId != 0) button(page, "Level Up", () -> {
            RoutineStore.Routine routine = store.find(routineId);
            if (routine != null) confirmLevelUp(routine, () -> showRunSummary(name, routineId, result));
        });
        button(page, "History", this::history);
    }

    private void togglePause() {
        if (!stillCurrent(run, run.index)) return;
        if (run.paused) {
            run.deadline = SystemClock.elapsedRealtime() + run.remaining;
            run.paused = false;
        } else {
            run.remaining = Math.max(1, timeLeft());
            run.paused = true;
        }
        checkpoint(run.paused ? "Paused" : "Resumed", currentTask().name, System.currentTimeMillis(), false);
        pauseButton.setText(run.paused ? "Resume" : "Pause ||");
        updateCountdown();
    }

    private void setRemaining(long milliseconds) {
        if (run.paused) run.remaining = milliseconds;
        else run.deadline = SystemClock.elapsedRealtime() + milliseconds;
    }

    private void halfRep() {
        if (run == null || !stillCurrent(run, run.index)) return;
        RoutineStore.Task task = currentTask();
        String reduced = TaskTiming.halfReps(task.name);
        if (reduced.equals(task.name)) {
            message("No rep counts to halve, such as _12_.");
            return;
        }
        saveRunningTaskName(run, task, reduced);
    }

    private void renameRunningTask() {
        if (run == null || !stillCurrent(run, run.index)) return;
        RoutineRun owner = run;
        RoutineStore.Task original = currentTask();
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(20), dp(6), dp(20), 0);
        EditText name = field(fields, "Task name", original.name, false);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Edit task name").setView(fields)
                .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String label = name.getText().toString().trim();
            if (label.isEmpty()) {
                name.setError("Enter a task name");
                return;
            }
            settle();
            saveRunningTaskName(owner, original, label);
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void saveRunningTaskName(RoutineRun owner, RoutineStore.Task original, String label) {
        int index = run == owner ? owner.tasks.indexOf(original) : -1;
        RoutineStore.Routine saved = owner.routineId == 0 ? null : store.find(owner.routineId);
        Integer position = owner.savedPositions.get(original);
        if (saved != null && position != null && position < saved.tasks.size()) {
            saved.tasks.set(position, saved.tasks.get(position).withName(label));
        } else saved = null;
        if (index >= 0) {
            RoutineStore.Task changed = original.withName(label);
            owner.tasks.set(index, changed);
            owner.savedPositions.remove(original);
            if (position != null) owner.savedPositions.put(changed, position);
            saveRunChanges(saved, "Renamed task", label);
            runner();
        } else if (saved != null) saveRoutine(saved);
    }

    private void deleteRunningTask() {
        if (run == null || !stillCurrent(run, run.index)) return;
        RoutineRun owner = run;
        RoutineStore.Task original = currentTask();
        if (owner.tasks.size() <= 1) {
            message("Keep at least one task in the routine.");
            return;
        }
        new AlertDialog.Builder(this).setTitle("Delete " + original.name + "?")
                .setMessage("Remove this task from the run and saved routine.")
                .setNegativeButton("Cancel", null).setPositiveButton("Delete", (dialog, which) -> {
                    settle();
                    if (run != owner) return;
                    int index = owner.tasks.indexOf(original);
                    if (index < 0) return;
                    RoutineStore.Routine saved = owner.routineId == 0 ? null : store.find(owner.routineId);
                    Integer position = owner.savedPositions.remove(original);
                    if (saved != null && position != null && position < saved.tasks.size()) {
                        saved.tasks.remove((int) position);
                        for (java.util.Map.Entry<RoutineStore.Task, Integer> entry : owner.savedPositions.entrySet()) {
                            if (entry.getValue() > position) entry.setValue(entry.getValue() - 1);
                        }
                    } else saved = null;
                    owner.tasks.remove(index);
                    if (index == owner.index && index == owner.tasks.size()) {
                        android.database.sqlite.SQLiteDatabase db = store.getWritableDatabase();
                        db.beginTransaction();
                        try {
                            if (saved != null) saveRoutine(saved);
                            audio.silence();
                            finish("Deleted task", original.name, System.currentTimeMillis(), "Finished");
                            db.setTransactionSuccessful();
                        } finally {
                            db.endTransaction();
                        }
                        return;
                    }
                    if (index < owner.index) {
                        owner.index--;
                        owner.announcedIndex = owner.index;
                    } else if (index == owner.index) {
                        audio.silence();
                        owner.announcedIndex = -1;
                        owner.remaining = currentTask().durationMs;
                        owner.deadline = SystemClock.elapsedRealtime() + owner.remaining;
                    }
                    saveRunChanges(saved, "Deleted task", original.name);
                    runner();
                }).show();
    }

    private void editRunningColor() {
        if (run == null || !stillCurrent(run, run.index)) return;
        RoutineRun owner = run;
        RoutineStore.Task selected = currentTask();
        chooseColor(selected.color, color -> {
            if (color == selected.color) return;
            settle();
            Integer position = owner.savedPositions.get(selected);
            RoutineStore.Routine saved = owner.routineId == 0 ? null : store.find(owner.routineId);
            if (saved != null && position != null && position < saved.tasks.size()) {
                saved.tasks.set(position, saved.tasks.get(position).withColor(color));
            } else {
                saved = null;
            }
            int index = run == owner ? owner.tasks.indexOf(selected) : -1;
            if (index >= 0) {
                RoutineStore.Task changed = selected.withColor(color);
                owner.tasks.set(index, changed);
                if (position != null) {
                    owner.savedPositions.remove(selected);
                    owner.savedPositions.put(changed, position);
                }
                saveRunChanges(saved, "Changed task color", selected.name);
                runner();
            } else if (saved != null) {
                saveRoutine(saved);
            }
            if (saved != null) message("Task color saved.");
            else if (index >= 0) message("Task color updated for this run.");
        });
    }

    private void changeTaskTime(int percent, String label) {
        if (run == null || !stillCurrent(run, run.index)) return;
        RoutineStore.Task active = currentTask();
        Integer position = run.savedPositions.remove(active);
        RoutineStore.Routine saved = run.routineId == 0 ? null : store.find(run.routineId);
        RoutineStore.Task updated = active.withDuration(TaskTiming.scale(active.durationMs, percent), 0);
        run.tasks.set(run.index, updated);
        if (position != null) run.savedPositions.put(updated, position);
        if (saved != null && position != null && position < saved.tasks.size()) {
            RoutineStore.Task task = saved.tasks.get(position);
            saved.tasks.set(position, task.withDuration(TaskTiming.scale(task.durationMs, percent), 0));
        } else {
            saved = null;
        }
        setRemaining(TaskTiming.scale(timeLeft(), percent));
        run.lastBeep = 4;
        saveRunChanges(saved, saved == null ? label + " for this run" : label + " saved", active.name);
        updateCountdown();
        if (saved == null) message(label + " applied to this run. Start a new run to save future changes.");
    }



    private void addRunNote() {
        if (run == null || !stillCurrent(run, run.index)) return;
        addNote(run.name, currentTask().name);
    }

    private void addNote(String routine, String task) {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(20), dp(8), dp(20), dp(8));
        text(fields, routine + " · " + task, 16, muted, false);
        EditText note = field(fields, "Write a note", "", false);
        note.setSingleLine(false);
        note.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        note.setMinLines(3);
        note.setMaxLines(6);
        note.setGravity(Gravity.TOP);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Add note")
                .setView(fields).setNegativeButton("Cancel", null).setPositiveButton("Save note", null).create();
        dialog.setOnShowListener(ignored -> {
            note.requestFocus();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                String body = note.getText().toString().trim();
                if (body.isEmpty()) {
                    note.setError("Enter a note");
                    return;
                }
                store.addNote(System.currentTimeMillis(), routine, task, body);
                dialog.dismiss();
                if ("notes".equals(screen)) notesScreen();
                message("Note saved.");
            });
            note.post(() -> getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .showSoftInput(note, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT));
        });
        dialog.show();
    }

    private void viewRunReminders() {
        if (!openRunUtility()) return;
        lifeCheckRemindersScreen();
    }

    private void viewRunNotes() {
        if (!openRunUtility()) return;
        notesScreen();
    }

    private boolean openRunUtility() {
        if (run == null || !RoutinePlaybackService.ensureStarted(this)) return false;
        viewingRunUtility = true;
        handler.removeCallbacks(tick);
        RoutinePlaybackService.setActivityVisible(false);
        return true;
    }

    private void returnFromRunUtility() {
        viewingRunUtility = false;
        RoutinePlaybackService.setActivityVisible(resumed);
        RoutineRun previous = run;
        run = RoutinePlaybackService.current();
        if (run != null) runner();
        else if (previous != null) showRunSummary(previous.name, previous.routineId, "Finished");
        else home();
    }

    private void notesScreen() {
        frame("notes", paper);
        text(page, "Notes", 30, ink, true);
        button(page, "Add note", () -> addNote("General", "Note"));
        if (viewingRunUtility) button(page, "Back to timer", this::returnFromRunUtility);
        else button(page, "Back to routines", this::home);
        List<android.widget.CheckBox> all = new ArrayList<>();
        LinearLayout controls = row(page);
        button(controls, "Select all", () -> selectNotes(all));
        button(controls, "Delete selected", () -> {
            List<Long> selected = new ArrayList<>();
            for (android.widget.CheckBox check : all) if (check.isChecked()) selected.add((long) check.getTag());
            confirmDeleteNotes(selected);
        });
        DateFormat format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        try (Cursor notes = store.notes()) {
            if (notes.getCount() == 0) {
                controls.setVisibility(android.view.View.GONE);
                text(page, "Notes you add appear here.", 16, muted, false);
            }
            String currentSection = null;
            List<android.widget.CheckBox> section = null;
            while (notes.moveToNext()) {
                long id = notes.getLong(0);
                String routine = notes.getString(2);
                if (!routine.equals(currentSection)) {
                    currentSection = routine;
                    section = new ArrayList<>();
                    text(page, routine, 22, ink, true);
                    List<android.widget.CheckBox> sectionChecks = section;
                    button(page, "Select section", () -> selectNotes(sectionChecks));
                }
                LinearLayout card = card();
                android.widget.CheckBox check = new android.widget.CheckBox(this);
                check.setText(notes.getString(3));
                check.setTextColor(ink);
                check.setTag(id);
                card.addView(check);
                all.add(check);
                section.add(check);
                text(card, format.format(new Date(notes.getLong(1))), 14, muted, false);
                text(card, notes.getString(4), 18, ink, false).setTextIsSelectable(true);
                button(card, "Delete note", () -> confirmDeleteNotes(java.util.Collections.singletonList(id)));
            }
        }
    }

    private void selectNotes(List<android.widget.CheckBox> notes) {
        boolean allChecked = true;
        for (android.widget.CheckBox note : notes) allChecked &= note.isChecked();
        for (android.widget.CheckBox note : notes) note.setChecked(!allChecked);
    }

    private void confirmDeleteNotes(List<Long> ids) {
        if (ids.isEmpty()) {
            message("Select notes to delete.");
            return;
        }
        new AlertDialog.Builder(this).setTitle(ids.size() == 1 ? "Delete this note?" : "Delete " + ids.size() + " notes?")
                .setNegativeButton("Cancel", null).setPositiveButton("Delete", (dialog, which) -> {
                    store.deleteNotes(ids);
                    notesScreen();
                }).show();
    }

    private void moveTaskByCount(int direction) {
        if (run == null || !stillCurrent(run, run.index)) return;
        RoutineRun owner = run;
        RoutineStore.Task task = currentTask();
        int max = direction < 0 ? run.index : run.tasks.size() - 1 - run.index;
        if (max == 0) {
            message("No tasks in that direction.");
            return;
        }
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(20), dp(6), dp(20), 0);
        EditText count = field(fields, "Number of tasks", "1", true);
        count.setInputType(InputType.TYPE_CLASS_NUMBER);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(direction < 0 ? "Move __ <<" : "Move __ >>")
                .setView(fields).setNegativeButton("Cancel", null).setPositiveButton("Move", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int amount;
            try { amount = Integer.parseInt(count.getText().toString().trim()); }
            catch (NumberFormatException invalid) { amount = 0; }
            if (amount < 1 || amount > max) {
                count.setError("Enter 1 to " + max);
                return;
            }
            settle();
            if (run == owner && currentTask() == task) moveRunningTask(direction * amount);
            else message("The active task changed.");
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void moveRunningTask(int direction) {
        if (run == null || !stillCurrent(run, run.index)) return;
        RoutineStore.Task moving = currentTask();
        if (!run.moveActiveTask(direction, SystemClock.elapsedRealtime())) return;
        if (direction > 0) audio.silence();
        checkpoint(direction < 0 ? "Moved task back" : "Deferred task", moving.name,
                System.currentTimeMillis(), false);
        runner();
    }

    private void splitRunningTask() {
        if (run == null || !stillCurrent(run, run.index)) return;
        RoutineRun owner = run;
        RoutineStore.Task original = currentTask();
        Integer position = owner.savedPositions.get(original);
        RoutineStore.Routine stored = owner.routineId == 0 ? null : store.find(owner.routineId);
        RoutineStore.Routine saved = stored != null && position != null && position < stored.tasks.size()
                ? stored : null;

        boolean wasPaused = owner.paused;
        long remaining = Math.max(1, timeLeft());
        owner.remaining = remaining;
        owner.paused = true;
        audio.silence();
        checkpoint(null, null, System.currentTimeMillis(), false);
        runner();
        int initial = saved == null ? Math.max(TaskTiming.MIN, original.durationMs)
                : saved.tasks.get(position).durationMs;
        RoutineStore.Task draft = original.withDuration(initial, 0);
        boolean[] applied = {false};
        splitTaskDialog(draft, (first, second) -> {
            if (run != owner || currentTask() != original) {
                message("This task is no longer active.");
                return true;
            }
            if (saved != null) {
                saved.tasks.set(position, first);
                saved.tasks.add(position + 1, second);
                owner.savedPositions.remove(original);
                for (java.util.Map.Entry<RoutineStore.Task, Integer> entry : owner.savedPositions.entrySet()) {
                    if (entry.getValue() > position) entry.setValue(entry.getValue() + 1);
                }
                owner.savedPositions.put(first, position);
                owner.savedPositions.put(second, position + 1);
            }
            owner.tasks.set(owner.index, first);
            owner.tasks.add(owner.index + 1, second);
            owner.remaining = Math.max(1, Math.min(TaskTiming.MAX, remaining + first.durationMs - initial));
            owner.paused = wasPaused;
            owner.deadline = SystemClock.elapsedRealtime() + owner.remaining;
            if (!first.name.equals(original.name)) owner.announcedIndex = -1;
            else if (first.durationMs != initial) owner.lastBeep = 4;
            saveRunChanges(saved, "Split task", original.name);
            applied[0] = true;
            runner();
            if (saved == null) message("Split applied to this run only.");
            return true;
        }, () -> {
            if (applied[0] || run != owner || currentTask() != original) return;
            owner.paused = wasPaused;
            owner.deadline = SystemClock.elapsedRealtime() + remaining;
            checkpoint(null, null, System.currentTimeMillis(), false);
            runner();
        });
    }

    private void createEditorR7Task() {
        createR7TaskDialog(true, draft -> {
            for (int i = 0; i < taskRows.getChildCount(); i++) {
                EditorTaskCard item = (EditorTaskCard) taskRows.getChildAt(i);
                if (item.nameValue().trim().equalsIgnoreCase(draft.name)) {
                    message("A task with this name already exists.");
                    return false;
                }
            }
            int position = random.nextInt(taskRows.getChildCount() + 1);
            addEditorTask(draft, position);
            taskSearch.setText("");
            filterTasks();
            message("Added at task " + (position + 1) + ". Save the routine to keep it.");
            return true;
        });
    }

    private void createR7Task() {
        createR7Task(false);
    }

    private void createR7Task(boolean currentOnly) {
        long targetId = currentOnly && run != null ? run.routineId : 0;
        if (currentOnly && targetId == 0) {
            message("Start a saved routine to use R7-This Routine.");
            return;
        }
        createR7TaskDialog(currentOnly, draft -> insertR7Task(draft, targetId));
    }

    private void createR7TaskDialog(boolean currentOnly, java.util.function.Predicate<RoutineStore.Task> insert) {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(20), dp(8), dp(20), dp(8));
        EditText name = field(fields, "Task name", "", false);
        EditorClock duration = new EditorClock(90000);
        fields.addView(duration);
        Button color = colorButton(fields, randomColor());
        useAutoColor(name, color);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(currentOnly ? "R7-This Routine" : "R7")
                .setMessage(currentOnly ? "Insert at a random position in this routine."
                        : "Insert at a random position in a saved routine.")
                .setView(fields).setNegativeButton("Cancel", null).setPositiveButton("Insert", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            RoutineStore.Task draft = readEditorTask(name, duration, (int) color.getTag(), null);
            if (draft == null) return;
            String label = draft.name.startsWith("(adj) - ") ? draft.name : "(adj) - " + draft.name;
            if (insert.test(draft.withName(label))) dialog.dismiss();
        }));
        dialog.show();
    }

    private boolean insertR7Task(RoutineStore.Task task, long targetId) {
        run = RoutinePlaybackService.current();
        if (run != null && "run".equals(screen)) settle();
        List<RoutineStore.Routine> eligible = new ArrayList<>();
        for (RoutineStore.Routine routine : store.list()) {
            if (targetId != 0 && routine.id != targetId) continue;
            boolean duplicate = false;
            for (RoutineStore.Task saved : routine.tasks) {
                if (saved.name.trim().equalsIgnoreCase(task.name)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) eligible.add(routine);
        }
        if (eligible.isEmpty()) {
            message(targetId == 0 ? "No saved routine has room for a task with this name."
                    : "This routine is full or already contains that task name.");
            return false;
        }

        RoutineStore.Routine target = eligible.get(random.nextInt(eligible.size()));
        int position = random.nextInt(target.tasks.size() + 1);
        target.tasks.add(position, task);
        if (run != null && target.id == run.routineId) {
            run.insertSavedTask(position, task);
            saveRunChanges(target, "R7 task inserted", task.name);
            if ("home".equals(screen)) home();
            else if ("run".equals(screen)) runner();
        } else {
            saveRoutine(target);
            if ("home".equals(screen)) home();
            else if (run != null && "run".equals(screen)) runner();
        }
        message("Added to " + target.name + " at task " + (position + 1) + ".");
        return true;
    }

    private void addNextTask() {
        if (!stillCurrent(run, run.index)) return;
        RoutineRun expected = run;
        RoutineStore.Task openingTask = currentTask();
        LinearLayout fields = new LinearLayout(this);
        fields.setPadding(dp(20), 0, dp(20), 0);
        fields.setOrientation(LinearLayout.VERTICAL);
        EditText name = field(fields, "Task name", "", false);
        EditText seconds = field(fields, "Seconds", DEFAULT_SECONDS, true);
        Button color = colorButton(fields, randomColor());
        useAutoColor(name, color);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Add next task")
                .setView(fields).setNegativeButton("Cancel", null).setPositiveButton("Add", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(view -> {
                    RoutineStore.Task task = readTask(name, seconds, (int) color.getTag());
                    if (task == null) return;
                    settle();
                    boolean active = run == expected;
                    RoutineStore.Task anchor = active ? currentTask() : openingTask;
                    RoutineStore.Routine saved = store.find(expected.routineId);
                    Integer anchorPosition = expected.savedPositions.get(anchor);
                    if (saved != null && anchorPosition != null && anchorPosition < saved.tasks.size()) {
                        int position = anchorPosition + 1;
                        saved.tasks.add(position, task);
                        for (java.util.Map.Entry<RoutineStore.Task, Integer> entry : expected.savedPositions.entrySet()) {
                            if (entry.getValue() >= position) entry.setValue(entry.getValue() + 1);
                        }
                        expected.savedPositions.put(task, position);
                    } else {
                        saved = null;
                    }
                    dialog.dismiss();
                    if (active) {
                        run.tasks.add(run.index + 1, task);
                        saveRunChanges(saved, saved == null ? "Added for this run" : "Added and saved task", task.name);
                        runner();
                    } else if (saved != null) {
                        saveRoutine(saved);
                    }
                    if (saved != null) message("Task saved to " + saved.name + ".");
                    else message(active ? "Added to this run only. Start a new run to save future additions."
                            : "The run ended before the task could be added.");
                }));
        dialog.show();
    }

    private RoutineStore.Task savedTask(RoutineStore.Routine routine, RoutineStore.Task active) {
        return routine.tasks.get(run.savedPositions.get(active));
    }

    private void saveRoutine(RoutineStore.Routine routine) {
        store.save(routine);
        warnLargeRoutine(routine.tasks.size());
    }

    private void warnLargeRoutine(int count) {
        if (count > 300) Toast.makeText(this, count + " tasks. Splitting this routine is recommended.", Toast.LENGTH_LONG).show();
    }

    private void saveRunChanges(RoutineStore.Routine saved, String action, String task) {
        if (saved == null) {
            checkpoint(action, task, System.currentTimeMillis(), false);
            return;
        }
        android.database.sqlite.SQLiteDatabase db = store.getWritableDatabase();
        db.beginTransaction();
        try {
            saveRoutine(saved);
            checkpoint(action, task, System.currentTimeMillis(), false);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private void confirmStop() {
        RoutineRun expected = run;
        new AlertDialog.Builder(this).setTitle("End this routine?")
                .setNegativeButton("Keep going", null)
                .setPositiveButton("End", (dialog, which) -> {
                    settle();
                    if (run == expected && run != null) {
                        audio.silence();
                        finish(null, null, System.currentTimeMillis(), "Ended early");
                    }
                }).show();
    }

    private void checkpoint(String action, String task, long eventTime, boolean finished) {
        run.checkpoint(this, store, action, task, eventTime, finished);
    }

    private void restoreRun() {
        try {
            run = RoutineRun.restore(this, store.activeRun());
            if (run != null) {
                audio.setVolume(run.volume);
                if (run.routineId == 0) linkLegacyRun(run);
            }
        } catch (JSONException error) {
            store.checkpoint(null, null, 0, null, 0, null, null);
            message("The previous run could not be restored.");
        }
    }

    private void linkLegacyRun(RoutineRun restored) {
        long match = 0;
        for (RoutineStore.Routine routine : store.list()) {
            if (!routine.name.equals(restored.name) || routine.tasks.size() != restored.tasks.size()) continue;
            boolean same = true;
            for (int i = 0; i < routine.tasks.size(); i++) {
                RoutineStore.Task saved = routine.tasks.get(i);
                RoutineStore.Task active = restored.tasks.get(i);
                if (!saved.name.equals(active.name) || saved.durationMs != active.durationMs
                        || saved.color != active.color) {
                    same = false;
                    break;
                }
            }
            if (same) {
                if (match != 0) return;
                match = routine.id;
            }
        }
        if (match != 0) {
            restored.routineId = match;
            restored.linkInOrder();
        }
    }

    private void history() {
        history(true);
    }

    private void history(boolean levelUps) {
        frame("history", paper);
        text(page, levelUps ? "Level Up history" : "Run history", 30, ink, true);
        button(page, "Back to routines", this::home);
        button(page, levelUps ? "View all activity" : "View Level Ups", () -> history(!levelUps));
        DateFormat format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        try (Cursor rows = store.history(levelUps)) {
            if (rows.getCount() == 0) {
                text(page, levelUps ? "Level Ups you apply will appear here." : "Your routine activity will appear here.", 16, muted, false);
            }
            while (rows.moveToNext()) {
                LinearLayout card = card();
                String task = rows.getString(3);
                text(card, rows.getString(2) + (task == null ? "" : " · " + task), 16, ink, true);
                text(card, rows.getString(1) + " · " + format.format(new Date(rows.getLong(0))), 14, muted, false);
            }
        }
    }

    private void backupRoutines() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, "LifeCheck-routines.json");
        startActivityForResult(intent, BACKUP);
    }

    private void restoreRoutines() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, RESTORE);
    }

    private void importCsv() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, IMPORT);
    }

    private void exportCsv(RoutineStore.Routine routine) {
        exportRoutine = routine;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/csv");
        intent.putExtra(Intent.EXTRA_TITLE, routine.name.replaceAll("[^a-zA-Z0-9 _-]", "_") + ".csv");
        startActivityForResult(intent, EXPORT);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 21 && "reminders".equals(screen)) remindersScreen();
        if (request == 21 && "lifeReminders".equals(screen)) lifeCheckRemindersScreen();
        if (result != RESULT_OK || data == null || data.getData() == null) {
            if (request == EXPORT) exportRoutine = null;
            return;
        }
        Uri file = data.getData();
        try {
            if (request == IMPORT) {
                try (InputStreamReader reader = new InputStreamReader(
                        getContentResolver().openInputStream(file), StandardCharsets.UTF_8)) {
                    saveRoutine(RoutineCsv.read(reader, fileName(file)));
                }
                home();
                message("Routine imported.");
            } else if (request == EXPORT && exportRoutine != null) {
                try (OutputStreamWriter writer = new OutputStreamWriter(
                        getContentResolver().openOutputStream(file, "wt"), StandardCharsets.UTF_8)) {
                    RoutineCsv.write(writer, exportRoutine);
                }
                message("Routine exported.");
            } else if (request == BACKUP) {
                try (OutputStreamWriter writer = new OutputStreamWriter(
                        getContentResolver().openOutputStream(file, "wt"), StandardCharsets.UTF_8)) {
                    RoutineBackup.write(writer, store.list());
                }
                message("Routine backup saved.");
            } else if (request == RESTORE) {
                int added;
                try (InputStreamReader reader = new InputStreamReader(
                        getContentResolver().openInputStream(file), StandardCharsets.UTF_8)) {
                    added = store.restore(RoutineBackup.read(reader));
                }
                home();
                message(added == 0 ? "No new routines to restore." : "Routines restored: " + added);
            }
        } catch (IOException | SecurityException | NullPointerException error) {
            new AlertDialog.Builder(this).setTitle(request == BACKUP || request == RESTORE ? "Routine backup error" : "CSV file error")
                    .setMessage(error.getMessage()).setPositiveButton("OK", null).show();
        } finally {
            if (request == EXPORT) exportRoutine = null;
        }
    }

    private String fileName(Uri file) {
        try (Cursor cursor = getContentResolver().query(file,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
        }
        return "Imported routine";
    }

    private int randomColor() {
        return TASK_COLORS[random.nextInt(TASK_COLORS.length)];
    }

    private void loadColorRules() {
        String saved = getPreferences(MODE_PRIVATE).getString("colorRules", "[]");
        try {
            JSONArray rules = new JSONArray(saved);
            for (int i = 0; i < rules.length(); i++) {
                JSONArray rule = rules.getJSONArray(i);
                colorRules.put(rule.getString(0), rule.getInt(1));
            }
        } catch (JSONException invalid) {
            colorRules.clear();
        }
    }

    private void saveColorRules() {
        JSONArray rules = new JSONArray();
        for (java.util.Map.Entry<String, Integer> rule : colorRules.entrySet()) {
            rules.put(new JSONArray().put(rule.getKey()).put(rule.getValue()));
        }
        getPreferences(MODE_PRIVATE).edit().putString("colorRules", rules.toString()).apply();
    }

    private Integer ruleColor(String name) {
        if (colorRules.isEmpty()) return null;
        String task = TaskSearch.normalize(name);
        for (java.util.Map.Entry<String, Integer> rule : colorRules.entrySet()) {
            if (task.contains(rule.getKey())) return rule.getValue();
        }
        return null;
    }

    private void useAutoColor(EditText name, Button swatch) {
        if (colorRules.isEmpty()) return;
        int originalColor = (int) swatch.getTag();
        name.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                Integer color = ruleColor(value.toString());
                showColor(swatch, color == null ? originalColor : color);
            }
            @Override public void afterTextChanged(Editable value) {}
        });
    }

    private boolean applyRules(RoutineStore.Routine routine) {
        boolean changed = false;
        for (int i = 0; i < routine.tasks.size(); i++) {
            RoutineStore.Task task = routine.tasks.get(i);
            Integer color = ruleColor(task.name);
            if (color != null && color != task.color) {
                routine.tasks.set(i, task.withColor(color));
                changed = true;
            }
        }
        return changed;
    }

    private void autoColors() {
        frame("autoColors", paper);
        text(page, "Auto colors", 30, ink, true);
        text(page, "Match all or part of a task name. The first matching rule wins.", 16, muted, false);
        button(page, "Add color rule", () -> editColorRule(null));
        if (!colorRules.isEmpty()) {
            button(page, "Apply to saved routines", () -> new AlertDialog.Builder(this)
                    .setTitle("Apply auto colors?")
                    .setMessage("Matching tasks will use their rule’s color.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Apply", (dialog, which) -> {
                        for (RoutineStore.Routine routine : store.list()) {
                            if (applyRules(routine)) saveRoutine(routine);
                        }
                        message("Auto colors applied.");
                    }).show());
        }
        for (java.util.Map.Entry<String, Integer> rule : colorRules.entrySet()) {
            String word = rule.getKey();
            LinearLayout card = card();
            text(card, word, 20, ink, true);
            text(card, RoutineCsv.colorHex(rule.getValue()), 15, muted, false);
            LinearLayout actions = row(card);
            button(actions, "Edit", () -> editColorRule(word));
            button(actions, "Delete", () -> {
                colorRules.remove(word);
                saveColorRules();
                autoColors();
            });
        }
        button(page, "Back to routines", this::home);
    }

    private void editColorRule(String oldWord) {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(20), dp(8), dp(20), dp(8));
        EditText word = field(fields, "Task contains…", oldWord == null ? "" : oldWord, false);
        Button color = colorButton(fields, oldWord == null ? 0xff76531b : colorRules.get(oldWord));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Auto color rule")
                .setView(fields).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String match = TaskSearch.normalize(word.getText().toString());
            if (match.isEmpty()) {
                word.setError("Enter a word or phrase.");
                return;
            }
            if (!match.equals(oldWord) && colorRules.containsKey(match)) {
                word.setError("A rule already uses this phrase.");
                return;
            }
            if (oldWord != null && !oldWord.equals(match)) colorRules.remove(oldWord);
            colorRules.put(match, (int) color.getTag());
            saveColorRules();
            dialog.dismiss();
            autoColors();
        }));
        dialog.show();
    }

    private Button colorButton(LinearLayout parent, int color) {
        Button anchor = button(parent, "", () -> {});
        showColor(anchor, color);
        anchor.setOnClickListener(view -> chooseColor((int) anchor.getTag(), value -> showColor(anchor, value)));
        return anchor;
    }

    private void showColor(Button button, int color) {
        button.setTag(color);
        button.setText("Task color  " + RoutineCsv.colorHex(color));
        if (button.getParent() instanceof LinearLayout) {
            Object card = ((LinearLayout) button.getParent()).getTag();
            if (card instanceof EditorTaskCard) ((EditorTaskCard) card).setTaskColor(color);
        }
        button.setBackgroundTintList(ColorStateList.valueOf(color));
        button.setTextColor(readableText(color));
    }

    private static int readableText(int background) {
        double luminance = 0.2126 * linearChannel(Color.red(background))
                + 0.7152 * linearChannel(Color.green(background))
                + 0.0722 * linearChannel(Color.blue(background));
        return luminance > 0.179 ? Color.BLACK : Color.WHITE;
    }

    private static double linearChannel(int channel) {
        double value = channel / 255.0;
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    private interface ColorSelection {
        void accept(int color);
    }

    private void chooseColor(int selected, ColorSelection assign) {
        LinearLayout palette = new LinearLayout(this);
        palette.setOrientation(LinearLayout.VERTICAL);
        palette.setPadding(dp(12), dp(8), dp(12), dp(8));
        ScrollView shades = new ScrollView(this);
        shades.addView(palette);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Task color")
                .setView(shades).setNegativeButton("Cancel", null)
                .setNeutralButton("Random color", (ignored, which) -> {
                    int color;
                    do {
                        color = randomColor();
                    } while (color == selected);
                    assign.accept(color);
                }).create();
        text(palette, "Basic colors", 16, ink, true);
        String[] basicNames = {"Red", "Blue", "Green", "Yellow", "Purple", "Orange"};
        int[] basicColors = {0xffff0000, 0xff0000ff, 0xff008000, 0xffffff00, 0xff800080, 0xffffa500};
        LinearLayout basics = null;
        for (int i = 0; i < basicColors.length; i++) {
            if (i % 3 == 0) basics = row(palette);
            int color = basicColors[i];
            String name = basicNames[i];
            Button swatch = button(basics, color == selected ? name + " ✓" : name, () -> {
                assign.accept(color);
                dialog.dismiss();
            });
            swatch.setMinWidth(0);
            swatch.setMinimumWidth(0);
            swatch.setPadding(0, 0, 0, 0);
            swatch.setContentDescription(name + (color == selected ? ", selected" : ""));
            swatch.setBackgroundTintList(ColorStateList.valueOf(color));
            swatch.setTextColor(readableText(color));
        }
        text(palette, "More colors", 16, ink, true);
        LinearLayout swatches = null;
        for (int i = 0; i < TASK_COLORS.length; i++) {
            if (i % 6 == 0) swatches = row(palette);
            int color = TASK_COLORS[i];
            Button swatch = button(swatches, color == selected ? "✓" : "", () -> {
                assign.accept(color);
                dialog.dismiss();
            });
            swatch.setMinWidth(0);
            swatch.setMinimumWidth(0);
            swatch.setPadding(0, 0, 0, 0);
            swatch.setContentDescription(RoutineCsv.colorHex(color) + (color == selected ? ", selected" : ""));
            swatch.setBackgroundTintList(ColorStateList.valueOf(color));
            swatch.setTextColor(readableText(color));
        }
        dialog.show();
    }

    private void message(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}
