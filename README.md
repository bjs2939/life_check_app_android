# LifeCheck

LifeCheck is a personal Android routine timer. Create an ordered list of tasks with durations in seconds, then tap **Start**. The timer advances when each task expires. **Back** restarts the previous task in place. **Pause ||** pauses the timer, and **Next** moves on without marking the task complete.

- The active timer has **TX.75** and **TX2** on either side of **⋯**. They scale the current countdown and save the scaled task duration, within the 3-second and 24-hour limits.
- **Reduce all by 5%** on a routine card saves shorter durations for that routine. Reductions round up to the next tenth of a second and have a three-second minimum. **Undo last 5% reduction** restores the prior durations from the last reduction made in this version. New tasks start at 90 seconds.
- **Add next task** inserts a task immediately after the current one.
- Move controls change the order for the current run. Edits saved through the routine editor apply to future runs. Saved routines, current run state, and events live in an on-device SQLite database.
- **History** opens the most recent Level Ups, with a separate view for other routine activity.

The app keeps the screen awake while the timer is visible. The timer reads each task name using an installed offline English voice and beeps at 3, 2, 1 and 0, including with the screen locked. The voice and beeps slider temporarily lowers both cues and starts at 100% for each new routine and holds its selected level across tasks. The phone media volume sets the overall level. A feminine voice is preferred when the engine identifies one. An active routine uses an Android foreground service when you leave the app. Tap its notification to return to the timer.

## Install the debug build

Build the APK using the instructions below, then copy `LifeCheck.apk` to your phone’s **Internal storage → Download** folder over USB. On the phone, open **My Files → Downloads**, tap the APK, and choose **Install**. Open LifeCheck and tap **Try a sample routine**, then **Start**.

## Task editing and live moves

Tap a task name to expand its editing fields. Only one task is expanded at a time, and edits remain in the draft as you move between tasks.

Use a task’s **⋯** menu to insert above or below it, split it into two tasks, or hold its **═** handle to reorder it. Keep your finger near the top or bottom edge to scroll while dragging. The line marks the drop position. The routine’s **Increment reps** menu option increments numbers like `_9_` and `_012_` in task names.

In the editor, **+** and **Add task above/below** focus the new task name and open the keyboard. Use the right-side arrows or drag the scrollbar to navigate. Cancel and Android Back ask before discarding changes.

During a run, **Edit color** applies the task color immediately and saves it for future runs. A distinct chime plays when the routine finishes. **Split Task** in the timer menu pauses the countdown while you name and time two versions of the active task. Both start with the original duration and must have different names. Saving updates the current run and saved routine. **Add next task** saves the new task to the routine immediately. **Edit routine → Save and return to timer** applies your edits to the saved routine and current run.

During a run, **Move <<** swaps the active task with the previous task and follows the active timer. **Move >>** swaps it with the next task, starts that next task, and saves the deferred task’s full duration for when it comes up again.

## Editing, navigating, and notes

During playback, **Edit routine** opens the whole routine at the active task. **Edit Other Routine** lets you save changes to a different routine while the current timer and its audio continue. Select **Make New Routine** in that picker to create one during playback. The editor starts with Find Task collapsed. Expand the header and tap **Go to** to select a task, clear the filter, and scroll to it.

The timer menu offers **Go to task**, **Edit task name**, **Delete task**, and **Move __ << / Move __ >>** for moves of several positions. A forward move sends the active task later in the run and switches to the next task. A backward move follows the active task. The color picker has six basic colors and 48 additional shades. Editor cards are tinted to match the selected task color.

From **⋯ → Notes**, delete one note, select a routine section, or select all. Bulk deletion asks for confirmation. Voice playback targets a 12 dB boost where supported and requests temporary Android audio ducking while speaking.

## Routine days and reminders

Set **Routine days** in the editor. The home screen shows routines by their next assigned weekday, starting today. Routines without days come last. Routines due on the same day use their existing order. Set **Expected Start Time** to get a start notification on the chosen days, or daily with Any day. Tap the notification to start the routine.

Open **Reminders & Affirmations** from the home or active timer menu to create an independent reminder with five adjustable alerts. New reminders default to a randomly selected time. Set the default notification offsets or a fixed time in the R&A settings. Repeat daily, on weekdays, weekly, or monthly for 100 occurrences by default, with a configurable limit or unlimited recurrence. Use **Send test notification** to check the R&A channel and **Notification sound** to open its Android settings. Alerts stay in the notification tray when LifeCheck opens and can mirror to a paired Wear OS watch when its notification settings allow LifeCheck.

