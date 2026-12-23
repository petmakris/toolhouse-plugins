package com.petros.ireview;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;

class AdoptWatchTest {

    @TempDir Path root;

    /** The way the command writes: a temporary file beside it, then a rename over it. */
    private static void write(Path file, String text) throws Exception {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, text);
        Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void called(Semaphore calls) throws Exception {
        assertTrue(calls.tryAcquire(30, TimeUnit.SECONDS), "no call after the change");
        // One write can be several events: let them all arrive before the next change.
        while (calls.tryAcquire(500, TimeUnit.MILLISECONDS)) { }
    }

    @Test void aRenameOverCurrentJsonCallsBack() throws Exception {
        Path flow = Files.createDirectories(root.resolve("key/feature-acme"));
        write(flow.resolve("current.json"), "1");
        Semaphore calls = new Semaphore(0);
        try (AdoptWatch w = new AdoptWatch(root, root.resolve("key"), calls::release)) {
            write(flow.resolve("current.json"), "2");
            called(calls);
            write(flow.resolve("current.json"), "3");
            called(calls);
        }
    }

    @Test void aFlowThatStartsLaterIsFollowed() throws Exception {
        Semaphore calls = new Semaphore(0);
        try (AdoptWatch w = new AdoptWatch(root, root.resolve("key"), calls::release)) {
            Path flow = Files.createDirectories(root.resolve("key/feature-acme"));
            called(calls);
            write(flow.resolve("current.json"), "1");
            called(calls);
        }
    }
}
