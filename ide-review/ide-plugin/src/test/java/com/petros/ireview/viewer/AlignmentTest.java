package com.petros.ireview.viewer;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Equal lines stand at the same height on both sides, whatever is folded, missing or put under a line. */
class AlignmentTest {
    private static final int H = 17;

    /** The top of every visible line of a side, with the pads, the components and the closed blocks. */
    private static Map<Integer, Long> tops(DiffModel m, Side side, List<Alignment.Pad> pads, Set<Integer> open, Alignment.Extra extra) {
        Map<Integer, Integer> padUnder = new HashMap<>();
        for (Alignment.Pad p : pads) if (p.side() == side) padUnder.merge(p.line(), p.height(), Integer::sum);
        Map<Integer, Long> out = new HashMap<>();
        long y = padUnder.getOrDefault(0, 0);
        List<String> lines = m.lines(side);
        Set<Integer> hidden = new java.util.HashSet<>(), closed = new java.util.HashSet<>();
        for (int[] b : m.importBlocks()) {
            if (open.contains(b[0])) continue;
            int[] in = m.linesIn(side, b[0], b[1]);
            if (in != null) for (int l = in[0]; l <= in[1]; l++) { closed.add(l); if (l > in[0]) hidden.add(l); }
        }
        for (int line = 1; line <= lines.size(); line++) {
            if (hidden.contains(line)) continue;
            out.put(line, y);
            // What stands under a line of a closed block is not shown: the viewer opens a block that has some.
            y += H + (closed.contains(line) ? 0 : extra.under(side, line));
            // A closed block is one line; the space under it hangs under its last line.
            int last = line;
            while (hidden.contains(last + 1)) last++;
            y += padUnder.getOrDefault(last, 0);
        }
        return out;
    }

    private static void assertAligned(DiffModel m, Set<Integer> open, Alignment.Extra extra) {
        List<Alignment.Pad> pads = Alignment.pads(m, open, H, extra);
        Map<Integer, Long> l = tops(m, Side.LEFT, pads, open, extra), r = tops(m, Side.RIGHT, pads, open, extra);
        for (Row row : m.rows) {
            if (row.left > 0 && row.right > 0 && l.containsKey(row.left) && r.containsKey(row.right)) {
                assertEquals(l.get(row.left), r.get(row.right), "row " + row);
            }
        }
        for (Alignment.Pad p : pads) assertTrue(p.height() > 0);
    }

    private static DiffModel model(String a, String b, String lang) {
        List<String> l = Rows.splitLines(a), r = Rows.splitLines(b);
        return DiffModel.of(l, r, HunkEdit.lineDiff(l, r), lang);
    }

    @Test void missingLinesAreHatchedSpaceUnderTheLineBefore() {
        DiffModel m = model("a\nb\nc\n", "a\nx\ny\nb\nc\nd\n", "");
        List<Alignment.Pad> pads = Alignment.pads(m, Set.of(), H, Alignment.Extra.NONE);
        assertEquals(List.of(new Alignment.Pad(Side.LEFT, 1, 0, 2 * H), new Alignment.Pad(Side.LEFT, 3, 0, H)), pads);
        assertAligned(m, Set.of(), Alignment.Extra.NONE);
    }

    @Test void linesAddedAtTheTopHangAboveTheFirstLine() {
        DiffModel m = model("x\ny\n", "new\nx\ny\n", "");
        assertEquals(List.of(new Alignment.Pad(Side.LEFT, 0, 0, H)), Alignment.pads(m, Set.of(), H, Alignment.Extra.NONE));
    }

    @Test void aClosedBlockOfImportsIsOneLineOnEachSide() {
        String a = "package a;\n\nimport x.A;\n\nclass B {}\n", b = "package a;\n\nimport x.A;\nimport x.C;\nimport x.D;\n\nclass B {}\n";
        DiffModel m = model(a, b, "java");
        assertEquals(List.of(), Alignment.pads(m, Set.of(), H, Alignment.Extra.NONE), "both sides have imports: one line each");
        int block = m.importBlocks().get(0)[0];
        assertEquals(List.of(new Alignment.Pad(Side.LEFT, 3, 0, 2 * H)), Alignment.pads(m, Set.of(block), H, Alignment.Extra.NONE));
        assertAligned(m, Set.of(), Alignment.Extra.NONE);
        assertAligned(m, Set.of(block), Alignment.Extra.NONE);
    }

    @Test void theFirstImportsOfAFileStandBesideHatchedSpace() {
        DiffModel m = model("package a;\n\nclass B {}\n", "package a;\n\nimport x.A;\nimport x.C;\n\nclass B {}\n", "java");
        // One line for the closed block and one for the blank line after it, which stays visible.
        assertEquals(List.of(new Alignment.Pad(Side.LEFT, 2, 0, 2 * H)), Alignment.pads(m, Set.of(), H, Alignment.Extra.NONE));
        assertAligned(m, Set.of(), Alignment.Extra.NONE);
    }

    @Test void aComponentUnderALineGetsPlainSpaceOnTheOtherSide() {
        DiffModel m = model("a\nb\nc\n", "a\nb\nc\n", "");
        Alignment.Extra talk = (side, line) -> side == Side.LEFT && line == 2 ? 90 : 0;
        assertEquals(List.of(new Alignment.Pad(Side.RIGHT, 2, 90, 0)), Alignment.pads(m, Set.of(), H, talk));
        assertAligned(m, Set.of(), talk);
    }

    @Test void randomTextsStayAligned() {
        Random rnd = new Random(7);
        for (int round = 0; round < 300; round++) {
            List<String> a = new ArrayList<>(), b = new ArrayList<>();
            for (int i = 0, n = rnd.nextInt(30); i < n; i++) a.add(word(rnd));
            for (int i = 0, n = rnd.nextInt(30); i < n; i++) b.add(rnd.nextInt(3) == 0 || a.isEmpty() ? word(rnd) : a.get(rnd.nextInt(a.size())));
            DiffModel m = DiffModel.of(a, b, HunkEdit.lineDiff(a, b), "java");
            Map<String, Integer> talks = new HashMap<>();
            for (int k = 0; k < 3; k++) {
                Side s = rnd.nextBoolean() ? Side.LEFT : Side.RIGHT;
                if (!m.lines(s).isEmpty()) talks.put(s + ":" + (1 + rnd.nextInt(m.lines(s).size())), 20 + rnd.nextInt(100));
            }
            Alignment.Extra extra = (side, line) -> talks.getOrDefault(side + ":" + line, 0);
            assertAligned(m, Set.of(), extra);
            Set<Integer> all = new java.util.HashSet<>();
            for (int[] blk : m.importBlocks()) all.add(blk[0]);
            assertAligned(m, all, extra);
        }
    }

    private static String word(Random rnd) {
        String[] w = {"import a.B;", "", "int x;", "return y;", "import c.D;", "}", "void f() {", "  call();"};
        return w[rnd.nextInt(w.length)];
    }
}
