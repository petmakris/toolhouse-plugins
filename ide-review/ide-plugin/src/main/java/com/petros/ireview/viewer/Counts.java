package com.petros.ireview.viewer;

import java.util.List;

/**
 * A file's added and removed lines without its imports, as the page's {@code count} and push.py's
 * {@code without_imports} give them. A quiet file changed only its imports: the tree dims it and stepping passes it over.
 */
public record Counts(int added, int removed, boolean quiet) {
    public static Counts of(List<Row> rows) {
        int add = 0, gone = 0;
        boolean any = false, changed = false;
        for (Row r : rows) {
            if (r.type != Row.Type.SAME) any = true;
            if (!r.isChange()) continue;
            changed = true;
            if (r.right > 0) add++;
            if (r.left > 0) gone++;
        }
        return new Counts(add, gone, !changed && any);
    }
}
