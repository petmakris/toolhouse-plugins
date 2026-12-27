package com.petros.ireview.viewer;

import com.intellij.openapi.editor.Inlay;
import com.intellij.openapi.editor.EditorCustomElementRenderer;
import com.intellij.openapi.editor.markup.TextAttributes;
import org.jetbrains.annotations.NotNull;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;

/**
 * The blank space of one side where the other has lines: hatched, as the page draws it. Plain space beside a component
 * of the other side comes first.
 */
final class PadRenderer implements EditorCustomElementRenderer {
    /** The hatch: a 1 px line every 5 px, in the text colour at 11 %. */
    private static final int STEP = 5;

    int space;
    int blank;

    PadRenderer(int space, int blank) {
        this.space = space;
        this.blank = blank;
    }

    @Override public int calcWidthInPixels(@NotNull Inlay inlay) {
        return 1;
    }

    @Override public int calcHeightInPixels(@NotNull Inlay inlay) {
        return space + blank;
    }

    @Override public void paint(@NotNull Inlay inlay, @NotNull Graphics graphics, @NotNull Rectangle r, @NotNull TextAttributes attrs) {
        if (blank <= 0) return;
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            Rectangle clip = g.getClipBounds();
            int left = clip == null ? r.x : clip.x, right = clip == null ? r.x + 4000 : clip.x + clip.width;
            int top = r.y + space, bottom = top + blank;
            g.clipRect(left, top, right - left, blank);
            Color ink = inlay.getEditor().getColorsScheme().getDefaultForeground();
            g.setColor(new Color(ink.getRed(), ink.getGreen(), ink.getBlue(), 28));
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            // Lines at a fixed phase of the editor, so the hatch does not move while the code scrolls sideways.
            int start = left - blank - Math.floorMod(left - blank + bottom, STEP);
            for (int x = start; x <= right + blank; x += STEP) g.drawLine(x, bottom, x + blank, top);
        } finally {
            g.dispose();
        }
    }
}
