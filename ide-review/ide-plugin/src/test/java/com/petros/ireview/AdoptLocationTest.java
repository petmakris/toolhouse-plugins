package com.petros.ireview;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The expected values come from Python: hashlib.sha1(...).hexdigest() and urllib.parse.quote(b, safe=""). */
class AdoptLocationTest {

    @Test void theKeyIsTheSha1OfTheCommonDir() {
        assertEquals("99452aed55938e4e7f25def623c96d94528751f2", AdoptLocation.key("/work/ledger/.git"));
        assertEquals("014542ef00322bee04477f996007636b12cd8f9f", AdoptLocation.key("/home/acme/src/shop/.git"));
    }

    @Test void theBranchIsQuotedAsPythonQuotesIt() {
        assertEquals("feature-acme", AdoptLocation.quote("feature-acme"));
        assertEquals("feat%2Facme%20limits", AdoptLocation.quote("feat/acme limits"));
        assertEquals("ai%2F%C3%BCber~x_y.z", AdoptLocation.quote("ai/über~x_y.z"));
        assertEquals("a%2Bb%26c", AdoptLocation.quote("a+b&c"));
    }

    @Test void theStateRootFollowsXdgStateHome() {
        Path home = Path.of("/home/acme");
        assertEquals(Path.of("/home/acme/.local/state/adopt"), AdoptLocation.stateRoot(Map.of(), home));
        assertEquals(Path.of("/home/acme/.local/state/adopt"),
            AdoptLocation.stateRoot(Map.of("XDG_STATE_HOME", ""), home));
        assertEquals(Path.of("/var/st/adopt"), AdoptLocation.stateRoot(Map.of("XDG_STATE_HOME", "/var/st"), home));
    }

    @Test void theCommonDirIsJoinedToTheRootAndNormalised() {
        assertEquals("/work/ledger/.git", AdoptLocation.commonDir("/work/ledger", ".git\n"));
        assertEquals("/work/ledger/.git", AdoptLocation.commonDir("/work/ledger-wt", "../ledger/.git"));
        assertEquals("/srv/main/.git", AdoptLocation.commonDir("/work/ledger", "/srv/main/.git"));
    }

    @Test void theFlowFolderJoinsRootKeyAndBranch() {
        assertEquals(Path.of("/s/adopt/99452aed55938e4e7f25def623c96d94528751f2/feat%2Facme"),
            AdoptLocation.flowDir(Path.of("/s/adopt"), "/work/ledger/.git", "feat/acme"));
    }

    @Test void theBranchComesFromHead() {
        assertEquals("feature-acme", AdoptLocation.branchFromHead("ref: refs/heads/feature-acme\n"));
        assertEquals("feat/acme", AdoptLocation.branchFromHead("ref: refs/heads/feat/acme"));
        assertNull(AdoptLocation.branchFromHead("3f2a91c0d1e2aa00000000000000000000000000\n"));
        assertNull(AdoptLocation.branchFromHead(null));
    }
}
