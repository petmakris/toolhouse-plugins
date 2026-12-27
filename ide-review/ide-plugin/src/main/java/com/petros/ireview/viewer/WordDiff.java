package com.petros.ireview.viewer;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The words that differ between two lines, as {@code wordDiff} of /web-diff's rows.js finds them. */
public final class WordDiff {
    /** Character ranges {@code [from, to)} of each line that differ. */
    public record Marks(List<int[]> left, List<int[]> right) {
        public List<int[]> of(Side side) {
            return side == Side.LEFT ? left : right;
        }
    }

    private static final Pattern WORDS = Pattern.compile("\\w+|\\s+|[^\\w\\s]");

    private WordDiff() {}

    /** Null when the lines share too little for the marks to help. */
    public static Marks of(String a, String b) {
        List<String> x = words(a), y = words(b);
        if ((long) x.size() * y.size() > 250_000) return null;
        int n = x.size(), m = y.size(), w = m + 1;
        int[] t = new int[(n + 1) * w];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                t[i * w + j] = x.get(i).equals(y.get(j)) ? t[(i + 1) * w + j + 1] + 1 : Math.max(t[(i + 1) * w + j], t[i * w + j + 1]);
            }
        }
        List<int[]> l = new ArrayList<>(), r = new ArrayList<>();
        int i = 0, j = 0, p = 0, q = 0, kept = 0;
        while (i < n || j < m) {
            if (i < n && j < m && x.get(i).equals(y.get(j))) {
                if (!x.get(i).isBlank()) kept += x.get(i).length();
                p += x.get(i++).length();
                q += y.get(j++).length();
            } else if (j >= m || (i < n && t[(i + 1) * w + j] >= t[i * w + j + 1])) {
                mark(l, p, x.get(i).length());
                p += x.get(i++).length();
            } else {
                mark(r, q, y.get(j).length());
                q += y.get(j++).length();
            }
        }
        int size = Math.max(a.strip().length(), b.strip().length());
        return size > 0 && (double) kept / size < 0.3 ? null : new Marks(l, r);
    }

    private static void mark(List<int[]> list, int at, int len) {
        int[] last = list.isEmpty() ? null : list.get(list.size() - 1);
        if (last != null && last[1] == at) last[1] = at + len;
        else list.add(new int[]{at, at + len});
    }

    private static List<String> words(String s) {
        List<String> out = new ArrayList<>();
        Matcher mt = WORDS.matcher(s);
        while (mt.find()) out.add(mt.group());
        return out;
    }
}
