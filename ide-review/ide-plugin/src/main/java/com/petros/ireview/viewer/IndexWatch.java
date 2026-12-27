package com.petros.ireview.viewer;

import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;

/**
 * Calls back when git writes the index or HEAD of a checkout: something was staged, committed or checked out. The IDE's
 * own file watcher reads a change made in a terminal only when its window gets the focus, so the Unstaged view would
 * keep a file just staged until then. No IntelliJ imports.
 */
final class IndexWatch implements AutoCloseable {
    private final WatchService service;

    /** {@code gitDir} is the checkout's own git folder ({@code git rev-parse --absolute-git-dir}). */
    IndexWatch(Path gitDir, Runnable onChange) throws IOException {
        service = FileSystems.getDefault().newWatchService();
        try {
            gitDir.register(service, StandardWatchEventKinds.ENTRY_CREATE, StandardWatchEventKinds.ENTRY_MODIFY);
        } catch (IOException | RuntimeException e) {
            service.close();
            throw e;
        }
        Thread t = new Thread(() -> run(onChange), "ide-review diff viewer index watch");
        t.setDaemon(true);
        t.start();
    }

    private void run(Runnable onChange) {
        try {
            while (true) {
                WatchKey key = service.take();
                boolean ours = false;
                for (WatchEvent<?> e : key.pollEvents()) {
                    // git writes index.lock and renames it to index: the rename is the event that counts.
                    // Events lost to an overflow may have held one.
                    String name = String.valueOf(e.context());
                    if (e.kind() == StandardWatchEventKinds.OVERFLOW || name.equals("index") || name.equals("HEAD")) ours = true;
                }
                key.reset();
                if (ours) onChange.run();
            }
        } catch (InterruptedException | ClosedWatchServiceException e) {
            // closed with the source
        }
    }

    @Override public void close() throws IOException {
        service.close();
    }
}
