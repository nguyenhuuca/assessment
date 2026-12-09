package com.canhlabs.funnyapp.service.aichat;

/**
 * Splits a streamed answer into the visible text and the tail after {@code <<VIDEOS>>}. A partial marker at the end
 * of the buffer is held back, so a marker split across chunks never reaches the client.
 */
final class MarkerStream {

    private final StringBuilder pending = new StringBuilder();
    private final StringBuilder tail = new StringBuilder();
    private boolean found;

    /** @return the text that is safe to send now (possibly empty) */
    String accept(String chunk) {
        if (found) {
            tail.append(chunk);
            return "";
        }
        pending.append(chunk);
        int idx = pending.indexOf(AiChatPrompt.MARKER);
        if (idx >= 0) {
            found = true;
            tail.append(pending, idx + AiChatPrompt.MARKER.length(), pending.length());
            String visible = pending.substring(0, idx);
            pending.setLength(0);
            return visible;
        }
        int hold = heldSuffixLength();
        int sendable = pending.length() - hold;
        String visible = pending.substring(0, sendable);
        pending.delete(0, sendable);
        return visible;
    }

    /** @return text still held when the answer ended without a marker */
    String finish() {
        String rest = pending.toString();
        pending.setLength(0);
        return rest;
    }

    /** Text after the marker, or null when the marker never appeared. */
    String tail() {
        return found ? tail.toString() : null;
    }

    private int heldSuffixLength() {
        int max = Math.min(pending.length(), AiChatPrompt.MARKER.length() - 1);
        for (int len = max; len > 0; len--) {
            if (AiChatPrompt.MARKER.startsWith(pending.substring(pending.length() - len))) {
                return len;
            }
        }
        return 0;
    }
}
