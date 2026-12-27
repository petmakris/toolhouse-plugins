package com.petros.ireview.viewer;

import java.awt.Color;

/**
 * The colours of the tree, the bar and the conversation. {@link IdePalette} fills it from the IDE's theme and editor
 * scheme; every text colour here reads at 4.5:1 or more on the ground it is drawn on. No IntelliJ imports.
 *
 * @param ground the editor's background, behind code
 * @param ink    the editor's text
 * @param lift   the panels' background: the bar, the tree, the conversation's card
 * @param line   borders and hover
 * @param dim    quieter text: folders, counts, a hollow dot
 * @param accent links, the current file, a pressed switch
 * @param plus   added lines and files
 * @param minus  removed lines
 * @param add    the background of an added line
 * @param del    the background of a removed line
 * @param send   the background of a send button, with {@code sendInk} on it
 */
public record Palette(boolean dark, Color ground, Color ink, Color lift, Color line, Color dim, Color accent,
                      Color plus, Color minus, Color add, Color del, Color send, Color sendInk) {

    public static final double LEAST = 4.5;

    /** The same colours with each text colour moved until it reads on its ground. */
    public static Palette of(boolean dark, Color ground, Color ink, Color lift, Color line, Color dim, Color accent,
                             Color plus, Color minus, Color add, Color del, Color send) {
        // White on the send colour, which is darkened until white reads on it.
        Color sendGround = readable(send, Color.WHITE, false);
        return new Palette(dark, ground, readable(ink, ground, dark), lift, line, readable(dim, lift, dark), readable(accent, lift, dark),
            readable(plus, lift, dark), readable(minus, lift, dark), add, del, sendGround, Color.WHITE);
    }

    /** {@code a} over {@code b} at {@code share} (0 is all {@code b}). */
    public static Color mix(Color a, Color b, double share) {
        return new Color(
            (int) Math.round(a.getRed() * share + b.getRed() * (1 - share)),
            (int) Math.round(a.getGreen() * share + b.getGreen() * (1 - share)),
            (int) Math.round(a.getBlue() * share + b.getBlue() * (1 - share)));
    }

    /** The ratio of WCAG 2: 1 for the same colour, 21 for black on white. */
    public static double contrast(Color a, Color b) {
        double x = luminance(a), y = luminance(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    /**
     * {@code colour} as it is when it reads on {@code ground}; else every channel moves the same way, lighter on a dark ground
     * and darker on a light one, until it does. Its own hue stays, where mixing in white would wash it out. The same rule as
     * the web page's {@code themes.js}.
     */
    public static Color readable(Color colour, Color ground, boolean dark) {
        int by = dark ? 4 : -4;
        for (int d = 0; ; d += by) {
            Color c = new Color(clamp(colour.getRed() + d), clamp(colour.getGreen() + d), clamp(colour.getBlue() + d));
            if (Math.abs(d) >= 256 || contrast(c, ground) >= LEAST) return c;
        }
    }

    /** The text colour of a token drawn on a changed line. */
    public Color on(Color colour, Color ground) {
        return readable(colour, ground, dark);
    }

    static boolean isDark(Color c) {
        return luminance(c) < 0.18;
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private static double luminance(Color c) {
        return 0.2126 * channel(c.getRed()) + 0.7152 * channel(c.getGreen()) + 0.0722 * channel(c.getBlue());
    }

    private static double channel(int v) {
        double c = v / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}
