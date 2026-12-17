package com.petros.ireview;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;

/**
 * Where {@code webcompanion adopt} keeps the state of a branch's adoption:
 * {@code ${XDG_STATE_HOME:-~/.local/state}/adopt/<sha1 of the git common dir>/<branch, URL-quoted>/}.
 * The same rule as {@code Flow.__init__} in webcompanion's {@code adopt.py}; the
 * tests pin the key and the quoting against values Python gives. No IntelliJ imports.
 */
public final class AdoptLocation {

    private AdoptLocation() {}

    /** {@code ${XDG_STATE_HOME:-~/.local/state}/adopt}. */
    public static Path stateRoot(Map<String, String> env, Path home) {
        String xdg = env.get("XDG_STATE_HOME");
        Path base = xdg != null && !xdg.isEmpty() ? Path.of(xdg) : home.resolve(".local").resolve("state");
        return base.resolve("adopt");
    }

    /** The common dir as Python's {@code os.path.normpath(os.path.join(root, out))} gives it. */
    public static String commonDir(String root, String gitCommonDirOutput) {
        return Path.of(root).resolve(gitCommonDirOutput.trim()).normalize().toString();
    }

    /** The sha1 of the common dir's path, in hex: the folder of one repository's flows. */
    public static String key(String commonDir) {
        try {
            byte[] sum = MessageDigest.getInstance("SHA-1").digest(commonDir.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : sum) hex.append(String.format("%02x", b & 0xff));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Python's {@code urllib.parse.quote(s, safe="")}: only letters, digits and {@code _.-~} stay. */
    public static String quote(String s) {
        StringBuilder out = new StringBuilder();
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            boolean keep = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                || c == '_' || c == '.' || c == '-' || c == '~';
            if (keep) out.append((char) c);
            else out.append('%').append(String.format("%02X", c));
        }
        return out.toString();
    }

    public static Path flowDir(Path stateRoot, String commonDir, String branch) {
        return stateRoot.resolve(key(commonDir)).resolve(quote(branch));
    }

    /** The branch a {@code HEAD} file names, or null when HEAD is detached. */
    public static String branchFromHead(String headFile) {
        String line = headFile == null ? "" : headFile.trim();
        String prefix = "ref: refs/heads/";
        return line.startsWith(prefix) ? line.substring(prefix.length()) : null;
    }
}
