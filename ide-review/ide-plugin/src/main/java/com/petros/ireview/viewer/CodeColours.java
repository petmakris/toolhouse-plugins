package com.petros.ireview.viewer;

import java.awt.Color;
import java.awt.Font;
import java.util.List;

/** The colours of code in a language, as the IDE's highlighter gives them, and the editor's font. */
public interface CodeColours {

    /** A stretch of the text in one colour and style ({@link Font#PLAIN}, {@link Font#BOLD}, {@link Font#ITALIC}). */
    record Run(int start, int end, Color colour, int style) {}

    List<Run> colour(String text, String lang);

    Font font();

    /** No colours: the text in the palette's ink. */
    static CodeColours none(Font font) {
        return new CodeColours() {
            @Override public List<Run> colour(String text, String lang) { return List.of(); }
            @Override public Font font() { return font; }
        };
    }
}
