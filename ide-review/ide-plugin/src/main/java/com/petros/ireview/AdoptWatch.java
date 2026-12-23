package com.petros.ireview;

import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.HashSet;
import java.util.Set;

/**
 * Calls back when a file of the branch's flow changes: {@code state.json} and {@code current.json}
 * under {@code <state root>/<repository key>/<branch>/}. The IDE's own file watcher only marks a
 * changed file and reads it at the next refresh, which comes when the IDE window gets the focus, so
 * a step brought in from a terminal beside the IDE would not show. This one has no such wait.
 *
 * <p>The folders may not exist yet: a flow that starts later is found through the folder above it.
 * No IntelliJ imports.
 */
final class AdoptWatch implements AutoCloseable {

    private final Path root;
    private final Path repoDir;
    private final Runnable onChange;
    private final WatchService service;

    /** {@code root} must exist; {@code repoDir} is the repository's folder in it. */
    AdoptWatch(Path root, Path repoDir, Runnable onChange) throws IOException {
        this.root = root;
        this.repoDir = repoDir;
        this.onChange = onChange;
        this.service = FileSystems.getDefault().newWatchService();
        register();
        Thread t = new Thread(this::run, "ide-review adopt watch");
        t.setDaemon(true);
        t.start();
    }

    /** Watches the root, the repository's folder and each of its flows. A folder watched already stays as it is. */
    private void register() throws IOException {
        Set<Path> dirs = new HashSet<>();
        dirs.add(root);
        if (Files.isDirectory(repoDir)) {
            dirs.add(repoDir);
            try (var flows = Files.newDirectoryStream(repoDir, Files::isDirectory)) {
                flows.forEach(dirs::add);
            }
        }
        for (Path d : dirs) {
            d.register(service, StandardWatchEventKinds.ENTRY_CREATE, StandardWatchEventKinds.ENTRY_MODIFY,
                StandardWatchEventKinds.ENTRY_DELETE);
        }
    }

    private void run() {
        try {
            while (true) {
                WatchKey key = service.take();
                key.pollEvents();
                key.reset();
                try {
                    // Registered before the callback reads: a file written in a folder made just now is
                    // either read by the callback or an event of its own.
                    register();
                } catch (IOException e) {
                    // a flow's folder went while it was listed; its removal is an event too
                }
                onChange.run();
            }
        } catch (InterruptedException | ClosedWatchServiceException e) {
            // closed with the project
        }
    }

    @Override public void close() throws IOException {
        service.close();
    }
}