During playback, **Main Menu** keeps the timer running and provides a return banner. Starting another routine requires confirmation. Add notes from the timer, main menu, or Notes screen. **R7-This Routine** inserts at a random spot in the active routine or editor draft. Routines support more than 200 tasks, with a split recommendation over 300 tasks. The timer previews the next two tasks when available.

The timer menu has **Half-Rep** to round rep counts down to half their value, and **Refactor**. Select multiple tasks to move them directly ahead of the current task for this run. They keep their relative order. The interrupted task starts at its full configured duration when reached again.

LifeCheck posts a task-change banner when the timer advances while another app is open. Allow notifications and keep the **Routine task changes** category enabled for banners.

Use **Level Up** on a routine card menu or the run summary to reduce durations by 5% and increment rep counts in one save. Level Up history records the date and affected task counts. Routine cards sort by upcoming day and optional whole-number phase.

## Routine notifications and preferences

From the top-right **⋯** menu, choose **Routine notifications → Add reminder**. Pick a routine, time, and days. Weekdays are preselected. Enable LifeCheck notifications and allow exact alarms for precise timing. Tap **Start routine** on the notification to open its timer. Android sound and Do Not Disturb settings govern how the reminder sounds.

The same menu lets you switch theme, arrange routines by dragging, and set automatic task colors by keyword. New tasks start with a randomly selected color. An auto color rule can replace it as you type a matching task name. Use **Apply to saved routines** to recolor matching existing tasks.

## Back up routines and update

Tap **Back up routines**, save `LifeCheck-routines.json` to **Downloads**, and copy it to your PC over USB. To recover saved routines after a reinstall or on a new phone, copy the file back, tap **Restore routines**, and select it. Restore adds missing routines and skips exact matches. The file contains routine and task names, durations, and colors. Keep it somewhere private. Run history, notes, the active timer, reminders, and color rules are stored separately and are outside this backup.

Install a new APK over your existing LifeCheck app using **Update**. A compatible update keeps routines and history on the phone. Uninstalling or clearing app storage removes them. Keep a separate backup before uninstalling.

## Build routines on your laptop

Save a UTF-8 CSV with the task name in column A and duration in column B. Put the first task on row 1. Headers are optional. Put tasks in the order they should run. LifeCheck uses the filename as the routine name. The duration column accepts either whole seconds (95) or minutes:seconds (1:35 or 01:35). You can mix formats in one file. The total must be between 3 and 86,400 seconds. Decimal values such as 5.5 and 1:05.125 are accepted. For spreadsheet editing, format the column as text before typing values with a colon. For custom colors, use column C and enter values such as `#343F75`.

```csv
Get settled,90
Pick the first priority,1:35
```

`SampleRoutine.csv` shows the longer format with `routine,task,seconds,color`. Export from a routine’s **⋯** menu to get that format with your assigned colors. The same routine name must appear on each row when using the `routine` column. Older three-column files still import. Copy your CSV to the phone, tap **Import CSV**, and select it. Each import creates a separate routine.

## Rebuild the APK

Run `powershell -ExecutionPolicy Bypass -File .\Build-Debug.ps1` from the project directory. It uses Android Studio’s bundled JDK, Android SDK platform 34, and build-tools 35.0.0. The script signs the APK with the local Android debug keystore. Keep using the same key for updates so Android can install them over this build and keep your routines and history.

The project also includes Gradle configuration for opening the folder in Android Studio.

## Wear OS prototype

Install the updated phone APK and the separate `LifeCheck-Watch.apk` on the watch. Both builds must use the same signing key so Google Play services can connect them. On the phone, copy the watch APK to Downloads and use Wear Installer 2 → Custom APK after pairing it to the watch through Wireless debugging.

Open LifeCheck on the phone and watch. With the phone on the routine list, choose a saved routine on the watch to start it. The watch shows the active task, its color, and the countdown. Back, Pause/Resume, and Next control the phone run, including while an active run continues in the phone background. The watch vibrates during its visible countdown. Try sample works without a phone.

To rebuild both APKs, run `powershell -ExecutionPolicy Bypass -File .\Build-Debug.ps1 -IncludeWatch`. The first build may download Gradle and the Wear OS Data Layer dependency.
