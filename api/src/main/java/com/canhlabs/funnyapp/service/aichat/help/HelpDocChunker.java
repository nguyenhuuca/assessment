package com.canhlabs.funnyapp.service.aichat.help;

import com.canhlabs.funnyapp.service.aichat.VideoEmbeddingService;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Splits one help doc into chunks (plan-ai-help-docs D3): front matter (title, audience), sections by {@code ##} and
 * {@code ###} headings (fenced code is ignored), sections over {@link #MAX_CHARS} cut on blank-line paragraphs with
 * one paragraph of overlap. The embedded text is title, heading path and body; its sha256 is the chunk hash.
 */
@Slf4j
public final class HelpDocChunker {

    /** One chunk of a doc; {@code text} is what is embedded and hashed, {@code content} the body shown to the model. */
    public record Chunk(String source, String heading, int part, String audience, String title, String content,
                        String text, String hash) {
        String key() {
            return source + '\u0000' + heading + '\u0000' + part;
        }
    }

    static final int MAX_CHARS = 1500;
    static final String SEP = " › ";
    private static final Set<String> AUDIENCES = Set.of("all", "admin");

    private HelpDocChunker() {
    }

    /** Returns the chunks of the doc, or an empty list (with a WARN naming the file) when its front matter is invalid. */
    public static List<Chunk> chunk(String source, String markdown) {
        String md = markdown == null ? "" : markdown.replace("\r\n", "\n").replace('\r', '\n');
        if (md.startsWith("﻿")) {
            md = md.substring(1);
        }
        String[] lines = md.split("\n", -1);
        if (!lines[0].trim().equals("---")) {
            return skip(source, "missing front matter");
        }
        int end = -1;
        Map<String, String> meta = new HashMap<>();
        for (int i = 1; i < lines.length; i++) {
            if (lines[i].trim().equals("---")) {
                end = i;
                break;
            }
            int colon = lines[i].indexOf(':');
            if (colon > 0) {
                meta.put(lines[i].substring(0, colon).trim(), unquote(lines[i].substring(colon + 1).trim()));
            }
        }
        if (end < 0) {
            return skip(source, "front matter not closed");
        }
        String title = meta.get("title");
        String audience = meta.get("audience");
        if (title == null || title.isBlank()) {
            return skip(source, "missing title");
        }
        if (audience == null || !AUDIENCES.contains(audience)) {
            return skip(source, "audience must be all or admin");
        }
        return sections(source, title, audience, lines, end + 1);
    }

    private static List<Chunk> skip(String source, String reason) {
        log.warn("Help doc skipped: {} ({})", source, reason);
        return List.of();
    }

    private static String unquote(String v) {
        if (v.length() >= 2 && (v.startsWith("\"") && v.endsWith("\"") || v.startsWith("'") && v.endsWith("'"))) {
            return v.substring(1, v.length() - 1);
        }
        return v;
    }

    private static boolean isFence(String line) {
        String t = line.trim();
        return t.startsWith("```") || t.startsWith("~~~");
    }

    private static List<Chunk> sections(String source, String title, String audience, String[] lines, int from) {
        List<Chunk> out = new ArrayList<>();
        Map<String, Integer> nextPart = new HashMap<>();
        String h2 = null;
        String heading = title;
        StringBuilder body = new StringBuilder();
        boolean fenced = false;
        boolean intro = true;
        for (int i = from; i < lines.length; i++) {
            String line = lines[i];
            if (isFence(line)) {
                fenced = !fenced;
            }
            int level = fenced || isFence(line) ? 0 : headingLevel(line);
            if (level >= 2) {
                flush(out, nextPart, source, title, audience, heading, body.toString());
                body.setLength(0);
                intro = false;
                String text = line.replaceFirst("^#{2,3}\\s+", "").replaceFirst("\\s+#+\\s*$", "").trim();
                if (level == 2) {
                    h2 = text;
                    heading = title + SEP + h2;
                } else {
                    heading = title + SEP + (h2 == null ? "" : h2 + SEP) + text;
                }
            } else if (!(intro && !fenced && line.startsWith("# "))) {
                body.append(line).append('\n');
            }
        }
        flush(out, nextPart, source, title, audience, heading, body.toString());
        return out;
    }

    private static int headingLevel(String line) {
        if (line.startsWith("### ") && line.length() > 4) {
            return 3;
        }
        if (line.startsWith("## ") && line.length() > 3) {
            return 2;
        }
        return 0;
    }

    private static void flush(List<Chunk> out, Map<String, Integer> nextPart, String source, String title,
                              String audience, String heading, String body) {
        String trimmed = body.strip();
        if (trimmed.isEmpty()) {
            return;
        }
        for (String piece : split(trimmed)) {
            int part = nextPart.merge(heading, 1, Integer::sum) - 1;
            String text = title + "\n" + heading + "\n" + piece;
            out.add(new Chunk(source, heading, part, audience, title, piece, text,
                    VideoEmbeddingService.sha256Hex(text)));
        }
    }

    /** Whole body when short enough, else paragraph groups under the limit, each starting with the previous last one. */
    static List<String> split(String body) {
        if (body.length() <= MAX_CHARS) {
            return List.of(body);
        }
        List<String> out = new ArrayList<>();
        List<String> current = new ArrayList<>();
        int size = 0;
        boolean hasNew = false;
        for (String p : paragraphs(body)) {
            if (hasNew && size + p.length() + 2 > MAX_CHARS) {
                out.add(String.join("\n\n", current));
                String overlap = current.get(current.size() - 1);
                current = new ArrayList<>(List.of(overlap));
                size = overlap.length();
                hasNew = false;
            }
            current.add(p);
            size += p.length() + 2;
            hasNew = true;
        }
        if (hasNew) {
            out.add(String.join("\n\n", current));
        }
        return out;
    }

    private static List<String> paragraphs(String body) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean fenced = false;
        for (String line : body.split("\n", -1)) {
            if (isFence(line)) {
                fenced = !fenced;
            }
            if (!fenced && line.isBlank()) {
                if (!cur.isEmpty()) {
                    out.add(cur.toString().stripTrailing());
                    cur.setLength(0);
                }
            } else {
                cur.append(line).append('\n');
            }
        }
        if (!cur.isEmpty()) {
            out.add(cur.toString().stripTrailing());
        }
        return out;
    }
}
