package com.petros.ireview.viewer;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Inlay;
import com.intellij.openapi.editor.LogicalPosition;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.impl.EditorEmbeddedComponentManager;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import java.awt.Component;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * One file's two sides as the diff viewer shows them: two of the IDE's editors edge to edge, old on the left and new on
 * the right, rows lined up by blank space, both moving together, in the IDE's diff colours with the changed words
 * stronger, imports folded into one line. An added or deleted file takes the whole width in one editor. The right side
 * of a diff of the files on disk is the project's own document, so typing in it is typing in the file; the rows stay
 * lined up while it changes. Everything here runs on the UI thread except the diff of a newly shown file.
 */
public final class DiffPanes extends JPanel implements Disposable {

    public interface Listener {
        /** A click on a line number of {@code side}. */
        default void lineClicked(Side side, int line, MouseEvent event) {}

        /** The change in view is {@code change} (from 0) of {@code count}; -1 when none is. */
        default void placeChanged(int change, int count) {}

        /** A step went past the last change ({@code by} 1) or before the first one (-1): the next file's turn. */
        default void ranPast(int by) {}

        /** The changes or their counts changed, while the right side was typed in. */
        default void modelChanged(DiffModel model) {}

        /** The imports of the file were opened or closed. */
        default void importsToggled(boolean open) {}

        /** A click in the code of a side. */
        default void codeClicked(Side side) {}
    }

    /** Where a newly shown file opens. */
    public enum Landing {
        /** At its first change; an added or deleted file at its top. */
        FIRST,
        /** At its last change, as a step back from the next file lands. */
        LAST,
        /** At its first line. */
        TOP
    }

    private final Project project;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    /** Files whose imports are open, by path, for as long as the panes live. */
    private final Set<String> openImports = new HashSet<>();
    private FileView view;
    private JComponent empty;
    /** The frame around lines Claude pointed at, or null. */
    private com.intellij.openapi.editor.markup.RangeHighlighter frame;
    /** The path of the file on screen, a binary one included. */
    private String shownPath;
    private boolean numbers = true;
    private int fontSize = -1;
    private int showing;
    private boolean disposed;

    public DiffPanes(@NotNull Project project, @NotNull Disposable parent) {
        super(null);
        this.project = project;
        setOpaque(true);
        setBackground(EditorColorsManager.getInstance().getGlobalScheme().getDefaultBackground());
        Disposer.register(parent, this);
    }

    public void addListener(Listener l, Disposable parent) {
        listeners.add(l);
        Disposer.register(parent, () -> listeners.remove(l));
    }

    // ── showing a file ──────────────────────────────────────────────────────

    /**
     * Shows a file. The changed ranges of a live right side are computed off the UI thread from its document; the
     * future completes on the UI thread once the file is on screen. A later call wins over one still computing.
     */
    public CompletableFuture<Void> show(@NotNull FileSides sides, @NotNull Landing landing) {
        return show(sides, landing, -1, 0);
    }

    /**
     * The same file with new content, from a source that sent it again: the line at the top of the view stays at the
     * top, followed through the change as the page's {@code follows} does.
     */
    public CompletableFuture<Void> update(@NotNull FileSides sides) {
        if (view == null || !view.sides.file().path().equals(sides.file().path())) return show(sides, Landing.FIRST);
        EditorEx main = view.main();
        Rectangle area = main.getScrollingModel().getVisibleArea();
        int top = main.xyToLogicalPosition(area.getLocation()).line + 1;
        int dy = area.y - main.logicalPositionToXY(new LogicalPosition(top - 1, 0)).y;
        return show(sides, Landing.TOP, top, dy);
    }

    private CompletableFuture<Void> show(FileSides sides, Landing landing, int keepLine, int keepDy) {
        int mine = ++showing;
        CompletableFuture<Void> done = new CompletableFuture<>();
        List<String> oldLines = view == null ? null : view.model().lines(mainSide(view));
        ReadAction.nonBlocking(() -> model(sides))
            .expireWith(this)
            .finishOnUiThread(ModalityState.any(), model -> {
                if (mine != showing || disposed) {
                    done.complete(null);
                    return;
                }
                put(sides, model, landing);
                if (keepLine > 0 && oldLines != null && view != null) {
                    int line = LineFollow.follows(oldLines, model.lines(mainSide(view)), keepLine);
                    EditorEx main = view.main();
                    int y = main.logicalPositionToXY(new LogicalPosition(Math.max(0, line - 1), 0)).y + keepDy;
                    scrollTo(main, y);
                }
                done.complete(null);
            })
            .submit(AppExecutorUtil.getAppExecutorService())
            .onError(done::completeExceptionally);
        return done;
    }

