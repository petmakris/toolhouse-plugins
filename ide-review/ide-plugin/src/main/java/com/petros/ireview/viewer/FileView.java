package com.petros.ireview.viewer;

import com.intellij.diff.util.DiffDrawUtil;
import com.intellij.diff.util.TextDiffType;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.FoldRegion;
import com.intellij.openapi.editor.Inlay;
import com.intellij.openapi.editor.InlayModel;
import com.intellij.openapi.editor.InlayProperties;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.editor.event.EditorMouseEvent;
import com.intellij.openapi.editor.event.EditorMouseEventArea;
import com.intellij.openapi.editor.event.EditorMouseListener;
import com.intellij.openapi.editor.event.VisibleAreaListener;
import com.intellij.openapi.editor.ex.DocumentEx;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.ex.FoldingListener;
import com.intellij.openapi.editor.markup.RangeHighlighter;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One file on screen: its editors, and everything the viewer adds to them. Every fold, highlighter and inlay is the
 * viewer's own editor's, never the document's, so the user's normal tab of the same file shows none of it. Released as
 * a whole when another file is shown or the panes close.
 */
final class FileView implements Disposable {
    /** Below every component a caller puts under a line, so a pad hangs under the component. */
    static final int PAD_PRIORITY = -1000;
    static final String IMPORTS = "imports";

    interface Host {
        void lineClicked(Side side, int line, MouseEvent e);

        void modelChanged(FileView view);

        void importsToggled(FileView view, boolean open);

        /** A click in the code itself, not in the gutter. */
        default void codeClicked(Side side) {}
    }

    final FileSides sides;
    final boolean whole;
    private final Project project;
    private final Host host;
    private final Map<Side, EditorEx> editors = new EnumMap<>(Side.class);
    private final Map<Side, List<RangeHighlighter>> highlighters = new EnumMap<>(Side.class);
    private final Map<Side, Map<Integer, Inlay<PadRenderer>>> pads = new EnumMap<>(Side.class);
    private final Map<Side, List<FoldRegion>> folds = new EnumMap<>(Side.class);
    /** Word marks by line pair; the UI thread and the background diff both fill it. */
    private final Map<String, WordDiff.Marks> words = java.util.Collections.synchronizedMap(new HashMap<>());
    /** Above this many lines the rows follow typing only once the background diff settles: a keystroke never waits. */
    static final int FOLLOW_AT_ONCE = 3000;
    private final Settle rediff;
    private volatile DiffModel model;
    private boolean importsOpen;
    private boolean folding;
    private boolean syncing;
    private boolean aligning;
    private boolean disposed;
    int change = -1;

