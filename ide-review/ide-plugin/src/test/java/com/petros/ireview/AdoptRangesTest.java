package com.petros.ireview;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AdoptRangesTest {

    private static AdoptState.Range r(int at, int lines, int removed) {
        return new AdoptState.Range(at, lines, removed);
    }

    @Test void newLinesBecomeA0BasedInclusiveSpan() {
        assertEquals(new AdoptRanges.Span(11, 13, false), AdoptRanges.span(r(12, 3, 1), 40));
        assertEquals(new AdoptRanges.Span(0, 0, false), AdoptRanges.span(r(1, 1, 0), 1));
    }

    @Test void aRangeRunningPastTheEndIsCut() {
        assertEquals(new AdoptRanges.Span(8, 9, false), AdoptRanges.span(r(9, 5, 0), 10));
    }

    @Test void aRangeStartingPastTheEndIsDropped() {
        assertNull(AdoptRanges.span(r(11, 2, 0), 10));
        assertEquals(List.of(new AdoptRanges.Span(0, 1, false)),
            AdoptRanges.spans(List.of(r(1, 2, 0), r(30, 1, 0)), 10));
    }

    @Test void aRemovalSitsOnTheLineItCameBefore() {
        assertEquals(new AdoptRanges.Span(4, 4, true), AdoptRanges.span(r(5, 0, 2), 10));
    }

    @Test void aRemovalAtTheEndSitsOnTheLastLine() {
        assertEquals(new AdoptRanges.Span(9, 9, true), AdoptRanges.span(r(11, 0, 3), 10));
    }

    @Test void anEmptyDocumentHasNoSpans() {
        assertNull(AdoptRanges.span(r(1, 3, 0), 0));
    }

    @Test void theFixtureRangesOfTheConflictedFile() {
        // src/ledger.py after step 2 has 14 lines (the conflict markers included).
        var spans = AdoptRanges.spans(List.of(r(1, 2, 0), r(4, 1, 0), r(7, 4, 0), r(13, 2, 0)), 14);
        assertEquals(List.of(new AdoptRanges.Span(0, 1, false), new AdoptRanges.Span(3, 3, false),
            new AdoptRanges.Span(6, 9, false), new AdoptRanges.Span(12, 13, false)), spans);
    }

    @Test void theKeysStopAtTheEnds() {
        assertEquals(-1, AdoptRanges.next(0, 0));
        assertEquals(0, AdoptRanges.next(-1, 3));
        assertEquals(1, AdoptRanges.next(0, 3));
        assertEquals(2, AdoptRanges.next(2, 3));
        assertEquals(0, AdoptRanges.prev(0, 3));
        assertEquals(1, AdoptRanges.prev(2, 3));
        assertEquals(-1, AdoptRanges.prev(0, 0));
    }

    @Test void theReasonWrapsAtSpaces() {
        assertEquals(List.of("The ledger is", "made with a", "mode."),
            AdoptHighlights.ReasonCard.wrap("The ledger is made with a mode.", 13));
        assertEquals(List.of("one", "two"), AdoptHighlights.ReasonCard.wrap("one\ntwo", 80));
    }
}
