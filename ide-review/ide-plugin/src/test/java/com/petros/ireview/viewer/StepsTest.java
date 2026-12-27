package com.petros.ireview.viewer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Stepping as the page's step, readOn and beyond do it. */
class StepsTest {
    @Test void stepsGoThroughTheChangesAndPastBothEnds() {
        assertEquals(0, Steps.next(-1, 3, 1));
        assertEquals(2, Steps.next(-1, 3, -1), "back from no change is the last change");
        assertEquals(Steps.AFTER_LAST, Steps.next(2, 3, 1));
        assertEquals(Steps.BEFORE_FIRST, Steps.next(0, 3, -1));
        assertEquals(Steps.AFTER_LAST, Steps.next(-1, 0, 1), "a file with no change goes on to the next file");
        assertEquals(Steps.BEFORE_FIRST, Steps.next(-1, 0, -1));
    }

    @Test void filesWhoseImportsAloneChangedArePassedOver() {
        boolean[] quiet = {false, true, true, false};
        assertEquals(3, Steps.beyond(quiet, 0, 1));
        assertEquals(0, Steps.beyond(quiet, 3, -1));
        assertEquals(4, Steps.beyond(quiet, 3, 1), "past the last file");
    }

    @Test void theNearestFileToReadIsFromHereOnElseFromTheTop() {
        boolean[] skip = {false, true, true, false, true};
        assertEquals(3, Steps.nearest(skip, 1));
        assertEquals(0, Steps.nearest(skip, 4), "none after: the first from the top");
        assertEquals(2, Steps.nearest(new boolean[]{true, true, true}, 2), "none at all: the place itself");
    }

    @Test void aLongChangeIsReadOnBeforeTheNextOne() {
        assertEquals(0, Steps.readOn(500, 500, 400), "its end is in view");
        assertEquals(108, Steps.readOn(600, 500, 400));
        assertEquals(340, Steps.readOn(2000, 500, 400), "at most most of a screen at a time");
        assertEquals(20, Steps.landing(100, 400));
        assertEquals(0, Steps.landing(10, 400));
    }

    @Test void startsAndEndsOfChangesLeaveImportsOut() {
        DiffModel m = DiffModel.of(Rows.splitLines("import a.B;\n\nint x;\nint y;\n"), Rows.splitLines("import a.C;\n\nint z;\nint y;\nint w;\n"),
            HunkEdit.lineDiff(Rows.splitLines("import a.B;\n\nint x;\nint y;\n"), Rows.splitLines("import a.C;\n\nint z;\nint y;\nint w;\n")), "java");
        assertEquals(java.util.List.of(2, 4), m.changes);
        assertEquals(2, Steps.end(m.rows, 2));
    }
}
