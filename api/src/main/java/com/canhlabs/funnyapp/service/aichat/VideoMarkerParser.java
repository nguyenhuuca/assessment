package com.canhlabs.funnyapp.service.aichat;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the {@code [id,id,...]} list that follows the {@code <<VIDEOS>>} marker. */
final class VideoMarkerParser {

    /** The list must open the tail; text after the closing bracket (e.g. a source line) is ignored. */
    private static final Pattern LIST = Pattern.compile("\\s*\\[\\s*(\\d+(?:\\s*,\\s*\\d+)*)?\\s*]");

    private VideoMarkerParser() {
    }

    /**
     * @param tail       text after the marker, or null when the marker never appeared
     * @param candidates ids the model may suggest
     * @return the kept ids (candidate, first occurrence, model order, at most {@code max}); empty Optional when the
     * marker is missing or the list is broken (the caller logs a warning)
     */
    static Optional<List<Long>> parse(String tail, Set<Long> candidates, int max) {
        if (tail == null) {
            return Optional.empty();
        }
        Matcher m = LIST.matcher(tail);
        if (!m.lookingAt()) {
            return Optional.empty();
        }
        Set<Long> kept = new LinkedHashSet<>();
        if (m.group(1) != null) {
            for (String token : m.group(1).split(",")) {
                try {
                    long id = Long.parseLong(token.trim());
                    if (candidates.contains(id) && kept.size() < max) {
                        kept.add(id);
                    }
                } catch (NumberFormatException ignored) {
                    // an id too large for a long is not a candidate
                }
            }
        }
        return Optional.of(List.copyOf(kept));
    }
}
