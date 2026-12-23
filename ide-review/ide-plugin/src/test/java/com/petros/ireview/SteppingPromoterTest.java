package com.petros.ireview;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SteppingPromoterTest {
    private static final String STEP = WalkthroughActions.NEXT_ID, DIFF = "NextDiff", FOUND = "NextOccurence", CHANGE = "VcsShowNextChangeMarker";
    private static final List<String> KEY = List.of(CHANGE, FOUND, "Other", STEP, DIFF);

    @Test void inAnEditorADiffGoesFirstThenTheWalkthrough() {
        assertEquals(List.of(DIFF, STEP, FOUND, CHANGE), SteppingPromoter.order(KEY, false, false));
    }

    @Test void inAListOfResultsTheListGoesFirst() {
        assertEquals(List.of(FOUND, DIFF, STEP, CHANGE), SteppingPromoter.order(KEY, true, true));
    }

    @Test void adoptModeKeepsItsKeysInADiff() {
        assertEquals(List.of(STEP, DIFF, FOUND, CHANGE), SteppingPromoter.order(KEY, false, true));
    }

    @Test void aKeyWithoutAWalkthroughStepStaysAsTheIdeHasIt() {
        assertEquals(List.of(), SteppingPromoter.order(List.of("StepInto", DIFF), false, false));
    }
}
