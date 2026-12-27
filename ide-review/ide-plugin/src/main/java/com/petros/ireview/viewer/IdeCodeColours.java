package com.petros.ireview.viewer;

import com.intellij.lexer.Lexer;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.fileTypes.PlainTextFileType;
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory;
import com.intellij.openapi.fileTypes.UnknownFileType;
import com.intellij.psi.tree.IElementType;

import java.awt.Color;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Code coloured by the IDE's own highlighter for the language and the editor scheme in use, in the editor's font. */
public final class IdeCodeColours implements CodeColours {

    /** Names a fence may use for a language, and the file extension the IDE knows it by. */
    private static final Map<String, String> EXTENSION = Map.ofEntries(
        Map.entry("java", "java"), Map.entry("kotlin", "kt"), Map.entry("kt", "kt"), Map.entry("python", "py"), Map.entry("py", "py"),
        Map.entry("javascript", "js"), Map.entry("js", "js"), Map.entry("typescript", "ts"), Map.entry("ts", "ts"), Map.entry("tsx", "tsx"),
        Map.entry("jsx", "jsx"), Map.entry("json", "json"), Map.entry("yaml", "yaml"), Map.entry("yml", "yaml"), Map.entry("xml", "xml"),
        Map.entry("html", "html"), Map.entry("css", "css"), Map.entry("scss", "scss"), Map.entry("sql", "sql"), Map.entry("sh", "sh"),
        Map.entry("bash", "sh"), Map.entry("shell", "sh"), Map.entry("zsh", "sh"), Map.entry("groovy", "groovy"), Map.entry("scala", "scala"),
        Map.entry("go", "go"), Map.entry("rust", "rs"), Map.entry("markdown", "md"), Map.entry("md", "md"), Map.entry("properties", "properties"),
        Map.entry("toml", "toml"), Map.entry("dockerfile", "dockerfile"), Map.entry("gradle", "gradle"), Map.entry("kts", "kts"));

    private final int size;

    /** {@code size} is the viewer's text size, so code in a message grows with the code beside it. */
    public IdeCodeColours(int size) {
        this.size = size;
    }

    @Override public Font font() {
        EditorColorsScheme scheme = EditorColorsManager.getInstance().getGlobalScheme();
        return new Font(scheme.getEditorFontName(), Font.PLAIN, size > 0 ? size : scheme.getEditorFontSize());
    }

    @Override public List<Run> colour(String text, String lang) {
        FileType type = typeOf(lang);
        if (type == null) return List.of();
        SyntaxHighlighter h = SyntaxHighlighterFactory.getSyntaxHighlighter(type, null, null);
        if (h == null) return List.of();
        EditorColorsScheme scheme = EditorColorsManager.getInstance().getGlobalScheme();
        List<Run> out = new ArrayList<>();
        Lexer lexer = h.getHighlightingLexer();
        lexer.start(text);
        for (IElementType t; (t = lexer.getTokenType()) != null; lexer.advance()) {
            TextAttributes merged = null;
            for (TextAttributesKey key : h.getTokenHighlights(t)) {
                TextAttributes a = scheme.getAttributes(key);
                if (a != null) merged = TextAttributes.merge(merged, a);
            }
            if (merged == null) continue;
            Color fg = merged.getForegroundColor();
            int style = merged.getFontType();
            if (fg != null || style != Font.PLAIN) out.add(new Run(lexer.getTokenStart(), lexer.getTokenEnd(), fg, style));
        }
        return out;
    }

    static FileType typeOf(String lang) {
        if (lang == null || lang.isBlank()) return null;
        String l = lang.toLowerCase(java.util.Locale.ROOT);
        FileTypeManager m = FileTypeManager.getInstance();
        FileType type = m.getFileTypeByExtension(EXTENSION.getOrDefault(l, l));
        if (type instanceof UnknownFileType || type == PlainTextFileType.INSTANCE) {
            FileType byName = m.findFileTypeByName(lang);
            type = byName != null ? byName : m.getFileTypeByFileName(lang);
        }
        return type instanceof UnknownFileType || type == PlainTextFileType.INSTANCE ? null : type;
    }
}
