package com.petros.ireview;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorCustomElementRenderer;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.EditorKind;
import com.intellij.openapi.editor.Inlay;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.editor.event.EditorFactoryEvent;
import com.intellij.openapi.editor.event.EditorFactoryListener;
import com.intellij.openapi.editor.impl.DocumentMarkupModel;
import com.intellij.openapi.editor.markup.HighlighterLayer;
import com.intellij.openapi.editor.markup.HighlighterTargetArea;
import com.intellij.openapi.editor.markup.MarkupModel;
import com.intellij.openapi.editor.markup.RangeHighlighter;
import com.intellij.openapi.editor.markup.SeparatorPlacement;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.JBColor;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.List;

/**
 * Paints the current step of an adoption in the user's real files: a tint on each changed
 * range of each file, a stronger one on the range the keys stand on, and the step's reason
 * as a block inlay above that range (or the step's first range before the first key press).
 *
 * <p>The tints are document highlighters ({@link DocumentMarkupModel}), so every editor of a
 * file shows them, also one opened later, and they move with the user's edits. The inlay
 * belongs to an editor, so it is put into each open main editor of its file, and into a new
 * one when it opens. Runs on the EDT.
 */
final class AdoptHighlights {

    private static final JBColor STEP = new JBColor(new Color(0x1F, 0x9C, 0x5B, 34), new Color(0x2E, 0xB8, 0x6E, 40));
    private static final JBColor UNIT = new JBColor(new Color(0x1F, 0x9C, 0x5B, 80), new Color(0x2E, 0xB8, 0x6E, 90));
    private static final JBColor CONFLICT = new JBColor(new Color(0xE0, 0x8A, 0x1E, 50), new Color(0xE0, 0x8A, 0x1E, 60));
    private static final JBColor REMOVED = new JBColor(new Color(0xC6, 0x28, 0x28), new Color(0xE5, 0x5B, 0x5B));

    private record Painted(MarkupModel model, RangeHighlighter highlighter) {}

    private final Project project;
    private final AdoptService service;
    private final List<Painted> painted = new ArrayList<>();
    private final List<Inlay<?>> inlays = new ArrayList<>();
    /** Where the inlay goes: the file's path in the repository and the 0-based line. */
    private String inlayPath;
    private int inlayLine = -1;

    AdoptHighlights(Project project, AdoptService service) {
        this.project = project;
        this.service = service;
        EditorFactory.getInstance().addEditorFactoryListener(new EditorFactoryListener() {
            @Override public void editorCreated(@NotNull EditorFactoryEvent event) {
                Editor editor = event.getEditor();
                if (editor.getProject() == project) addInlay(editor);
            }
        }, service);
    }

    void clear() {
        for (Painted p : painted) p.model().removeHighlighter(p.highlighter());
        painted.clear();
        for (Inlay<?> i : inlays) if (i.isValid()) i.dispose();
        inlays.clear();
        inlayPath = null;
        inlayLine = -1;
    }

    void paint() {
        clear();
        AdoptState state = service.state();
        AdoptCli.Repo repo = service.repo();
        if (state == null || repo == null || state.current().step() == 0) return;
        List<AdoptState.Unit> units = state.units();
        AdoptState.Unit at = units.isEmpty() ? null : units.get(Math.max(0, service.unit()));
        boolean pressed = service.unit() >= 0;

        List<AdoptState.FileChange> files = state.current().files();
        for (int f = 0; f < files.size(); f++) {
            AdoptState.FileChange file = files.get(f);
            VirtualFile vf = LocalFileSystem.getInstance().findFileByNioFile(repo.root().resolve(file.path()));
            if (vf == null || vf.isDirectory()) continue;
            Document doc = FileDocumentManager.getInstance().getDocument(vf);
            if (doc == null) continue;
            MarkupModel model = DocumentMarkupModel.forDocument(doc, project, true);
            List<AdoptState.Range> ranges = file.ranges();
            boolean conflict = "conflict".equals(file.conflict()) && file.open();
            for (int r = 0; r < ranges.size(); r++) {
                AdoptRanges.Span span = AdoptRanges.span(ranges.get(r), doc.getLineCount());
                if (span == null) continue;
                boolean current = pressed && at != null && at.file() == f && at.range() == r;
                TextAttributes attrs = new TextAttributes();
                if (!span.removal()) attrs.setBackgroundColor(conflict ? CONFLICT : current ? UNIT : STEP);
                RangeHighlighter h = model.addRangeHighlighter(
                    doc.getLineStartOffset(span.start()), doc.getLineEndOffset(span.end()),
                    HighlighterLayer.SELECTION - 1, attrs, HighlighterTargetArea.LINES_IN_RANGE);
                if (span.removal()) {
                    // Lines that only went away: a line above the place they were.
                    h.setLineSeparatorColor(REMOVED);
                    h.setLineSeparatorPlacement(SeparatorPlacement.TOP);
                }
                h.setErrorStripeMarkColor(conflict ? CONFLICT : UNIT);
                h.setErrorStripeTooltip("Step " + state.current().step() + ": " + state.current().name());
                painted.add(new Painted(model, h));
                if (at != null && at.file() == f && at.range() == r) {
                    inlayPath = file.path();
                    inlayLine = span.start();
                }
            }
        }
        if (inlayPath == null) return;
        for (Editor editor : EditorFactory.getInstance().getAllEditors()) {
            if (editor.getProject() == project) addInlay(editor);
        }
    }