    /** The rows of a file: git's ranges when the source has them, else the IDE's diff of the two texts. */
    private static DiffModel model(FileSides sides) {
        List<String> left = Rows.splitLines(sides.left() == null ? "" : sides.left().replace("\r\n", "\n"));
        List<String> right;
        if (sides.live()) {
            Document d = FileDocumentManager.getInstance().getDocument(sides.rightFile());
            right = Rows.splitLines(d != null ? d.getImmutableCharSequence() : sides.right());
        } else {
            right = Rows.splitLines(sides.right() == null ? "" : sides.right().replace("\r\n", "\n"));
        }
        List<Hunk> hunks;
        if (sides.file().status() == DiffFile.Status.ADDED) hunks = right.isEmpty() ? List.of() : List.of(new Hunk(1, 0, 1, right.size()));
        else if (sides.file().status() == DiffFile.Status.DELETED) hunks = left.isEmpty() ? List.of() : List.of(new Hunk(1, left.size(), 1, 0));
        else if (sides.hunks() != null && !sides.live()) hunks = sides.hunks();
        else hunks = Comparisons.hunks(left, right);
        return DiffModel.of(left, right, hunks, sides.language() == null || sides.language().isEmpty()
            ? ImportRules.language(sides.file().path()) : sides.language());
    }

    private void put(FileSides sides, DiffModel model, Landing landing) {
        clear();
        shownPath = sides.file().path();
        if (sides.binary()) {
            JBLabel label = new JBLabel("Not text, or too large to show", SwingConstants.CENTER);
            label.setForeground(UIUtil.getContextHelpForeground());
            empty = label;
            add(label);
            revalidate();
            repaint();
            place();
            return;
        }
        // A file shown again keeps its imports open or closed; for a live file the document may have changed meanwhile.
        FileView v = new FileView(project, sides, model, openImports.contains(sides.file().path()), new FileView.Host() {
            @Override public void lineClicked(Side side, int line, MouseEvent e) {
                for (Listener l : listeners) l.lineClicked(side, line, e);
            }

            @Override public void modelChanged(FileView fv) {
                if (fv != view) return;
                for (Listener l : listeners) l.modelChanged(fv.model());
                place();
            }

            @Override public void codeClicked(Side side) {
                for (Listener l : listeners) l.codeClicked(side);
            }

            @Override public void importsToggled(FileView fv, boolean open) {
                if (open) openImports.add(fv.sides.file().path());
                else openImports.remove(fv.sides.file().path());
                for (Listener l : listeners) l.importsToggled(open);
            }
        });
        Disposer.register(this, v);
        view = v;
        for (Side side : Side.values()) {
            EditorEx ed = v.editor(side);
            if (ed == null) continue;
            ViewerEditor.numbers(ed, numbers);
            if (fontSize > 0) ed.setFontSize(fontSize);
            ViewerEditor.fitLines(ed);
            add(ed.getComponent());
        }
        v.align();
        revalidate();
        doLayout();
        validate();
        land(landing);
    }

    private void clear() {
        frame = null;
        if (view != null) {
            removeAll();
            Disposer.dispose(view);
            view = null;
        }
        if (empty != null) {
            remove(empty);
            empty = null;
        }
    }

    private void land(Landing landing) {
        if (view == null) return;
        view.change = -1;
        if (landing == Landing.LAST) {
            step(-1);
            return;
        }
        if (landing == Landing.FIRST && !view.model().changes.isEmpty() && !view.whole) {
            step(1);
            return;
        }
        scrollTo(view.main(), 0);
        view.main().getScrollingModel().scrollHorizontally(0);
        view.change = landing == Landing.FIRST && !view.model().changes.isEmpty() ? 0 : -1;
        place();
    }

    // ── layout: two halves, no gap ──────────────────────────────────────────

    @Override public void doLayout() {
        Component[] c = getComponents();
        int w = getWidth(), h = getHeight();
        if (c.length == 1) c[0].setBounds(0, 0, w, h);
        else if (c.length == 2) {
            c[0].setBounds(0, 0, w / 2, h);
            c[1].setBounds(w / 2, 0, w - w / 2, h);
        }
    }

    // ── stepping ────────────────────────────────────────────────────────────

    /**
     * The next ({@code by} 1) or previous (-1) change. A change taller than the view is read to its end first. Past the
     * last or before the first change the listeners hear {@link Listener#ranPast}.
     */
    public void step(int by) {
        if (view == null) {
            for (Listener l : listeners) l.ranPast(by);
            return;
        }
        DiffModel m = view.model();
        if (by > 0 && readOn()) return;
        int next = Steps.next(view.change, m.changes.size(), by);
        if (next == Steps.AFTER_LAST || next == Steps.BEFORE_FIRST) {
            for (Listener l : listeners) l.ranPast(by);
            return;
        }
        view.change = next;
        int row = m.changes.get(next);
        EditorEx main = view.main();
        scrollTo(main, Steps.landing(rowTop(row), main.getScrollingModel().getVisibleArea().height));
        reach(row);
        caretTo(row);
        place();
    }

