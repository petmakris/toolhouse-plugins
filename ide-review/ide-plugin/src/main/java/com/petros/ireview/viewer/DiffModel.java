package com.petros.ireview.viewer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One file's diff as the panes draw it: both sides' lines, the changed ranges, the rows with the imports marked, the
 * changes to step through, the words that differ and the counts. Has no IntelliJ import, so it is tested on its own.
 */
public final class DiffModel {
    public final List<String> left;
    public final List<String> right;
    public final List<Hunk> hunks;
    public final String language;
    public final List<Row> rows;
    /** The first row of each change. */
    public final List<Integer> changes;
    public final Counts counts;
    private final Map<Integer, WordDiff.Marks> marks;
    /** For each line of a side, its row: index 0 is line 1. */
    private final int[] rowOfLeft;
    private final int[] rowOfRight;

    private DiffModel(List<String> left, List<String> right, List<Hunk> hunks, String language, Map<String, WordDiff.Marks> wordCache) {
        this.left = left;
        this.right = right;
        this.hunks = List.copyOf(hunks);
        this.language = language == null ? "" : language;
        this.rows = Collections.unmodifiableList(ImportFold.foldImports(Rows.align(left.size(), right.size(), hunks), left, right, this.language));
        this.changes = List.copyOf(Steps.starts(rows));
        this.counts = Counts.of(rows);
        this.marks = new HashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (r.type != Row.Type.MOD) continue;
            String a = left.get(r.left - 1), b = right.get(r.right - 1), key = a + "\n" + b;
            WordDiff.Marks m = wordCache.containsKey(key) ? wordCache.get(key) : WordDiff.of(a, b);
            wordCache.put(key, m);
            if (m != null) marks.put(i, m);
        }
        rowOfLeft = new int[left.size()];
        rowOfRight = new int[right.size()];
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (r.left > 0) rowOfLeft[r.left - 1] = i;
            if (r.right > 0) rowOfRight[r.right - 1] = i;
        }
    }

    public static DiffModel of(List<String> left, List<String> right, List<Hunk> hunks, String language) {
        return new DiffModel(left, right, hunks, language, new HashMap<>());
    }

    /** The same file after the right side changed; the words of line pairs seen before are not compared again. */
    public static DiffModel of(List<String> left, List<String> right, List<Hunk> hunks, String language, Map<String, WordDiff.Marks> wordCache) {
        return new DiffModel(left, right, hunks, language, wordCache);
    }

    public List<String> lines(Side side) {
        return side == Side.LEFT ? left : right;
    }

    /** The words that differ in row {@code row}, or null. */
    public WordDiff.Marks marks(int row) {
        return marks.get(row);
    }

    /** The row of a line (from 1) of a side, or -1. */
    public int rowOf(Side side, int line) {
        int[] of = side == Side.LEFT ? rowOfLeft : rowOfRight;
        return line >= 1 && line <= of.length ? of[line - 1] : -1;
    }

    /** The hunk a row belongs to, or null for a row that is the same on both sides. */
    public Hunk hunkOf(int row) {
        Row r = rows.get(row);
        if (r.type == Row.Type.SAME) return null;
        for (Hunk h : hunks) {
            boolean inLeft = r.left > 0 && r.left >= h.leftStart() && r.left < h.leftStart() + h.leftCount();
            boolean inRight = r.right > 0 && r.right >= h.rightStart() && r.right < h.rightStart() + h.rightCount();
            if (inLeft || inRight) return h;
        }
        return null;
    }

    /** The blocks of imports: each is {first row, last row}. */
    public List<int[]> importBlocks() {
        List<int[]> out = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            int f = rows.get(i).fold;
            if (f < 0) continue;
            if (f == i) out.add(new int[]{i, i});
            else out.get(out.size() - 1)[1] = i;
        }
        return out;
    }

    /** The lines of a side in rows {@code from..to}: {first, last}, or null when the side has none there. */
    public int[] linesIn(Side side, int from, int to) {
        int first = 0, last = 0;
        for (int i = from; i <= to; i++) {
            int l = rows.get(i).line(side);
            if (l == 0) continue;
            if (first == 0) first = l;
            last = l;
        }
        return first == 0 ? null : new int[]{first, last};
    }
}
