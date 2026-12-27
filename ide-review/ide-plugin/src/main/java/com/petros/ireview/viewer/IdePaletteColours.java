package com.petros.ireview.viewer;

import com.intellij.openapi.application.ApplicationManager;

import java.awt.Color;

/** The status colour of a file: the IDE's own when it runs, else the palette's plus and accent. */
final class IdePaletteColours {

    private IdePaletteColours() {}

    static Color status(String status, Palette p) {
        if (ApplicationManager.getApplication() != null) return IdePalette.statusColour(status, p);
        return switch (status == null ? "" : status) {
            case "A", "R" -> p.plus();
            case "M", "T" -> p.accent();
            case "D" -> p.dim();
            default -> p.ink();
        };
    }
}
