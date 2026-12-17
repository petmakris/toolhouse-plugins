package com.petros.ireview;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AdoptCliTest {

    @Test void theCommandNamesTheRepositoryBeforeTheSubcommand() {
        assertEquals(List.of("/bin/webcompanion", "adopt", "-C", "/work/ledger", "next"),
            AdoptCli.adopt("/bin/webcompanion", "/work/ledger", "next"));
        assertEquals(List.of("wc", "adopt", "-C", "/r", "status", "--json"), AdoptCli.adopt("wc", "/r", "status", "--json"));
    }

    @Test void webcompanionIsFoundOnPathThenInLocalBin(@TempDir Path tmp) throws Exception {
        Path onPath = Files.createDirectories(tmp.resolve("p"));
        Path home = Files.createDirectories(tmp.resolve("home"));
        Path local = Files.createDirectories(home.resolve(".local/bin")).resolve("webcompanion");
        Files.writeString(local, "#!/bin/sh\n");
        local.toFile().setExecutable(true);
        assertEquals(local.toString(), AdoptCli.webcompanion(Map.of("PATH", onPath.toString()), home));
        Path first = onPath.resolve("webcompanion");
        Files.writeString(first, "#!/bin/sh\n");
        first.toFile().setExecutable(true);
        assertEquals(first.toString(), AdoptCli.webcompanion(Map.of("PATH", onPath.toString()), home));
    }

    @Test void theRepositoryOfAFolderGivesTheFlowFolder(@TempDir Path tmp) throws Exception {
        Path repo = tmp.toRealPath().resolve("ledger");
        Files.createDirectories(repo.resolve("src"));
        assertTrue(AdoptCli.run(List.of("git", "init", "-q", "-b", "feature-acme"), repo, 30).ok());
        AdoptCli.Repo r = AdoptCli.repo(repo.resolve("src"));
        assertNotNull(r);
        assertEquals(repo.toRealPath(), r.root().toRealPath());
        assertEquals(r.root().resolve(".git").toString(), r.commonDir());
        assertEquals("feature-acme", AdoptLocation.branchFromHead(Files.readString(r.gitDir().resolve("HEAD"))));
    }

    @Test void aFolderOutsideARepositoryHasNone(@TempDir Path tmp) {
        assertNull(AdoptCli.repo(tmp));
    }

    @Test void aMissingCommandIsAnExitOfMinusOne(@TempDir Path tmp) {
        AdoptCli.Result r = AdoptCli.run(List.of("no-such-command-xyz"), tmp, 5);
        assertEquals(-1, r.exit());
        assertTrue(r.said().contains("could not run"));
    }
}
