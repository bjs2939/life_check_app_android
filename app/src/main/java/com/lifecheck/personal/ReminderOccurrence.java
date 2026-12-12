package com.lifecheck.personal;

import java.util.Calendar;

final class ReminderOccurrence {
    static final String[] REPEAT = {"Does not repeat", "Daily", "Weekdays", "Weekly", "Monthly"};

    private ReminderOccurrence() {}

    static long nextAlert(long now, int year, int month, int day, int hour, int minute,
            int repeat, int leadMinutes) {
        long lead = 60000L * leadMinutes;
        Calendar anchor = Calendar.getInstance();
        anchor.clear();
        anchor.set(year, month, day, hour, minute);
        if (repeat == 0) {
            long alert = anchor.getTimeInMillis() - lead;
            return alert > now ? alert : -1;
        }
        Calendar date = Calendar.getInstance();
        date.setTimeInMillis(Math.max(now + lead, anchor.getTimeInMillis()));
        date.set(Calendar.SECOND, 0);
        date.set(Calendar.MILLISECOND, 0);
        for (int i = 0; i < 33; i++) {
            Calendar candidate = (Calendar) date.clone();
            candidate.set(Calendar.HOUR_OF_DAY, hour);
            candidate.set(Calendar.MINUTE, minute);
            int weekday = candidate.get(Calendar.DAY_OF_WEEK);
            boolean matches = repeat == 1
                    || (repeat == 2 && weekday != Calendar.SATURDAY && weekday != Calendar.SUNDAY)
                    || (repeat == 3 && weekday == anchor.get(Calendar.DAY_OF_WEEK))
                    || (repeat == 4 && candidate.get(Calendar.DAY_OF_MONTH)
                        == Math.min(day, candidate.getActualMaximum(Calendar.DAY_OF_MONTH)));
            long amount = candidate.getTimeInMillis() - lead;
            if (matches && amount > now && candidate.getTimeInMillis() >= anchor.getTimeInMillis()) return amount;
            date.add(Calendar.DAY_OF_MONTH, 1);
        }
        return -1;
    }
}
