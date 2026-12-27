package com.petros.ireview.viewer;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A conversation's place, as the page's {@code anchorOf} and {@code parse} write it: {@code <path>:old|staged|new:<line>} ("staged" is the left side of the Unstaged view); and
 * the text of the event a comment sends, as the page's {@code send} writes it, so the session answers both alike. No
 * IntelliJ imports.
 */
public final class Anchors {
    private static final Pattern ANCHOR = Pattern.compile("^(.*):(old|staged|new):(\\d+)$");

    private Anchors() {}

    public record Anchor(String path, Side side, int line, boolean staged) {
        public Anchor(String path, Side side, int line) {
            this(path, side, line, false);
        }

        /** The word for the side: old, staged or new. */
        public String word() {
            return staged && side == Side.LEFT ? "staged" : side.anchorWord();
        }

        @Override public String toString() {
            return path + ":" + word() + ":" + line;
        }
    }

    public static String of(String path, Side side, int line) {
        return of(path, side, line, false);
    }

    /** {@code staged}: the left side is what is staged, in the Unstaged view. */
    public static String of(String path, Side side, int line, boolean staged) {
        return path + ":" + (staged && side == Side.LEFT ? "staged" : side.anchorWord()) + ":" + line;
    }

    /** The anchor's parts, or null for text that is not one. */
    public static Anchor parse(String anchor) {
        Matcher m = anchor == null ? null : ANCHOR.matcher(anchor);
        if (m == null || !m.matches()) return null;
        return new Anchor(m.group(1), m.group(2).equals("new") ? Side.RIGHT : Side.LEFT, Integer.parseInt(m.group(3)), m.group(2).equals("staged"));
    }

    /** What the session reads: the file, line and side, the line quoted, then the reader's words. */
    public static String event(Anchor a, String lineText, String said) {
        return a.path() + ":" + a.line() + " (" + a.word() + " side)\n> " + lineText.trim() + "\n\n" + said.trim();
    }
}