    FileView(Project project, FileSides sides, DiffModel model, boolean openImports, Host host) {
        this.project = project;
        this.sides = sides;
        this.model = model;
        this.importsOpen = openImports;
        this.host = host;
        this.whole = sides.file().whole();
        this.rediff = new Settle(this::rediff, 300);
        Document leftDoc = textDocument(sides.left());
        Document rightDoc = sides.live() ? FileDocumentManager.getInstance().getDocument(sides.rightFile()) : textDocument(sides.right());
        if (!whole || sides.file().status() == DiffFile.Status.DELETED) {
            editors.put(Side.LEFT, ViewerEditor.create(project, leftDoc, null, sides.file().oldPath(), true));
        }
        if (!whole || sides.file().status() == DiffFile.Status.ADDED) {
            editors.put(Side.RIGHT, rightDoc != null && sides.live()
                ? ViewerEditor.create(project, rightDoc, sides.rightFile(), sides.file().path(), false)
                : ViewerEditor.create(project, rightDoc != null ? rightDoc : textDocument(sides.right()), null, sides.file().path(), true));
        }
        for (Side side : Side.values()) {
            highlighters.put(side, new ArrayList<>());
            pads.put(side, new HashMap<>());
            folds.put(side, new ArrayList<>());
        }
        EditorEx left = editors.get(Side.LEFT), right = editors.get(Side.RIGHT);
        if (left != null && right != null) {
            // One scroll bar, at the right edge: the left side follows it, and a wheel over the left moves the right.
            // Its own bar stays in the scroll pane with no width: with none at all the gutter's numbers stop following.
            left.getScrollPane().getVerticalScrollBar().setPreferredSize(new Dimension(0, 0));
            left.getScrollPane().getVerticalScrollBar().setOpaque(false);
            MouseWheelListener wheel = e -> {
                if (e.isShiftDown() || e.getScrollType() != MouseWheelEvent.WHEEL_UNIT_SCROLL && e.getScrollType() != MouseWheelEvent.WHEEL_BLOCK_SCROLL) return;
                right.getScrollPane().dispatchEvent(SwingUtilities.convertMouseEvent(e.getComponent(), e, right.getScrollPane()));
                e.consume();
            };
            left.getContentComponent().addMouseWheelListener(wheel);
            left.getGutterComponentEx().addMouseWheelListener(wheel);
            left.getScrollingModel().addVisibleAreaListener(follow(left, right), this);
            right.getScrollingModel().addVisibleAreaListener(follow(right, left), this);
        }
        for (Map.Entry<Side, EditorEx> e : editors.entrySet()) {
            Side side = e.getKey();
            EditorEx ed = e.getValue();
            ed.addEditorMouseListener(new EditorMouseListener() {
                @Override public void mousePressed(@NotNull EditorMouseEvent ev) {
                    if (ev.getArea() == EditorMouseEventArea.EDITING_AREA) host.codeClicked(side);
                    // The numbers, or the strip that stays without them: anywhere in the gutter.
                    if (ev.getArea() == EditorMouseEventArea.EDITING_AREA || ev.getArea() == null
                        || ev.getMouseEvent().getButton() != MouseEvent.BUTTON1) return;
                    int line = ed.xyToLogicalPosition(ev.getMouseEvent().getPoint()).line + 1;
                    if (line > FileView.this.model.lines(side).size()) return;
                    ev.consume();
                    host.lineClicked(side, line, ev.getMouseEvent());
                }
            }, this);
            ed.getFoldingModel().addListener(new FoldingListener() {
                @Override public void onFoldRegionStateChange(@NotNull FoldRegion region) {
                    if (!folding && folds.get(side).contains(region)) {
                        importsOpen = region.isExpanded();
                        host.importsToggled(FileView.this, importsOpen);
                        ApplicationManager.getApplication().invokeLater(FileView.this::refreshFolds, ModalityState.any(), o -> disposed);
                    }
                }
            }, this);
            ed.getInlayModel().addListener(new InlayModel.SimpleAdapter() {
                @Override public void onUpdated(@NotNull Inlay<?> inlay) {
                    if (!(inlay.getRenderer() instanceof PadRenderer)) realignLater();
                }

                @Override public void onAdded(@NotNull Inlay<?> inlay) {
                    if (!(inlay.getRenderer() instanceof PadRenderer)) realignLater();
                }

                @Override public void onRemoved(@NotNull Inlay<?> inlay) {
                    if (!(inlay.getRenderer() instanceof PadRenderer)) realignLater();
                }
            }, this);
        }
        if (sides.live() && right != null) {
            right.getDocument().addDocumentListener(new DocumentListener() {
                @Override public void documentChanged(@NotNull DocumentEvent event) {
                    if (((DocumentEx) event.getDocument()).isInBulkUpdate()) {
                        ApplicationManager.getApplication().invokeLater(FileView.this::typed, ModalityState.any(), o -> disposed);
                    } else {
                        typed();
                    }
                }
            }, this);
        }
        // The document may have changed between the diff off the UI thread and now.
        if (sides.live() && right != null) follow();
        refresh();
    }

    EditorEx editor(Side side) {
        return editors.get(side);
    }

    /** The editor that scrolls: the right one, or the only one. */
    EditorEx main() {
        return editors.containsKey(Side.RIGHT) ? editors.get(Side.RIGHT) : editors.get(Side.LEFT);
    }

    DiffModel model() {
        return model;
    }

    boolean importsOpen() {
        return importsOpen;
    }

    void setImportsOpen(boolean open) {
        if (open == importsOpen) return;
        importsOpen = open;
        refreshFolds();
    }