    private boolean readOn() {
        DiffModel m = view.model();
        if (m.changes.isEmpty() || (view.change < 0 && !view.whole)) return false;
        int end = Steps.end(m.rows, m.changes.get(Math.max(view.change, 0)));
        EditorEx main = view.main();
        Rectangle area = main.getScrollingModel().getVisibleArea();
        int by = Steps.readOn(rowTop(end) + main.getLineHeight(), area.y + area.height, area.height);
        if (by <= 0) return false;
        int before = main.getScrollingModel().getVerticalScrollOffset();
        scrollTo(main, area.y + by);
        return main.getScrollingModel().getVerticalScrollOffset() != before;
    }

    /** The y of a row in the scrolling editor; both sides have it at the same height. */
    private int rowTop(int row) {
        Row r = view.model().rows.get(row);
        Side side = r.right > 0 && view.editor(Side.RIGHT) != null ? Side.RIGHT : Side.LEFT;
        EditorEx ed = view.editor(side) != null ? view.editor(side) : view.main();
        int line = r.line(side);
        if (line == 0) {
            // A row the side has no line for: the bottom of its last line before it.
            Side other = side.other();
            ed = view.editor(other) != null ? view.editor(other) : ed;
            line = Math.max(1, r.line(other));
        }
        return ed.logicalPositionToXY(new LogicalPosition(line - 1, 0)).y;
    }

    /** Brings the first changed word of a row into view when it stands past the right edge. */
    private void reach(int row) {
        EditorEx main = view.main();
        main.getScrollingModel().scrollHorizontally(0);
        WordDiff.Marks marks = view.model().marks(row);
        Row r = view.model().rows.get(row);
        if (marks == null || r.right == 0 || view.editor(Side.RIGHT) == null || marks.right().isEmpty()) return;
        EditorEx ed = view.editor(Side.RIGHT);
        int x = ed.logicalPositionToXY(new LogicalPosition(r.right - 1, marks.right().get(0)[1])).x;
        int width = ed.getScrollingModel().getVisibleArea().width;
        if (x > width) ed.getScrollingModel().scrollHorizontally(x - width + 80);
    }

    private void caretTo(int row) {
        Row r = view.model().rows.get(row);
        Side side = r.right > 0 && view.editor(Side.RIGHT) != null ? Side.RIGHT : Side.LEFT;
        EditorEx ed = view.editor(side);
        int line = r.line(side);
        if (ed == null || line == 0 || line > ed.getDocument().getLineCount()) return;
        ed.getCaretModel().removeSecondaryCarets();
        ed.getCaretModel().moveToOffset(ed.getDocument().getLineStartOffset(line - 1));
    }

    private static void scrollTo(EditorEx ed, int y) {
        ed.getScrollingModel().disableAnimation();
        ed.getScrollingModel().scrollVertically(Math.max(0, y));
        ed.getScrollingModel().enableAnimation();
    }

    private void place() {
        int change = view == null ? -1 : view.change, count = view == null ? 0 : view.model().changes.size();
        for (Listener l : listeners) l.placeChanged(change, count);
    }

    // ── lines pointed at ────────────────────────────────────────────────────

    /**
     * Frames lines {@code line} to {@code last} of a side, as the page lights the lines Claude points at; with
     * {@code move} the caret goes to the first and it stands a quarter down the view. False when the side has no such
     * lines.
     */
    public boolean frame(Side side, int line, int last, boolean move) {
        unframe();
        EditorEx ed = view == null ? null : view.editor(side);
        if (ed == null) return false;
        Document doc = ed.getDocument();
        int n = doc.getLineCount();
        if (line < 1 || line > n) return false;
        int end = Math.min(Math.max(last, line), n);
        view.reveal(side, line);
        frame = ed.getMarkupModel().addRangeHighlighter(doc.getLineStartOffset(line - 1), doc.getLineEndOffset(end - 1),
            com.intellij.openapi.editor.markup.HighlighterLayer.SELECTION + 1, null, com.intellij.openapi.editor.markup.HighlighterTargetArea.LINES_IN_RANGE);
        frame.setCustomRenderer((editor, h, g) -> {
            int top = editor.visualLineToY(editor.offsetToVisualLine(h.getStartOffset(), false));
            int bottom = editor.visualLineToY(editor.offsetToVisualLine(h.getEndOffset(), true)) + editor.getLineHeight();
            Rectangle area = editor.getScrollingModel().getVisibleArea();
            int stroke = Math.max(2, com.intellij.util.ui.JBUI.scale(2));
            g.setColor(IdePalette.current().accent());
            for (int i = 0; i < stroke; i++) g.drawRect(area.x + i, top + i, area.width - 1 - 2 * i, bottom - top - 1 - 2 * i);
        });
        if (move) {
            ed.getCaretModel().removeSecondaryCarets();
            ed.getCaretModel().moveToOffset(doc.getLineStartOffset(line - 1));
            int y = ed.logicalPositionToXY(new LogicalPosition(line - 1, 0)).y;
            scrollTo(ed, y - ed.getScrollingModel().getVisibleArea().height / 4);
            ed.getScrollingModel().scrollHorizontally(0);
        }
        return true;
    }

