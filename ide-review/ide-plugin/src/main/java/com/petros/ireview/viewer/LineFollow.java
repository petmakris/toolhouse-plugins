package com.petros.ireview.viewer;

import java.util.List;
import java.util.Objects;

/** Where a line went when its text changed, as {@code follows} and {@code moved} of /web-diff's rows.js say. */
public final class LineFollow {
    private LineFollow() {}

    /** Where a line of a file went when the file was saved again: the same start and the same end keep their lines. */
    public static int follows(List<String> was, List<String> now, int line) {
        int least = Math.min(was.size(), now.size()), a = 0, b = 0;
        while (a < least && was.get(a).equals(now.get(a))) a++;
        while (b < least - a && was.get(was.size() - 1 - b).equals(now.get(now.size() - 1 - b))) b++;
        if (line <= a) return line;
        if (line > was.size() - b) return line + now.size() - was.size();
        return Math.max(1, Math.min(line, Math.min(now.size() - b, now.size())));
    }

    /** Where a thread asked on {@code line}, whose text was {@code was}, belongs now: the nearest line with that text, or 0. */
    public static int moved(List<String> lines, int line, String was) {
        if (was == null || (line >= 1 && line <= lines.size() && Objects.equals(lines.get(line - 1), was))) {
            return line <= lines.size() ? line : 0;
        }
        int best = 0;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).equals(was) && (best == 0 || Math.abs(i + 1 - line) < Math.abs(best - line))) best = i + 1;
        }
        return best;
    }
}
