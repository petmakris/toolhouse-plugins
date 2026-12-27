package com.petros.ireview.viewer;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Which lines import something, by language. The rules are /web-diff's {@code static/imports.json}, which the build copies
 * into the jar, so the page, push.py and the viewer read one file.
 */
public final class ImportRules {
    /** {@code start} begins a statement; it ends on the first line where brackets are closed and {@code has} was seen. */
    public record Rule(Pattern start, Pattern has) {}

    private static final Map<String, Rule> RULES = load();

    /** The languages of push.py's {@code LANGS} that have an import rule; {@code rows_cases.json} keeps the two equal. */
    private static final Map<String, String> BY_EXTENSION = Map.ofEntries(
        Map.entry("java", "java"), Map.entry("kt", "kotlin"), Map.entry("kts", "kotlin"), Map.entry("groovy", "groovy"),
        Map.entry("gradle", "groovy"), Map.entry("scala", "scala"), Map.entry("ts", "typescript"), Map.entry("mts", "typescript"),
        Map.entry("tsx", "tsx"), Map.entry("js", "javascript"), Map.entry("mjs", "javascript"), Map.entry("cjs", "javascript"),
        Map.entry("jsx", "jsx"), Map.entry("vue", "vue"), Map.entry("py", "python"), Map.entry("go", "go"), Map.entry("rs", "rust"),
        Map.entry("c", "c"), Map.entry("h", "c"), Map.entry("cpp", "cpp"), Map.entry("hpp", "cpp"), Map.entry("cs", "csharp"),
        Map.entry("swift", "swift"), Map.entry("php", "php"), Map.entry("proto", "proto"), Map.entry("scss", "scss"));

    private ImportRules() {}

    public static Rule of(String language) {
        return language == null ? null : RULES.get(language);
    }

    /** The language of a path as push.py names it, or "" when it has no import rule. */
    public static String language(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        int dot = name.lastIndexOf('.');
        if (dot < 0) return "";
        return BY_EXTENSION.getOrDefault(name.substring(dot + 1).toLowerCase(Locale.ROOT), "");
    }

    private static Map<String, Rule> load() {
        try (InputStream in = ImportRules.class.getResourceAsStream("imports.json")) {
            if (in == null) throw new IllegalStateException("imports.json is not in the jar");
            JsonObject all = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            Map<String, Rule> out = new HashMap<>();
            for (String lang : all.keySet()) {
                JsonObject r = all.getAsJsonObject(lang);
                out.put(lang, new Rule(Pattern.compile(r.get("start").getAsString()),
                    Pattern.compile(r.has("has") ? r.get("has").getAsString() : "")));
            }
            return Map.copyOf(out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
