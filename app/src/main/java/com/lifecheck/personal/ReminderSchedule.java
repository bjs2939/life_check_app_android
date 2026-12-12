package com.lifecheck.personal;

import java.util.Calendar;

final class ReminderSchedule {
    static final int WEEKDAYS = 0b0011111;
    static final int EVERY_DAY = 0b1111111;

    static int upcomingDay(int weekdays, int today) {
        for (int offset = 0; offset < 7; offset++) {
            if ((weekdays & 1 << ((today + offset) % 7)) != 0) return offset;
        }
        return 7;
    }

    static long next(long now, int hour, int minute, int days) {
        Calendar date = Calendar.getInstance();
        date.setTimeInMillis(now);
        for (int offset = 0; offset <= 7; offset++) {
            int day = (date.get(Calendar.DAY_OF_WEEK) + 5) % 7;
            Calendar candidate = (Calendar) date.clone();
            candidate.set(Calendar.HOUR_OF_DAY, hour);
            candidate.set(Calendar.MINUTE, minute);
            candidate.set(Calendar.SECOND, 0);
            candidate.set(Calendar.MILLISECOND, 0);
            long time = candidate.getTimeInMillis();
            if ((days & (1 << day)) != 0 && time > now) return time;
            date.add(Calendar.DAY_OF_MONTH, 1);
        }
        throw new IllegalArgumentException("Select at least one weekday.");
    }
}
