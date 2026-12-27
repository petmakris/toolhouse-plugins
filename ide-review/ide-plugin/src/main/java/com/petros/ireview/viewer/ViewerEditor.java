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
        // The two sides are scrolled from code: a viewport that blits would leave the gutter's numbers behind.
        editor.getScrollPane().getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
        if (editor.getScrollPane().getRowHeader() != null) editor.getScrollPane().getRowHeader().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
        return editor;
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
    }

    private static final LineNumberConverter BARE = new LineNumberConverter() {
        @Override public Integer convert(@NotNull Editor editor, int lineNumber) { return null; }

        @Override public Integer getMaxLineNumber(@NotNull Editor editor) { return 1; }
    };
}