    void refresh() {
        paint();
        refreshFolds();
    }

    private void refreshFolds() {
        if (disposed) return;
        fold();
        align();
    }

    // ── colours ─────────────────────────────────────────────────────────────

    /** Changed lines in the IDE's diff colours; the words that differ stronger. An added or deleted file has none. */
    private void paint() {
        for (Side side : Side.values()) {
            for (RangeHighlighter h : highlighters.get(side)) h.dispose();
            highlighters.get(side).clear();
        }
        if (whole) return;
        List<Row> rows = model.rows;
        for (int start : model.changes) {
            int end = Steps.end(rows, start);
            Hunk hunk = model.hunkOf(start);
            TextDiffType type = hunk == null || (hunk.leftCount() > 0 && hunk.rightCount() > 0) ? TextDiffType.MODIFIED
                : hunk.leftCount() == 0 ? TextDiffType.INSERTED : TextDiffType.DELETED;
            boolean hasWords = false;
            for (int i = start; i <= end; i++) hasWords |= model.marks(i) != null;
            for (Side side : Side.values()) {
                EditorEx ed = editors.get(side);
                int[] lines = model.linesIn(side, start, end);
                if (ed == null || lines == null) continue;
                highlighters.get(side).addAll(DiffDrawUtil.createHighlighter(ed, lines[0] - 1, lines[1], type, hasWords));
                Document doc = ed.getDocument();
                for (int i = start; i <= end; i++) {
                    WordDiff.Marks m = model.marks(i);
                    int line = rows.get(i).line(side);
                    if (m == null || line == 0 || line > doc.getLineCount()) continue;
                    int base = doc.getLineStartOffset(line - 1), limit = doc.getLineEndOffset(line - 1);
                    for (int[] r : m.of(side)) {
                        if (base + r[1] > limit) continue;
                        highlighters.get(side).addAll(DiffDrawUtil.createInlineHighlighter(ed, base + r[0], base + r[1], type));
                    }
                }
            }
        }
    }

    // ── imports ─────────────────────────────────────────────────────────────

    /** Each block of imports is one line, "imports", until it is opened; both sides open and close together. */
    private void fold() {
        folding = true;
        try {
            for (Map.Entry<Side, EditorEx> e : editors.entrySet()) {
                Side side = e.getKey();
                EditorEx ed = e.getValue();
                Document doc = ed.getDocument();
                List<int[]> want = new ArrayList<>();
                for (int[] block : model.importBlocks()) {
                    int[] lines = model.linesIn(side, block[0], block[1]);
                    if (lines != null && lines[1] <= doc.getLineCount()) want.add(lines);
                }
                List<FoldRegion> have = folds.get(side);
                boolean same = have.size() == want.size();
                for (int i = 0; same && i < have.size(); i++) {
                    FoldRegion r = have.get(i);
                    same = r.isValid() && doc.getLineNumber(r.getStartOffset()) + 1 == want.get(i)[0]
                        && doc.getLineNumber(r.getEndOffset()) + 1 == want.get(i)[1]
                        && r.getStartOffset() == doc.getLineStartOffset(want.get(i)[0] - 1)
                        && r.getEndOffset() == doc.getLineEndOffset(want.get(i)[1] - 1);
                }
                boolean keep = same;
                ed.getFoldingModel().runBatchFoldingOperation(() -> {
                    if (!keep) {
                        for (FoldRegion r : have) if (r.isValid()) ed.getFoldingModel().removeFoldRegion(r);
                        have.clear();
                        for (int[] lines : want) {
                            FoldRegion r = ed.getFoldingModel().addFoldRegion(doc.getLineStartOffset(lines[0] - 1), doc.getLineEndOffset(lines[1] - 1), IMPORTS);
                            if (r != null) have.add(r);
                        }
                    }
                    for (FoldRegion r : have) r.setExpanded(importsOpen);
                }, true, false);
            }
        } finally {
            folding = false;
        }
    }

    // ── rows side by side ───────────────────────────────────────────────────

    private boolean realignQueued;

    private void realignLater() {
        if (aligning || realignQueued || disposed) return;
        realignQueued = true;
        ApplicationManager.getApplication().invokeLater(() -> {
            realignQueued = false;
            align();
        }, ModalityState.any(), o -> disposed);
    }

