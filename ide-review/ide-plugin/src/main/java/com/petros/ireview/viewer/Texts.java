package com.petros.ireview.viewer;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What can be shown as text, and what a file is for its icon, as push.py's {@code text_of} and {@code kind} say. */
public final class Texts {
    /** A file over this is listed and not shown. */
    public static final int MAX_TEXT = 900_000;

    private static final Pattern TYPE = Pattern.compile(
        "^(?:(?:public|protected|private|internal|abstract|final|sealed|non-sealed|static|strictfp|open|data)\\s+)*"
            + "(class|interface|enum|record|@interface|object)\\s+\\w", Pattern.MULTILINE);

    private Texts() {}

    /** Null for what cannot be shown as text: a NUL in its first 8000 bytes, or too large. Line ends become \n. */
    public static String of(byte[] data) {
        if (data.length > MAX_TEXT) return null;
        for (int i = 0; i < Math.min(8000, data.length); i++) if (data[i] == 0) return null;
        String text = new String(data, StandardCharsets.UTF_8);
        // The IDE's document drops a byte order mark; so does the old side, or its first line would differ.
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    /** A Java or Kotlin type's kind (class, interface, enum, record, annotation), else the language. */
    public static String kind(String path, String text) {
        String lang = ImportRules.language(path);
        if (lang.equals("java") || lang.equals("kotlin")) {
            Matcher m = TYPE.matcher(text == null ? "" : text);
            if (!m.find()) return "class";
            return switch (m.group(1)) {
                case "@interface" -> "annotation";
                case "object" -> "class";
                default -> m.group(1);
            };
        }
        return lang;
    }

    /** The lines joined with a newline after each, so that two texts differ only where their lines do. */
    static String joined(List<String> lines) {
        StringBuilder b = new StringBuilder();
        for (String l : lines) b.append(l).append('\n');
        return b.toString();
    }
}
