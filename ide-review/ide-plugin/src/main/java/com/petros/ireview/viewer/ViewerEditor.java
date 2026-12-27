package com.petros.ireview.viewer;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.EditorKind;
import com.intellij.openapi.editor.EditorSettings;
import com.intellij.openapi.editor.LineNumberConverter;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.ex.EditorMarkupModel;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JViewport;
import javax.swing.ScrollPaneConstants;

/**
 * One editor of the panes: the IDE's own, with nothing left of the code but line numbers. No folding column, markers,
 * icons, bulb, right margin, soft wraps or error stripe; and no folding of the file's own, so a project file shows
 * whole even though its normal tab folds its methods.
 */
final class ViewerEditor {
    private ViewerEditor() {}

    /**
     * @param file the project file whose document {@code document} is, or null for a text of the viewer's own
     * @param path names the file type for a text of the viewer's own
     */
    static EditorEx create(@NotNull Project project, @NotNull Document document, @Nullable VirtualFile file, String path, boolean viewer) {
        EditorFactory factory = EditorFactory.getInstance();
        EditorEx editor;
        if (file != null) {
            editor = (EditorEx) factory.createEditor(document, project, file, viewer, EditorKind.DIFF);
        } else {
            editor = (EditorEx) factory.createViewer(document, project, EditorKind.DIFF);
            String name = path.substring(path.lastIndexOf('/') + 1);
            editor.setHighlighter(EditorHighlighterFactory.getInstance()
                .createEditorHighlighter(project, FileTypeManager.getInstance().getFileTypeByFileName(name)));
        }
        EditorSettings s = editor.getSettings();
        s.setAutoCodeFoldingEnabled(false);
        s.setFoldingOutlineShown(false);
        s.setLineMarkerAreaShown(false);
        s.setGutterIconsShown(false);
        s.setLineNumbersShown(true);
        s.setAdditionalLinesCount(0);
        s.setAdditionalColumnsCount(0);
        s.setAdditionalPageAtBottom(false);
        s.setRightMarginShown(false);
        s.setUseSoftWraps(false);
        s.setShowIntentionBulb(false);
        s.setVirtualSpace(false);
        if (editor.getMarkupModel() instanceof EditorMarkupModel m) {
            m.setErrorStripeVisible(false);
            m.setTrafficLightIconVisible(false);
        }
        editor.setBorder(JBUI.Borders.empty());
        editor.getScrollPane().setBorder(JBUI.Borders.empty());
        editor.getScrollPane().setViewportBorder(JBUI.Borders.empty());
        editor.getScrollPane().setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        editor.getGutterComponentEx().setShowDefaultGutterPopup(false);
        // The gutter is as wide as the numbers: no free-painter strips beside them (they hold VCS marks and such).
        editor.getGutterComponentEx().setLeftFreePaintersAreaState(com.intellij.openapi.editor.ex.EditorGutterFreePainterAreaState.HIDE);
        editor.getGutterComponentEx().setRightFreePaintersAreaState(com.intellij.openapi.editor.ex.EditorGutterFreePainterAreaState.HIDE);
        // The two sides are scrolled from code: a viewport that blits would leave the gutter's numbers behind.
        editor.getScrollPane().getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
        if (editor.getScrollPane().getRowHeader() != null) editor.getScrollPane().getRowHeader().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
        editor.getGutterComponentEx().addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) { fitGutter(editor); }
        });
        return editor;
    }

    /**
     * The gutter shows only as much as its numbers need, as the page's numbers are as wide as the file's longest number:
     * the New UI keeps a gap and a separator after them that no setting removes, so the gutter's viewport is cut after
     * the numbers. The numbers stay right-aligned in their area, so nothing of them is cut.
     */
    static void fitGutter(EditorEx editor) {
        JViewport header = editor.getScrollPane().getRowHeader();
        if (header == null) return;
        var gutter = editor.getGutterComponentEx();
        // 5 px from the code: closer, a number touches a line that starts at the first column ("1package"), for less
        // than one more column.
        int want = gutter.getLineNumberAreaOffset() + gutter.getLineNumberAreaWidth() + JBUI.scale(5);
        int width = Math.min(want, gutter.getPreferredSize().width);
        java.awt.Dimension now = header.isPreferredSizeSet() ? header.getPreferredSize() : null;
        if (now != null && now.width == width) return;
        header.setPreferredSize(new java.awt.Dimension(width, Math.max(1, gutter.getPreferredSize().height)));
        editor.getScrollPane().revalidate();
    }

    /**
     * The line height is at most one and a half times the text size, as the page's rows are: the IDE's default line
     * spacing makes rows about a sixth taller, and so shows fewer lines than the page at the same window and text size.
     * A scheme whose lines are closer already is left as it is.
     */
    static void fitLines(EditorEx editor) {
        var scheme = editor.getColorsScheme();
        float spacing = com.intellij.openapi.editor.colors.EditorColorsManager.getInstance().getGlobalScheme().getLineSpacing();
        if (scheme.getLineSpacing() != spacing) {
            scheme.setLineSpacing(spacing);
            editor.reinitSettings();
        }
        int size = scheme.getEditorFontSize();
        int height = editor.getLineHeight();
        int most = (int) Math.floor(JBUI.scale(size) * 1.5f);
        if (height <= most || spacing <= 0) return;
        scheme.setLineSpacing(Math.max(0.6f, spacing * most / height));
        editor.reinitSettings();
        // Rounding inside the editor may still land a pixel over: one step more.
        if (editor.getLineHeight() > most) {
            scheme.setLineSpacing(Math.max(0.6f, scheme.getLineSpacing() - 0.05f));
            editor.reinitSettings();
        }
    }

    /** The longest line of a document, in characters. */
    static int columns(Document d) {
        int most = 0;
        for (int i = 0; i < d.getLineCount(); i++) most = Math.max(most, d.getLineEndOffset(i) - d.getLineStartOffset(i));
        return most;
    }

    /**
     * Without numbers a strip stays, to click a line: the numbers' column drawn empty, at the gutter's least width.
     * Hiding the column instead leaves a gutter of 0 px, with nothing to click.
     */
    static void numbers(EditorEx editor, boolean on) {
        editor.getGutter().setLineNumberConverter(on ? LineNumberConverter.DEFAULT : BARE, null);
        editor.getGutterComponentEx().revalidateMarkup();
        fitGutter(editor);
    }

    private static final LineNumberConverter BARE = new LineNumberConverter() {
        @Override public Integer convert(@NotNull Editor editor, int lineNumber) { return null; }

        @Override public Integer getMaxLineNumber(@NotNull Editor editor) { return 1; }
    };
}
