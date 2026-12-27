package com.petros.ireview.viewer;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A conversation's place, as the page's {@code anchorOf} and {@code parse} write it: {@code <path>:old|new:<line>}; and
 * the text of the event a comment sends, as the page's {@code send} writes it, so the session answers both alike. No
 * IntelliJ imports.
 */
public final class Anchors {
    private static final Pattern ANCHOR = Pattern.compile("^(.*):(old|new):(\\d+)$");

    private Anchors() {}

    public record Anchor(String path, Side side, int line) {
        @Override public String toString() {
            return of(path, side, line);
        }
    }

    public static String of(String path, Side side, int line) {
        return path + ":" + side.anchorWord() + ":" + line;
    }

    /** The anchor's parts, or null for text that is not one. */
    public static Anchor parse(String anchor) {
        Matcher m = anchor == null ? null : ANCHOR.matcher(anchor);
        if (m == null || !m.matches()) return null;
        return new Anchor(m.group(1), m.group(2).equals("old") ? Side.LEFT : Side.RIGHT, Integer.parseInt(m.group(3)));
    }

    /** What the session reads: the file, line and side, the line quoted, then the reader's words. */
    public static String event(Anchor a, String lineText, String said) {
        return a.path() + ":" + a.line() + " (" + a.side().anchorWord() + " side)\n> " + lineText.trim() + "\n\n" + said.trim();
    }
}