    private void addInlay(Editor editor) {
        AdoptState state = service.state();
        AdoptCli.Repo repo = service.repo();
        if (state == null || repo == null || inlayPath == null || editor.isDisposed()) return;
        if (editor.getEditorKind() != EditorKind.MAIN_EDITOR) return;
        VirtualFile vf = FileDocumentManager.getInstance().getFile(editor.getDocument());
        if (vf == null || !vf.isInLocalFileSystem()
            || !vf.getPath().equals(repo.root().resolve(inlayPath).toString())) return;
        Document doc = editor.getDocument();
        if (inlayLine >= doc.getLineCount()) return;
        Inlay<?> inlay = editor.getInlayModel().addBlockElement(doc.getLineStartOffset(inlayLine), true, true, 0,
            new ReasonCard(state, service.unit(), state.units().size()));
        if (inlay != null) inlays.add(inlay);
    }

    /** The step's name and reason, painted above the range. */
    static final class ReasonCard implements EditorCustomElementRenderer {
        private final String title;
        private final List<String> lines;

        ReasonCard(AdoptState state, int unit, int units) {
            AdoptState.Current c = state.current();
            String step = c.from() == c.step() ? "Step " + c.step() : "Steps " + c.from() + "-" + c.step();
            String where = units > 0 ? "   change " + (Math.max(0, unit) + 1) + " of " + units : "";
            this.title = step + " of " + state.count() + ": " + c.name() + where;
            List<String> why = new ArrayList<>();
            if (!c.why().isBlank() && !c.why().equals(c.name())) why.addAll(wrap(c.why(), 100));
            if (!state.openConflicts().isEmpty()) {
                why.add("Conflict: resolve it from the Adopt window; Next waits until the markers are gone.");
            }
            this.lines = why;
        }

        /** Splits text into lines of at most {@code width} characters, at spaces. */
        static List<String> wrap(String text, int width) {
            List<String> out = new ArrayList<>();
            for (String para : text.split("\n")) {
                StringBuilder line = new StringBuilder();
                for (String word : para.split(" ")) {
                    if (line.length() > 0 && line.length() + 1 + word.length() > width) {
                        out.add(line.toString());
                        line.setLength(0);
                    }
                    if (line.length() > 0) line.append(' ');
                    line.append(word);
                }
                out.add(line.toString());
            }
            return out;
        }

        private static Font font(Inlay inlay, boolean bold) {
            return inlay.getEditor().getColorsScheme().getFont(bold ? EditorFontType.BOLD : EditorFontType.PLAIN);
        }

        @Override public int calcWidthInPixels(@NotNull Inlay inlay) {
            FontMetrics bold = inlay.getEditor().getContentComponent().getFontMetrics(font(inlay, true));
            FontMetrics plain = inlay.getEditor().getContentComponent().getFontMetrics(font(inlay, false));
            int w = bold.stringWidth(title);
            for (String l : lines) w = Math.max(w, plain.stringWidth(l));
            return w + JBUI.scale(24);
        }

        @Override public int calcHeightInPixels(@NotNull Inlay inlay) {
            return inlay.getEditor().getLineHeight() * (1 + lines.size()) + JBUI.scale(8);
        }

        @Override public void paint(@NotNull Inlay inlay, @NotNull Graphics g, @NotNull Rectangle r,
                                    @NotNull TextAttributes attrs) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                int pad = JBUI.scale(4);
                g2.setColor(STEP);
                g2.fillRoundRect(r.x, r.y + pad / 2, r.width, r.height - pad, pad * 2, pad * 2);
                g2.setColor(UNIT);
                g2.fillRect(r.x, r.y + pad / 2, JBUI.scale(3), r.height - pad);
                int lh = inlay.getEditor().getLineHeight();
                int x = r.x + JBUI.scale(12);
                int y = r.y + pad + inlay.getEditor().getAscent();
                g2.setColor(inlay.getEditor().getColorsScheme().getDefaultForeground());
                g2.setFont(font(inlay, true));
                g2.drawString(title, x, y);
                g2.setFont(font(inlay, false));
                for (String l : lines) {
                    y += lh;
                    g2.drawString(l, x, y);
                }
            } finally {
                g2.dispose();
            }
        }
    }
}
