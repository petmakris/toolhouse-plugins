package com.petros.ireview.viewer;

import java.awt.FontMetrics;

/** Text cut to a width with an ellipsis: at the end for a name, at the start for a folder, whose last steps say the most. No IntelliJ imports. */
public final class Fit {

    public static final String ELLIPSIS = "…";

    private Fit() {}

    public static String end(String text, FontMetrics fm, int width) {
        if (fm.stringWidth(text) <= width) return text;
        for (int n = text.length() - 1; n > 0; n--) {
            String cut = text.substring(0, n) + ELLIPSIS;
            if (fm.stringWidth(cut) <= width) return cut;
        }
        return fm.stringWidth(ELLIPSIS) <= width ? ELLIPSIS : "";
    }

    public static String start(String text, FontMetrics fm, int width) {
        if (fm.stringWidth(text) <= width) return text;
        for (int n = 1; n < text.length(); n++) {
            String cut = ELLIPSIS + text.substring(n);
            if (fm.stringWidth(cut) <= width) return cut;
        }
        return "";
    }
}
