package com.petros.ireview;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The fixtures in {@code resources/adopt} are the files {@code webcompanion adopt} wrote for a demo
 * repository: step 1 brings a new file, step 2 conflicts with the user's own edit.
 */
class AdoptStateTest {

    private static String fixture(String name) throws Exception {
        try (var in = AdoptStateTest.class.getResourceAsStream("/adopt/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test void readsTheStepsAndTheirStates() throws Exception {
        AdoptState s = AdoptState.parse(fixture("state.json"), fixture("current.json"));
        assertNotNull(s);
        assertEquals("feature-ai-acme", s.source());
        assertEquals("feature-acme", s.branch());
        assertEquals(2, s.count());
        assertEquals("The mode", s.steps().get(0).name());
        assertEquals(AdoptState.StepState.APPLIED, s.steps().get(0).state());
        assertEquals(AdoptState.StepState.CONFLICT, s.steps().get(1).state());
        assertNull(s.next());
    }

    @Test void readsTheCurrentStepItsFilesAndTheSnapshots() throws Exception {
        AdoptState s = AdoptState.parse(fixture("state.json"), fixture("current.json"));
        assertEquals(2, s.current().step());
        assertEquals("The ledger keeps a mode", s.currentStep().name());
        AdoptState.FileChange f = s.current().files().get(0);
        assertEquals("src/ledger.py", f.path());
        assertEquals("conflict", f.result());
        assertEquals(List.of(new AdoptState.Range(1, 2, 0), new AdoptState.Range(4, 1, 0),
            new AdoptState.Range(7, 4, 0), new AdoptState.Range(13, 2, 0)), f.ranges());
        assertTrue(f.needsMerge());
        assertTrue(f.base().endsWith("/replay/49c1446ae148ae51e8a39170de40963d5a048772804b5251769f3d7e4e98861b"));
        assertTrue(f.ours().contains("/replay/fc65454e"));
        assertTrue(f.theirs().contains("/replay/56634e65"));
        assertEquals(1, s.openConflicts().size());
        assertEquals(4, s.units().size());
        assertEquals(new AdoptState.Unit(0, 3), s.units().get(3));
    }

    @Test void aResolvedConflictNeedsNoMerge() throws Exception {
        String current = fixture("current.json").replace("\"open\": true", "\"open\": false");
        AdoptState s = AdoptState.parse(fixture("state.json"), current);
        assertFalse(s.current().files().get(0).needsMerge());
        assertTrue(s.openConflicts().isEmpty());
    }

    @Test void declinedAndPendingSteps() {
        String state = """
            {"v":1,"repo":"/work/ledger","branch":"feature-acme","source":"feature-ai-acme","stopped":false,
             "steps":[{"name":"A","why":"a","then":""},{"name":"B","why":"b","then":""},
                      {"name":"C","why":"c","then":""},{"name":"D","why":"d","then":""}],
             "applied":[{"from":1,"to":2,"files":[]}],
             "declined":[{"step":3,"path":null},{"step":4,"path":"logo.bin"}],
             "conflicts":[]}
            """;
        AdoptState s = AdoptState.parse(state, null);
        assertEquals(AdoptState.StepState.APPLIED, s.steps().get(0).state());
        assertEquals(AdoptState.StepState.APPLIED, s.steps().get(1).state());
        assertEquals(AdoptState.StepState.DECLINED, s.steps().get(2).state());
        assertEquals(AdoptState.StepState.PENDING, s.steps().get(3).state());
        assertEquals(List.of("logo.bin"), s.steps().get(3).declinedPaths());
        assertEquals(4, s.next());
        assertEquals(0, s.current().step());
        assertNull(s.currentStep());
        assertTrue(s.units().isEmpty());
    }

    @Test void aStoppedFlowIsNoFlow() {
        assertNull(AdoptState.parse("{\"stopped\":true,\"steps\":[]}", null));
    }

    @Test void aBinaryConflictIsNotOfferedTheMerge() {
        String current = """
            {"v":1,"step":1,"from":1,"name":"Logo","why":"w","files":[
              {"path":"logo.bin","result":"binary","ranges":[],"conflict":"binary","open":true,
               "base":"/r/b","ours":"/r/o","theirs":"/r/t"}],"next":null}
            """;
        AdoptState s = AdoptState.parse("{\"steps\":[{\"name\":\"Logo\"}],\"applied\":[{\"from\":1,\"to\":1}]}", current);
        assertFalse(s.current().files().get(0).needsMerge());
        assertTrue(s.openConflicts().isEmpty());
    }
}
