package com.lifecheck.personal;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TaskTiming {
    static final int MIN = 3000;
    static final int MAX = 86400000;
    private static final Pattern REPS = Pattern.compile("(?<=_)[0-9]{1,4}(?=_)");

    private TaskTiming() {}

    static int parse(String value) {
        return parse(value, MIN);
    }

    static int parse(String value, int minimum) {
        if (!value.matches("(?:[0-9]+:)?[0-9]+(?:\\.[0-9]{1,3})?")) {
            throw new NumberFormatException(value);
        }
        int colon = value.indexOf(':');
        String seconds = value.substring(colon + 1);
        BigDecimal total = new BigDecimal(seconds);
        if (colon >= 0) {
            if (!seconds.matches("[0-5][0-9](?:\\.[0-9]{1,3})?")) {
                throw new NumberFormatException(value);
            }
            total = total.add(new BigDecimal(value.substring(0, colon)).multiply(BigDecimal.valueOf(60)));
        }
        int milliseconds = total.movePointRight(3).intValueExact();
        if (milliseconds < minimum || milliseconds > MAX) throw new NumberFormatException(value);
        return milliseconds;
    }

    static int parseEditorClock(String minutes, String seconds) {
        String left = minutes.isEmpty() ? "0" : minutes;
        String right = seconds.isEmpty() ? "0" : seconds.replace(',', '.');
        if (!left.matches("[0-9]+") || !right.matches("[0-9]+(?:\\.[0-9]{1,3})?")) {
            throw new NumberFormatException(left + ":" + right);
        }
        int result = new BigDecimal(left).multiply(BigDecimal.valueOf(60)).add(new BigDecimal(right))
                .movePointRight(3).intValueExact();
        if (result > MAX) throw new NumberFormatException("Duration exceeds 24 hours");
        return result;
    }

    static String seconds(int milliseconds) {
        return BigDecimal.valueOf(milliseconds, 3).stripTrailingZeros().toPlainString();
    }

    static int scale(long milliseconds, int percent) {
        return (int) Math.min(MAX, Math.max(MIN, (milliseconds * percent + 50) / 100));
    }

    static int reduce(int milliseconds) {
        return Math.max(MIN, (int) ((milliseconds * 95L + 9999) / 10000) * 100);
    }

    static String incrementReps(String name) {
        return changeReps(name, false);
    }

    static String halfReps(String name) {
        return changeReps(name, true);
    }

    private static String changeReps(String name, boolean half) {
        Matcher matches = REPS.matcher(name);
        StringBuffer updated = new StringBuffer();
        while (matches.find()) {
            String digits = matches.group();
            int value = Integer.parseInt(digits);
            matches.appendReplacement(updated, String.format(Locale.ROOT, "%0" + digits.length() + "d", half ? value / 2 : value + 1));
        }
        return matches.appendTail(updated).toString();
    }
}
