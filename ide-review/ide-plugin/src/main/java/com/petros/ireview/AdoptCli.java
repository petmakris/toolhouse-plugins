package com.petros.ireview;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Runs {@code webcompanion adopt -C <root> ...} and the read-only git commands the plugin
 * needs. The plugin changes an adoption only through this command: it never writes the
 * git index, never commits and writes no ref. No IntelliJ imports.
 */
public final class AdoptCli {

    public record Result(int exit, String out, String err) {
        public boolean ok() { return exit == 0; }
        /** What the command said, stderr after stdout, for the panel. */
        public String said() {
            String both = (out.strip() + "\n" + err.strip()).strip();
            return both.isEmpty() ? "exit " + exit : both;
        }
    }

    private AdoptCli() {}

    /**
     * The {@code webcompanion} command: from PATH, else the folders a user install puts it in.
     * An IDE started from the desktop often has a shorter PATH than a terminal.
     */
    public static String webcompanion(Map<String, String> env, Path home) {
        List<Path> dirs = new ArrayList<>();
        String path = env.getOrDefault("PATH", "");
        for (String d : path.split(File.pathSeparator)) if (!d.isEmpty()) dirs.add(Path.of(d));
        dirs.add(home.resolve(".local/bin"));
        dirs.add(Path.of("/opt/homebrew/bin"));
        dirs.add(Path.of("/usr/local/bin"));
        for (Path d : dirs) {
            Path exe = d.resolve("webcompanion");
            if (Files.isExecutable(exe)) return exe.toString();
        }
        return "webcompanion";
    }

    /** {@code webcompanion adopt -C root args...}. */
    public static List<String> adopt(String exe, String root, String... args) {
        List<String> cmd = new ArrayList<>(List.of(exe, "adopt", "-C", root));
        cmd.addAll(List.of(args));
        return cmd;
    }

    public static Result run(List<String> command, Path dir, long timeoutSeconds) {
        try {
            ProcessBuilder pb = new ProcessBuilder(command).directory(dir.toFile());
            // Read-only git calls must not take the index lock either.
            pb.environment().put("GIT_OPTIONAL_LOCKS", "0");
            Process p = pb.start();
            p.getOutputStream().close();
            var out = new java.io.ByteArrayOutputStream();
            var err = new java.io.ByteArrayOutputStream();
            Thread t1 = new Thread(() -> copy(p.getInputStream(), out));
            Thread t2 = new Thread(() -> copy(p.getErrorStream(), err));
            t1.start();
            t2.start();
            if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return new Result(-1, "", String.join(" ", command) + ": no answer in " + timeoutSeconds + " s");
            }
            t1.join();
            t2.join();
            return new Result(p.exitValue(), out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            return new Result(-1, "", "could not run " + command.get(0) + ": " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(-1, "", "interrupted");
        }
    }

    private static void copy(java.io.InputStream in, java.io.OutputStream out) {
        try (in) {
            in.transferTo(out);
        } catch (IOException ignored) {
            // the process ended; what was read stays
        }
    }

    /** The repository a folder is in: its root, git dir and common dir, or null outside a repository. */
    public record Repo(Path root, Path gitDir, String commonDir) {}

    public static Repo repo(Path folder) {
        Result top = run(List.of("git", "rev-parse", "--show-toplevel"), folder, 10);
        if (!top.ok()) return null;
        Path root = Path.of(top.out().trim());
        Result dirs = run(List.of("git", "rev-parse", "--git-dir", "--git-common-dir"), root, 10);
        if (!dirs.ok()) return null;
        String[] lines = dirs.out().trim().split("\n");
        if (lines.length < 2) return null;
        return new Repo(root, root.resolve(lines[0].trim()).normalize(),
            AdoptLocation.commonDir(root.toString(), lines[1]));
    }
}
