package com.petros.ireview;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Web assets bundled into the plugin jar and inlined into the JCEF document.
 *
 * Bundled rather than fetched from a CDN: the popup must highlight code with no
 * network access, and a CDN load would also be a remote request from the user's
 * IDE on every answer.
 *
 * Read once and cached — {@link SynthesisHtmlRenderer#toDocument} runs on every
 * synthesis update, and re-reading 127KB from the jar each time is pure waste.
 * Pure: no IntelliJ dependencies, so it is unit-testable.
 */
public final class SynthesisAssets {

    private static final String HIGHLIGHTER = read("/web/highlight.min.js");
    private static final String CODE_THEME_CSS = read("/web/code-theme/code.css");
    private static final String HLJS_MAP_CSS = read("/web/code-theme/hljs-map.css");
    private static final String CODE_THEME_VERSION = read("/web/code-theme/VERSION").trim();
    private static final Pattern CODE_VAR = Pattern.compile("(--code-[a-z-]+)\\s*:\\s*([^;]+);");

    /** Highlight.js (BSD-3-Clause), "common" build — see resources/web/README.md. */
    public static String highlighterScript() {
        return HIGHLIGHTER;
    }

    /** The vendored @petmakris/code-theme stylesheet: the --code-* variables and the bd-code classes. */
    public static String codeThemeCss() {
        return CODE_THEME_CSS;
    }

    /** highlight.js token classes bound to the --code-* variables. */
    public static String highlightMapCss() {
        return HLJS_MAP_CSS;
    }

    /** The code-theme version of the vendored copy (the VERSION file). */
    public static String codeThemeVersion() {
        return CODE_THEME_VERSION;
    }

    /**
     * The value of one code-theme variable, for a renderer whose CSS has no variables
     * (the Swing fallback's JEditorPane). Empty when the name is not in code.css.
     */
    public static String codeVar(String name) {
        for (Matcher m = CODE_VAR.matcher(CODE_THEME_CSS); m.find(); ) {
            if (m.group(1).equals(name)) return m.group(2).trim();
        }
        return "";
    }

    private static String read(String resource) {
        try (InputStream in = SynthesisAssets.class.getResourceAsStream(resource)) {
            if (in == null) return "";
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            // A missing asset degrades the popup to unhighlighted code; it must
            // never take the popup down with it.
            return "";
        }
    }

    private SynthesisAssets() {}
}
