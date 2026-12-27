package com.petros.ireview.viewer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Runs git in a checkout, as push.py does: no optional locks, so reading a diff never writes the index. Never on the UI
 * thread.
 */
final class GitCli {
    private final Path root;

    GitCli(Path root) {
        this.root = root;
    }

    Path root() {
        return root;
    }

    byte[] run(String... args) throws IOException {
        return run(null, args);
    }

    String text(String... args) throws IOException {
        return new String(run(args), StandardCharsets.UTF_8).trim();
    }

    /** {@code input} goes to git's standard input. A failure throws with git's own words. */
    byte[] run(byte[] input, String... args) throws IOException {
        List<String> cmd = new ArrayList<>();
        cmd.add("git");
        cmd.add("-C");
        cmd.add(root.toString());
        cmd.addAll(List.of(args));
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.environment().put("GIT_OPTIONAL_LOCKS", "0");
        pb.environment().put("LC_ALL", "C");
        Process p = pb.start();
        Thread errReader;
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        errReader = new Thread(() -> copy(p.getErrorStream(), err), "git-stderr");
        errReader.setDaemon(true);
        errReader.start();
        if (input != null) {
            Thread writer = new Thread(() -> {
                try (OutputStream o = p.getOutputStream()) {
                    o.write(input);
                } catch (IOException ignored) {
                    // git ended early; its exit code says why
                }
            }, "git-stdin");
            writer.setDaemon(true);
            writer.start();
        } else {
            p.getOutputStream().close();
        }
        // A git that hangs (a stalled disk, a lock) is ended after a minute, also while its output is read.
        // Ending a process that already ended does nothing.
        java.util.concurrent.CompletableFuture.delayedExecutor(60, TimeUnit.SECONDS).execute(p::destroyForcibly);
        byte[] out = p.getInputStream().readAllBytes();
        try {
            if (!p.waitFor(60, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IOException("git " + args[0] + " did not end");
            }
            errReader.join(2000);
        } catch (InterruptedException e) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
        if (p.exitValue() != 0) {
            throw new IOException("git " + args[0] + ": " + err.toString(StandardCharsets.UTF_8).trim());
        }
        return out;
    }

    /** The contents of {@code <rev>:<path>} for each path, one git process for all; a missing one is absent. */
    Map<String, byte[]> show(String rev, List<String> paths) throws IOException {
        Map<String, byte[]> out = new LinkedHashMap<>();
        if (paths.isEmpty()) return out;
        StringBuilder in = new StringBuilder();
        for (String p : paths) in.append(rev).append(':').append(p).append('\n');
        byte[] all = run(in.toString().getBytes(StandardCharsets.UTF_8), "cat-file", "--batch");
        int at = 0;
        for (String p : paths) {
            int nl = indexOf(all, (byte) '\n', at);
            if (nl < 0) break;
            String head = new String(all, at, nl - at, StandardCharsets.UTF_8);
            at = nl + 1;
            String[] parts = head.split(" ");
            if (parts.length < 3 || head.endsWith(" missing")) continue;
            int size = Integer.parseInt(parts[2]);
            byte[] body = new byte[size];
            System.arraycopy(all, at, body, 0, size);
            at += size + 1;
            if ("blob".equals(parts[1])) out.put(p, body);
        }
        return out;
    }

    /** {@code git diff -z --name-status} rows: {status letter, old path, path}. */
    static List<String[]> nameStatus(byte[] raw) {
        String[] parts = new String(raw, StandardCharsets.UTF_8).split("\0");
        List<String[]> out = new ArrayList<>();
        int i = 0;
        while (i < parts.length && !parts[i].isEmpty()) {
            String status = parts[i].substring(0, 1);
            if (status.equals("R") || status.equals("C")) {
                if (i + 2 >= parts.length) break;
                out.add(new String[]{status, parts[i + 1], parts[i + 2]});
                i += 3;
            } else {
                if (i + 1 >= parts.length) break;
                out.add(new String[]{status, parts[i + 1], parts[i + 1]});
                i += 2;
            }
        }
        return out;
    }

    private static int indexOf(byte[] b, byte x, int from) {
        for (int i = from; i < b.length; i++) if (b[i] == x) return i;
        return -1;
    }

    private static void copy(InputStream in, ByteArrayOutputStream out) {
        try {
            in.transferTo(out);
        } catch (IOException ignored) {
            // the process ended
        }
    }
}