    public void unframe() {
        if (frame != null && frame.isValid()) frame.dispose();
        frame = null;
    }

    public boolean framed() {
        return frame != null && frame.isValid();
    }

    /** The change in view becomes the last one above the top of the view, so the next one is the first from there on. */
    public void changeFromView() {
        if (view == null) return;
        EditorEx main = view.main();
        int top = main.getScrollingModel().getVisibleArea().y;
        int before = -1;
        List<Integer> changes = view.model().changes;
        for (int i = 0; i < changes.size(); i++) if (rowTop(changes.get(i)) < top) before = i;
        view.change = before;
        place();
    }

    /** The change in view, from 0, or -1. */
    public int change() {
        return view == null ? -1 : view.change;
    }

    // ── what the caller sets ────────────────────────────────────────────────

    public DiffModel model() {
        return view == null ? null : view.model();
    }

    /** The path of the file on screen, a binary one included, or null. */
    public String shownPath() {
        return shownPath;
    }

    public FileSides sides() {
        return view == null ? null : view.sides;
    }

    /** The editor of a side, or null when the file has the whole width in the other one. */
    public EditorEx editor(Side side) {
        return view == null ? null : view.editor(side);
    }

    public boolean lineNumbers() {
        return numbers;
    }

    /** Without numbers a strip one digit wide stays, to click a line. */
    public void setLineNumbers(boolean on) {
        numbers = on;
        if (view == null) return;
        for (Side side : Side.values()) if (view.editor(side) != null) ViewerEditor.numbers(view.editor(side), on);
    }

    /** The size of the code in the panes only; -1 is the editor scheme's own. */
    public int fontSize() {
        if (fontSize > 0) return fontSize;
        return view == null ? EditorColorsManager.getInstance().getGlobalScheme().getEditorFontSize() : view.main().getColorsScheme().getEditorFontSize();
    }

    public void setFontSize(int size) {
        fontSize = size;
        if (view == null) return;
        for (Side side : Side.values()) {
            if (view.editor(side) == null) continue;
            view.editor(side).setFontSize(size);
            ViewerEditor.fitLines(view.editor(side));
        }
        view.align();
    }

    public boolean importsOpen() {
        return view != null && view.importsOpen();
    }

    public void setImportsOpen(boolean open) {
        if (view == null) return;
        if (open) openImports.add(view.sides.file().path());
        else openImports.remove(view.sides.file().path());
        view.setImportsOpen(open);
    }

    /**
     * Puts a component under a line of a side; the other side gets blank space beside it, so the rows stay lined up as
     * it grows and shrinks. A closed block of imports that holds the line opens. Dispose the answer to remove it; it
     * goes by itself when another file is shown.
     */
    public Disposable addUnder(Side side, int line, JComponent component) {
        if (view == null || view.editor(side) == null) return Disposer.newDisposable();
        view.reveal(side, line);
        EditorEx ed = view.editor(side);
        Document doc = ed.getDocument();
        int offset = doc.getLineEndOffset(Math.max(0, Math.min(line, doc.getLineCount()) - 1));
        Inlay<?> inlay = EditorEmbeddedComponentManager.getInstance().addComponent(ed, component,
            new EditorEmbeddedComponentManager.Properties(EditorEmbeddedComponentManager.ResizePolicy.none(), null, true, false, 0, offset));
        Disposable handle = Disposer.newDisposable("diff viewer component");
        if (inlay == null) return handle;
        Disposer.register(view, handle);
        Disposer.register(handle, () -> {
            if (inlay.isValid()) Disposer.dispose(inlay);
        });
        ApplicationManager.getApplication().invokeLater(() -> { if (view != null) view.align(); }, ModalityState.any());
        return handle;
    }

    @Override public void dispose() {
        disposed = true;
        clear();
        listeners.clear();
    }

    private static Side mainSide(FileView v) {
        return v.editor(Side.RIGHT) != null ? Side.RIGHT : Side.LEFT;
    }
}
