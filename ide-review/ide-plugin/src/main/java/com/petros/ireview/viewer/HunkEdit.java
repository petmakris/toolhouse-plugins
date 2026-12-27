package com.petros.ireview.viewer;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Changed ranges kept up to date while the right side is typed in, without a new diff: {@code editHunks} and
 * {@code lineDiff} of /web-diff's edit.js.
 */
public final class HunkEdit {
    private HunkEdit() {}

    /**
     * The hunks after {@code removed} lines of the right side from {@code at} on became {@code added} lines.
     * {@code right} is the right side after the edit.
     */
    public static List<Hunk> edit(List<Hunk> hunks, List<String> left, List<String> right, int at, int removed, int added) {
        int delta = added - removed;
        List<Hunk> before = new ArrayList<>(), touched = new ArrayList<>(), after = new ArrayList<>();
        for (Hunk h : hunks) {
            if (h.rightStart() + h.rightCount() < at) before.add(h);
            else if (h.rightStart() > at + removed) after.add(h);
            else touched.add(h);
        }
        int first = at, end = at + removed;
        for (Hunk h : touched) {
            first = Math.min(first, h.rightStart());
            end = Math.max(end, h.rightStart() + h.rightCount());
        }
        int offA = before.isEmpty() ? 0 : before.get(before.size() - 1).offset();
        int offB = touched.isEmpty() ? offA : touched.get(touched.size() - 1).offset();
        int ls = first - offA, le = end - offB, rs = first, re = end + delta;
        while (ls < le && rs < re && Objects.equals(get(left, ls - 1), get(right, rs - 1))) { ls++; rs++; }
        while (ls < le && rs < re && Objects.equals(get(left, le - 2), get(right, re - 2))) { le--; re--; }
        List<Hunk> out = new ArrayList<>(before);
        if (le > ls || re > rs) out.add(new Hunk(ls, le - ls, rs, re - rs));
        for (Hunk h : after) out.add(new Hunk(h.leftStart(), h.leftCount(), h.rightStart() + delta, h.rightCount()));
        return out;
    }

    /** The changed ranges between two texts in git's form, for when git was not asked. */
    public static List<Hunk> lineDiff(List<String> a, List<String> b) {
        int p = 0, q = 0;
        while (p < a.size() && p < b.size() && a.get(p).equals(b.get(p))) p++;
        while (q < a.size() - p && q < b.size() - p && a.get(a.size() - 1 - q).equals(b.get(b.size() - 1 - q))) q++;
        int n = a.size() - p - q, m = b.size() - p - q;
        List<Hunk> out = new ArrayList<>();
        if (n == 0 && m == 0) return out;
        if (n == 0 || m == 0 || (long) n * m > 4_000_000L) {
            out.add(new Hunk(p + 1, n, p + 1, m));
            return out;
        }
        int w = m + 1;
        int[] t = new int[(n + 1) * w];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                t[i * w + j] = a.get(p + i).equals(b.get(p + j)) ? t[(i + 1) * w + j + 1] + 1 : Math.max(t[(i + 1) * w + j], t[i * w + j + 1]);
            }
        }
        int i = 0, j = 0;
        while (i < n || j < m) {
            if (i < n && j < m && a.get(p + i).equals(b.get(p + j))) { i++; j++; continue; }
            int fi = i, fj = j;
            while ((i < n || j < m) && !(i < n && j < m && a.get(p + i).equals(b.get(p + j)))) {
                if (j >= m || (i < n && t[(i + 1) * w + j] >= t[i * w + j + 1])) i++;
                else j++;
            }
            out.add(new Hunk(p + fi + 1, i - fi, p + fj + 1, j - fj));
        }
        return out;
    }

    private static String get(List<String> lines, int i) {
        return i >= 0 && i < lines.size() ? lines.get(i) : null;
    }
}
