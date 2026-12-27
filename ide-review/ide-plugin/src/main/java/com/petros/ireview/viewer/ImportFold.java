package com.petros.ireview.viewer;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The block of imports of a file, as {@code importLines} and {@code foldImports} of /web-diff's rows.js find it. */
public final class ImportFold {
    private static final Pattern OPEN = Pattern.compile("[({]");
    private static final Pattern CLOSE = Pattern.compile("[)}]");

    private ImportFold() {}

    /** The lines (from 1) that import something, a statement over several lines included. */
    public static Set<Integer> importLines(List<String> lines, String language) {
        Set<Integer> out = new TreeSet<>();
        ImportRules.Rule rule = ImportRules.of(language);
        if (rule == null) return out;
        for (int i = 0; i < lines.size(); i++) {
            if (!rule.start().matcher(lines.get(i)).find()) continue;
            int depth = 0, end = i;
            boolean seen = false;
            for (int j = i; j < Math.min(lines.size(), i + 200); j++) {
                depth += count(OPEN, lines.get(j)) - count(CLOSE, lines.get(j));
                seen = seen || rule.has().matcher(lines.get(j)).find();
                if (depth <= 0 && seen) {
                    end = j;
                    break;
                }
            }
            for (; i < end; i++) out.add(i + 1);
            out.add(end + 1);
        }
        return out;
    }

    /**
     * Marks the rows of a file's imports with their block's first row. Blank rows between imports belong to the block;
     * a changed blank row at its ends stays visible but is no change (quiet).
     */
    public static List<Row> foldImports(List<Row> rows, List<String> left, List<String> right, String language) {
        Set<Integer> l = importLines(left, language), r = importLines(right, language);
        if (l.isEmpty() && r.isEmpty()) return rows;
        for (int i = 0; i < rows.size(); i++) {
            if (!isImport(rows.get(i), l, r, left, right)) continue;
            int a = i, b = i;
            for (int j = i + 1; j < rows.size() && (isImport(rows.get(j), l, r, left, right) || blank(rows.get(j), left, right)); j++) {
                if (isImport(rows.get(j), l, r, left, right)) b = j;
            }
            for (int j = a - 1; j >= 0 && rows.get(j).type != Row.Type.SAME && blank(rows.get(j), left, right); j--) rows.get(j).quiet = true;
            for (int j = b + 1; j < rows.size() && rows.get(j).type != Row.Type.SAME && blank(rows.get(j), left, right); j++) rows.get(j).quiet = true;
            for (int j = a; j <= b; j++) rows.get(j).fold = a;
            i = b;
        }
        return rows;
    }

    private static boolean isImport(Row row, Set<Integer> l, Set<Integer> r, List<String> left, List<String> right) {
        return (l.contains(row.left) || r.contains(row.right))
            && (row.left == 0 || l.contains(row.left) || left.get(row.left - 1).isBlank())
            && (row.right == 0 || r.contains(row.right) || right.get(row.right - 1).isBlank());
    }

    private static boolean blank(Row row, List<String> left, List<String> right) {
        return (row.left == 0 || left.get(row.left - 1).isBlank()) && (row.right == 0 || right.get(row.right - 1).isBlank());
    }

    private static int count(Pattern p, String s) {
        Matcher m = p.matcher(s);
        int n = 0;
        while (m.find()) n++;
        return n;
    }
}