    /** Blank space under lines so that equal lines stand beside each other; nothing for a file in one editor. */
    void align() {
        if (disposed || editors.size() < 2) return;
        aligning = true;
        try {
            int lineHeight = main().getLineHeight();
            Map<Side, Map<Integer, Integer>> extras = new EnumMap<>(Side.class);
            for (Side side : Side.values()) extras.put(side, foreignBlocks(editors.get(side)));
            Set<Integer> open = new HashSet<>();
            if (importsOpen) for (int[] b : model.importBlocks()) open.add(b[0]);
            List<Alignment.Pad> want = Alignment.pads(model, open, lineHeight,
                (side, line) -> extras.get(side).getOrDefault(line, 0));
            for (Side side : Side.values()) reconcile(editors.get(side), pads.get(side), want, side);
            matchWidths();
        } finally {
            aligning = false;
        }
    }

    /**
     * The longest line of either side decides how far both can move sideways: the narrower side gets blank columns, so
     * that the two scroll together to the same place.
     */
    private void matchWidths() {
        EditorEx left = editors.get(Side.LEFT), right = editors.get(Side.RIGHT);
        int l = ViewerEditor.columns(left.getDocument()), r = ViewerEditor.columns(right.getDocument()), most = Math.max(l, r);
        for (EditorEx ed : List.of(left, right)) {
            int extra = most - (ed == left ? l : r);
            if (ed.getSettings().getAdditionalColumnsCount() != extra) ed.getSettings().setAdditionalColumnsCount(extra);
        }
    }

    /** The height of block inlays that are not the viewer's pads, by the line they stand under (0: above line 1). */
    private static Map<Integer, Integer> foreignBlocks(EditorEx ed) {
        Map<Integer, Integer> out = new HashMap<>();
        Document doc = ed.getDocument();
        for (Inlay<?> inlay : ed.getInlayModel().getBlockElementsInRange(0, doc.getTextLength())) {
            if (inlay.getRenderer() instanceof PadRenderer || !inlay.isValid()) continue;
            if (ed.getFoldingModel().isOffsetCollapsed(inlay.getOffset())) continue;
            int line = doc.getLineNumber(inlay.getOffset()) + 1;
            boolean above = inlay.getPlacement() == Inlay.Placement.ABOVE_LINE;
            out.merge(above ? line - 1 : line, inlay.getHeightInPixels(), Integer::sum);
        }
        return out;
    }

    private void reconcile(EditorEx ed, Map<Integer, Inlay<PadRenderer>> have, List<Alignment.Pad> want, Side side) {
        Document doc = ed.getDocument();
        // An inlay moves with the text: key each by the line it stands under now.
        Map<Integer, Inlay<PadRenderer>> now = new HashMap<>();
        for (Inlay<PadRenderer> inlay : have.values()) {
            if (!inlay.isValid()) continue;
            int line = inlay.getPlacement() == Inlay.Placement.ABOVE_LINE ? 0 : doc.getLineNumber(inlay.getOffset()) + 1;
            Inlay<PadRenderer> twin = now.put(line, inlay);
            if (twin != null) Disposer.dispose(twin);
        }
        have.clear();
        Map<Integer, Alignment.Pad> wanted = new HashMap<>();
        for (Alignment.Pad p : want) if (p.side() == side && p.line() <= doc.getLineCount()) wanted.put(p.line(), p);
        for (Map.Entry<Integer, Inlay<PadRenderer>> e : now.entrySet()) {
            if (!wanted.containsKey(e.getKey())) Disposer.dispose(e.getValue());
        }
        for (Alignment.Pad p : wanted.values()) {
            Inlay<PadRenderer> inlay = now.get(p.line());
            if (inlay != null) {
                PadRenderer r = inlay.getRenderer();
                if (r.space != p.space() || r.blank != p.blank()) {
                    r.space = p.space();
                    r.blank = p.blank();
                    inlay.update();
                }
            } else {
                boolean top = p.line() == 0;
                int offset = top ? 0 : doc.getLineEndOffset(p.line() - 1);
                inlay = ed.getInlayModel().addBlockElement(offset, new InlayProperties().relatesToPrecedingText(!top).showAbove(top)
                    .showWhenFolded(true).priority(PAD_PRIORITY), new PadRenderer(p.space(), p.blank()));
            }
            if (inlay != null) have.put(p.line(), inlay);
        }
    }

