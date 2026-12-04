package com.lifecheck.personal;

import java.text.Normalizer;
import java.util.Locale;

final class TaskSearch {
    private TaskSearch() {}

    static String normalize(String text) {
        return Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    static boolean matches(String taskName, String[] queryWords) {
        String name = normalize(taskName);
        for (String word : queryWords) {
            if (!name.contains(word)) return false;
        }
        return true;
    }
}
