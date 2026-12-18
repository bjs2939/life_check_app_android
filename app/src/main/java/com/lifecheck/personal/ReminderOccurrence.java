package com.lifecheck.personal;

import java.util.Calendar;

final class ReminderOccurrence {
    static final String[] REPEAT = {"Does not repeat", "Daily", "Weekdays", "Weekly", "Monthly"};

    private ReminderOccurrence() {}

    static long nextAlert(long now, int year, int month, int day, int hour, int minute,
            int repeat, int leadMinutes) {
        return nextAlert(now, year, month, day, hour, minute, repeat, leadMinutes, 0);
    }

    static long nextAlert(long now, int year, int month, int day, int hour, int minute,
            int repeat, int leadMinutes, int repeatLimit) {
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
            if (matches && amount > now && candidate.getTimeInMillis() >= anchor.getTimeInMillis()) {
                if (repeatLimit > 0 && occurrenceNumber(anchor, candidate, repeat) > repeatLimit) return -1;
                return amount;
            }
            date.add(Calendar.DAY_OF_MONTH, 1);
        }
        return -1;
    }

    private static long occurrenceNumber(Calendar anchor, Calendar candidate, int repeat) {
        if (repeat == 4) return (candidate.get(Calendar.YEAR) - (long) anchor.get(Calendar.YEAR)) * 12
                + candidate.get(Calendar.MONTH) - anchor.get(Calendar.MONTH) + 1;
        long days = dayNumber(candidate) - dayNumber(anchor);
        if (repeat == 3) return days / 7 + 1;
        if (repeat == 2) {
            long wholeWeeks = days / 7;
            long count = wholeWeeks * 5;
            int weekday = anchor.get(Calendar.DAY_OF_WEEK);
            for (int i = 0; i <= days % 7; i++) {
                int day = (weekday - 1 + i) % 7 + 1;
                if (day != Calendar.SATURDAY && day != Calendar.SUNDAY) count++;
            }
            return count;
        }
        return days + 1;
    }

    private static long dayNumber(Calendar date) {
        Calendar utc = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        utc.clear();
        utc.set(date.get(Calendar.YEAR), date.get(Calendar.MONTH), date.get(Calendar.DAY_OF_MONTH));
        return utc.getTimeInMillis() / 86400000L;
    }
}
