package com.petros.ireview.viewer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** From two texts and their changed ranges to rows, as {@code static/rows.js} of /web-diff makes them. */
public final class Rows {
    private Rows() {}

    public static List<String> splitLines(CharSequence text) {
        List<String> lines = new ArrayList<>(Arrays.asList(text.toString().split("\n", -1)));
        if (lines.get(lines.size() - 1).isEmpty()) lines.remove(lines.size() - 1);
        return lines;
    }

    /** Every line of each side once, in order; equal lines stand in one row. */
    public static List<Row> align(int leftCount, int rightCount, List<Hunk> hunks) {
        List<Row> rows = new ArrayList<>(Math.max(leftCount, rightCount) + 8);
        int l = 1, r = 1;
        for (Hunk h : hunks) {
            while (l < h.leftStart()) rows.add(new Row(l++, r++, Row.Type.SAME));
            int n = Math.max(h.leftCount(), h.rightCount());
            for (int i = 0; i < n; i++) {
                int a = i < h.leftCount() ? h.leftStart() + i : 0;
                int b = i < h.rightCount() ? h.rightStart() + i : 0;
                rows.add(new Row(a, b, a > 0 && b > 0 ? Row.Type.MOD : a > 0 ? Row.Type.DEL : Row.Type.ADD));
            }
            l = h.leftStart() + h.leftCount();
            r = h.rightStart() + h.rightCount();
        }
        while (l <= leftCount || r <= rightCount) {
            rows.add(new Row(l <= leftCount ? l++ : 0, r <= rightCount ? r++ : 0, Row.Type.SAME));
        }
        return rows;
    }
}
