package com.petros.ireview;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a file's changed ranges from {@code current.json} into the document lines the
 * plugin highlights. No IntelliJ imports, so the tests run on it directly.
 */
public final class AdoptRanges {

    private AdoptRanges() {}

    /**
     * Lines {@code start..end} (0-based, both inclusive) of a document. {@code removal} marks a
     * range that only took lines out: it is shown on the one line it sits before.
     */
    public record Span(int start, int end, boolean removal) {}

    /** The span of one range in a document of {@code lineCount} lines, or null when it lies past the end. */
    public static Span span(AdoptState.Range range, int lineCount) {
        if (lineCount <= 0) return null;
        int start = Math.max(0, range.at() - 1);
        if (range.lines() <= 0) {
            // "lines 0 marks a removal before line at": the line it sits before, or the last line at the end.
            return new Span(Math.min(start, lineCount - 1), Math.min(start, lineCount - 1), true);
        }
        if (start >= lineCount) return null;
        int end = Math.min(start + range.lines() - 1, lineCount - 1);
        return new Span(start, end, false);
    }

    /** The spans of all ranges, in order, with those past the end left out. */
    public static List<Span> spans(List<AdoptState.Range> ranges, int lineCount) {
        List<Span> out = new ArrayList<>();
        for (AdoptState.Range r : ranges) {
            Span s = span(r, lineCount);
            if (s != null) out.add(s);
        }
        return out;
    }

    /** The unit Alt+N goes to from {@code at}: the next one, or {@code at} itself at the last. -1 when there are none. */
    public static int next(int at, int count) {
        if (count <= 0) return -1;
        return at < 0 ? 0 : Math.min(at + 1, count - 1);
    }

    /** The unit Alt+P goes to from {@code at}: the one before, or the first. -1 when there are none. */
    public static int prev(int at, int count) {
        if (count <= 0) return -1;
        return at <= 0 ? 0 : Math.min(at - 1, count - 1);
    }
}
