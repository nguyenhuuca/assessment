package com.canhlabs.funnyapp.utils;

import java.util.Locale;

/** Builds the pattern for a case-insensitive "contains" LIKE search; pair it with escape character {@link #ESCAPE}. */
public final class LikePattern {

    public static final char ESCAPE = '\\';
    public static final int MAX_LENGTH = 100;

    private LikePattern() {
    }

    /** Trims, caps at {@value #MAX_LENGTH} chars, lowercases, escapes {@code \ % _} and wraps in {@code %}. */
    public static String contains(String q) {
        String term = q.trim();
        if (term.length() > MAX_LENGTH) {
            term = term.substring(0, MAX_LENGTH);
        }
        return "%" + escape(term.toLowerCase(Locale.ROOT)) + "%";
    }

    static String escape(String raw) {
        return raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
