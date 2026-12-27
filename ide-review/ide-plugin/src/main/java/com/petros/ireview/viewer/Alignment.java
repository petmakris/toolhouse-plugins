package com.petros.ireview.viewer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The blank space each side needs so that equal lines stand beside each other: where one side has no line, under a
 * closed block of imports, and beside a component that stands under a line of the other side.
 */
public final class Alignment {
    /**
     * Space under line {@code line} of {@code side} (0: above its first line). {@code blank} pixels stand for lines the
     * other side has and are drawn hatched; {@code space} pixels stand beside a component and are drawn plain, first.
     */
    public record Pad(Side side, int line, int space, int blank) {
        public int height() {
            return space + blank;
        }
    }

    /** The height of what stands under a line besides the line itself; line 0 is above the first line. */
    public interface Extra {
        int under(Side side, int line);

        Extra NONE = (side, line) -> 0;
    }

    private Alignment() {}

    /**
     * @param open the first rows of the blocks of imports that are open; a closed block is one line on each side that
     *             has lines in it
     */
    public static List<Pad> pads(DiffModel model, Set<Integer> open, int lineHeight, Extra extra) {
        Map<Long, int[]> pads = new LinkedHashMap<>();
        List<Row> rows = model.rows;
        // What stands above the first line of a side (line 0) is matched first.
        long yl = extra.under(Side.LEFT, 0), yr = extra.under(Side.RIGHT, 0);
        if (yl != yr) {
            if (yl > yr) add(pads, Side.RIGHT, 0, (int) (yl - yr), 0);
            else add(pads, Side.LEFT, 0, (int) (yr - yl), 0);
            yl = yr = Math.max(yl, yr);
        }
        int lastL = 0, lastR = 0;
        for (int i = 0; i < rows.size(); ) {
            Row row = rows.get(i);
            boolean hiddenBlock = row.fold == i && !open.contains(i);
            if (hiddenBlock) {
                int j = i;
                while (j + 1 < rows.size() && rows.get(j + 1).fold == i) j++;
                int[] l = model.linesIn(Side.LEFT, i, j), r = model.linesIn(Side.RIGHT, i, j);
                if (l != null) { yl += lineHeight; lastL = l[1]; }
                if (r != null) { yr += lineHeight; lastR = r[1]; }
                i = j + 1;
            } else {
                int spaceL = 0, spaceR = 0;
                if (row.left > 0) { spaceL = extra.under(Side.LEFT, row.left); yl += lineHeight + spaceL; lastL = row.left; }
                if (row.right > 0) { spaceR = extra.under(Side.RIGHT, row.right); yr += lineHeight + spaceR; lastR = row.right; }
                // A component's height is matched by plain space under the other side's line of the same row.
                if (row.left > 0 && row.right > 0 && spaceL != spaceR) {
                    int d = Math.abs(spaceL - spaceR);
                    if (spaceL > spaceR) { add(pads, Side.RIGHT, lastR, d, 0); yr += d; }
                    else { add(pads, Side.LEFT, lastL, d, 0); yl += d; }
                }
                i++;
            }
            if (yl < yr) { add(pads, Side.LEFT, lastL, 0, (int) (yr - yl)); yl = yr; }
            else if (yr < yl) { add(pads, Side.RIGHT, lastR, 0, (int) (yl - yr)); yr = yl; }
        }
        List<Pad> out = new ArrayList<>(pads.size());
        for (Map.Entry<Long, int[]> e : pads.entrySet()) {
            Side side = (e.getKey() & 1) == 0 ? Side.LEFT : Side.RIGHT;
            out.add(new Pad(side, (int) (e.getKey() >> 1), e.getValue()[0], e.getValue()[1]));
        }
        return out;
    }

    private static void add(Map<Long, int[]> pads, Side side, int line, int space, int blank) {
        int[] p = pads.computeIfAbsent(((long) line << 1) | (side == Side.LEFT ? 0 : 1), k -> new int[2]);
        p[0] += space;
        p[1] += blank;
    }
}