    // ── typing on the right ─────────────────────────────────────────────────

    /** The right side changed: the changed ranges follow at once, and the IDE's diff of the two texts settles them. */
    private void typed() {
        if (disposed) return;
        if (model.right.size() > FOLLOW_AT_ONCE) {
            rediff.poke();
            return;
        }
        if (!follow()) return;
        change = Math.min(change, model.changes.size() - 1);
        refresh();
        host.modelChanged(this);
        rediff.poke();
    }

    /** Brings the model to the right document's text with {@link HunkEdit}; false when it already was. */
    private boolean follow() {
        List<String> now = Rows.splitLines(editors.get(Side.RIGHT).getDocument().getImmutableCharSequence());
        List<String> was = model.right;
        int least = Math.min(was.size(), now.size()), a = 0, b = 0;
        while (a < least && was.get(a).equals(now.get(a))) a++;
        while (b < least - a && was.get(was.size() - 1 - b).equals(now.get(now.size() - 1 - b))) b++;
        if (a == was.size() && a == now.size()) return false;
        List<Hunk> hunks = HunkEdit.edit(model.hunks, model.left, now, a + 1, was.size() - a - b, now.size() - a - b);
        model = DiffModel.of(model.left, now, hunks, model.language, words);
        return true;
    }

    private record Rediffed(long stamp, DiffModel model) {}

    private void rediff() {
        if (disposed) return;
        Document doc = editors.get(Side.RIGHT).getDocument();
        DiffModel before = model;
        ReadAction.nonBlocking(() -> {
                long stamp = doc.getModificationStamp();
                List<String> right = Rows.splitLines(doc.getImmutableCharSequence());
                List<Hunk> hunks = Comparisons.hunks(before.left, right);
                if (hunks.equals(before.hunks) && right.equals(before.right)) return new Rediffed(stamp, null);
                return new Rediffed(stamp, DiffModel.of(before.left, right, hunks, before.language, words));
            })
            .expireWith(this)
            .finishOnUiThread(ModalityState.any(), r -> {
                if (disposed || r.model() == null || r.stamp() != doc.getModificationStamp()) return;
                model = r.model();
                change = Math.min(change, model.changes.size() - 1);
                refresh();
                host.modelChanged(this);
            })
            .submit(AppExecutorUtil.getAppExecutorService());
    }

    // ── scrolling together ──────────────────────────────────────────────────

    private VisibleAreaListener follow(EditorEx from, EditorEx to) {
        return e -> {
            if (syncing) return;
            syncing = true;
            try {
                Rectangle r = from.getScrollingModel().getVisibleArea();
                to.getScrollingModel().disableAnimation();
                to.getScrollingModel().scroll(r.x, r.y);
                to.getScrollingModel().enableAnimation();
            } finally {
                syncing = false;
            }
        };
    }

    // ── components under a line ─────────────────────────────────────────────

    /** Opens a closed block of imports that holds the line, so a component under it shows. */
    void reveal(Side side, int line) {
        int row = model.rowOf(side, line);
        if (row >= 0 && model.rows.get(row).inImports() && !importsOpen) {
            importsOpen = true;
            host.importsToggled(this, true);
            refreshFolds();
        }
    }

    JComponent component(Side side) {
        EditorEx ed = editors.get(side);
        return ed == null ? null : ed.getComponent();
    }

    private Document textDocument(String text) {
        Document d = EditorFactory.getInstance().createDocument(StringUtil.convertLineSeparators(text == null ? "" : text));
        d.setReadOnly(true);
        return d;
    }

    @Override public void dispose() {
        disposed = true;
        rediff.close();
        for (EditorEx ed : editors.values()) {
            if (!ed.isDisposed()) EditorFactory.getInstance().releaseEditor(ed);
        }
        editors.clear();
    }
}
