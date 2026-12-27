package com.petros.ireview.viewer;

import java.util.ArrayList;
import java.util.List;

/** Stepping through changes, as the page's {@code step}, {@code readOn} and {@code beyond} do it. */
public final class Steps {
    /** The answer of {@link #next}: past the first change. */
    public static final int BEFORE_FIRST = Integer.MIN_VALUE;
    /** The answer of {@link #next}: past the last change. */
    public static final int AFTER_LAST = Integer.MAX_VALUE;

    private Steps() {}

    /** The first row of each run of changed rows. */
    public static List<Integer> starts(List<Row> rows) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).isChange() && (i == 0 || !rows.get(i - 1).isChange())) out.add(i);
        }
        return out;
    }

    /** The last row of the run of changed rows that starts at {@code start}. */
    public static int end(List<Row> rows, int start) {
        int end = start;
        while (end + 1 < rows.size() && rows.get(end + 1).isChange()) end++;
        return end;
    }

    /**
     * The change {@code by} (1 or -1) from {@code current}, which is -1 before the first step. Stepping back from no
     * change lands on the last one.
     */
    public static int next(int current, int count, int by) {
        int next = current < 0 && by < 0 ? count - 1 : current + by;
        if (next < 0) return BEFORE_FIRST;
        if (next >= count) return AFTER_LAST;
        return next;
    }

    /** The next file in direction {@code by} with something to read: one whose imports alone changed is passed over. */
    public static int beyond(boolean[] quiet, int at, int by) {
        int i = at + by;
        while (i >= 0 && i < quiet.length && quiet[i]) i += by;
        return i;
    }

    /**
     * How far to scroll down to read on in a change taller than the view, or 0 when its end is in view and the next key
     * may go to the next change.
     */
    public static int readOn(int changeBottom, int viewBottom, int viewHeight) {
        if (changeBottom <= viewBottom + 1) return 0;
        return (int) Math.min(viewHeight * 0.85, changeBottom - viewBottom + 8);
    }

    /** Where the top of a change stands in the view after a step: a fifth of the way down. */
    public static int landing(int changeTop, int viewHeight) {
        return Math.max(0, changeTop - viewHeight / 5);
    }
}
