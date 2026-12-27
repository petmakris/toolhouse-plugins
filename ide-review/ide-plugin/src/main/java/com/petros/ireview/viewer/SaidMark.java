package com.petros.ireview.viewer;

import com.intellij.openapi.editor.LogicalPosition;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.markup.HighlighterLayer;
import com.intellij.openapi.editor.markup.HighlighterTargetArea;
import com.intellij.openapi.editor.markup.RangeHighlighter;
import com.intellij.util.ui.JBUI;

import java.awt.Color;

/**
 * The mark of a line that has a conversation: a bar of the accent colour at the start of the line, beside its number.
 * The gutter draws line-marker renderers only while its marker column is on, which the viewer turns off, so the bar is
 * drawn in the code.
 */
final class SaidMark {
    private SaidMark() {}

    static RangeHighlighter put(EditorEx editor, int line, Color colour) {
        int offset = editor.getDocument().getLineStartOffset(Math.max(0, line - 1));
        RangeHighlighter h = editor.getMarkupModel().addRangeHighlighter(offset, offset, HighlighterLayer.LAST,
            null, HighlighterTargetArea.EXACT_RANGE);
        h.setCustomRenderer((ed, hl, g) -> {
            if (!hl.isValid()) return;
            int ln = ed.getDocument().getLineNumber(hl.getStartOffset());
            int y = ed.logicalPositionToXY(new LogicalPosition(ln, 0)).y;
            g.setColor(colour);
            g.fillRect(0, y, JBUI.scale(3), ed.getLineHeight());
        });
        return h;
    }
}
