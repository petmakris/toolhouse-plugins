package com.petros.ireview.viewer;

import com.google.gson.JsonObject;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonShortcuts;
import com.intellij.openapi.actionSystem.DataKey;
import com.intellij.openapi.actionSystem.DataSink;
import com.intellij.openapi.actionSystem.UiDataProvider;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.LogicalPosition;
import com.intellij.openapi.editor.SelectionModel;
import com.intellij.openapi.editor.event.CaretEvent;
import com.intellij.openapi.editor.event.CaretListener;
import com.intellij.openapi.editor.event.SelectionEvent;
import com.intellij.openapi.editor.event.SelectionListener;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.FileEditorManagerEvent;
import com.intellij.openapi.fileEditor.FileEditorManagerListener;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ex.ToolWindowManagerListener;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComponent;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * The diff viewer of one project: the bar, the two panes, the file tree over them, the settings at the right and the
 * conversations between the lines, over a /web-diff session or git. As the page, it leaves test code and viewed files
 * out of the tree, the counts and the keys when asked, shows All or Unstaged, frames the lines Claude points at
 * ({@code __point__}) and tells the session where the reader is ({@code __here__}). It lives in its editor tab
 * ({@link ViewerTab}); its body moves over the whole window in full screen ({@link FullScreen}). Git, HTTP and the
 * diffs run off the UI thread; everything else on it.
 */
public final class DiffViewer extends JPanel implements Disposable {
    private static final Logger LOG = Logger.getInstance(DiffViewer.class);

    /** The viewer the focus is in: the viewer's actions act on it, and the promoter puts them first. */
    public static final DataKey<DiffViewer> KEY = DataKey.create("com.petros.ireview.viewer.DiffViewer");

    private final Project project;
    private final ViewerMemory memory = ViewerStore.get().memory();
    private final Body body = new Body();
    private final ViewerBar bar;
    private final DiffPanes panes;
    private final FileTree<Listed> tree;
    private final SettingsPanel settings;
    private final Chip hideTestsChip;
    private final Chip hideViewedChip;
    private final JBLabel blank = new JBLabel("", SwingConstants.CENTER);
    private final Talks talks;
    private final FullScreen full;
    private final Settle telling = new Settle(() -> ui(this::tellNow), 200);
    private String checkout = "";
    private Sources sources;
    private DiffSource source;
    private Sources.Choice choice;
    /** The files of the view shown, in the tree's order, hidden ones included: a link still opens a hidden file. */
    private List<Listed> order = List.of();
    /** All changes, and only the unstaged ones (null when the source has no such view), in the tree's order. */
    private List<Listed> allFiles = List.of();
    private List<Listed> unstagedFiles;
    private int at = -1;
    private int loading;
    /** The newest listing asked for: an older one that arrives after it is dropped. */
    private int listings;
    private boolean treeOpen;
    private boolean settingsOpen;
    private AWTEventListener outside;
    /** The marks Unmark all viewed took, while Undo can put them back; null otherwise. */
    private Map<String, Map<String, String>> unmarked;
    /** The lines Claude pointed at, framed until a click in the code. */
    private record Lit(String path, Side side, int line, int last) {}
    private Lit lit;
    private String told = "";
    private boolean barShown = true;
    private boolean disposed;
    private ViewerBar.Source shownSource;
    private List<Sources.Choice> offered = List.of();
    private final List<ViewerBar.Source> offeredBar = new ArrayList<>();

    public DiffViewer(@NotNull Project project) {
        super(new BorderLayout());
        this.project = project;
        panes = new DiffPanes(project, this);
        bar = new ViewerBar(new BarHandler(), IdePalette::current);
        tree = new FileTree<>(rootName(), new TreeHost(), new FileTree.Memory() {
            @Override public Set<String> closed() { return Set.copyOf(mine().closed); }

            @Override public void keep(Set<String> closed) { mine().closed = new ArrayList<>(closed); }
        }, IdePalette::current, FileIcons::of);
        tree.setVisible(false);
        hideTestsChip = new Chip("Hide tests", "Test code leaves the tree, the counts and the keys", Chip.Look.FRAME, IdePalette::current,
            () -> hide(true, !mine().hideTests));
        hideViewedChip = new Chip("Hide viewed", "A viewed file leaves the tree, the counts and the keys", Chip.Look.FRAME, IdePalette::current,
            () -> hide(false, !mine().hideViewed));
        JPanel chips = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), JBUI.scale(8)));
        chips.setOpaque(false);
        chips.add(hideTestsChip);
        chips.add(hideViewedChip);
        tree.setTop(chips);
        settings = new SettingsPanel(new SettingsHost(), IdePalette::current);
        settings.setVisible(false);
        blank.setForeground(UIUtil.getContextHelpForeground());
        blank.setVisible(false);
        talks = new Talks(panes, new TalkHost(), IdePalette::current);
        Disposer.register(this, talks);
        full = new FullScreen(project, body, this::home, shown -> {
            barShown = shown;
            body.revalidate();
            body.repaint();
        }, JBUI.scale(ViewerBar.HEIGHT));
        Disposer.register(this, full);
        body.add(panes, JLayeredPane.DEFAULT_LAYER);
        body.add(blank, JLayeredPane.DEFAULT_LAYER);
        body.add(tree, JLayeredPane.PALETTE_LAYER);
        body.add(settings, JLayeredPane.PALETTE_LAYER);
        body.add(bar, JLayeredPane.MODAL_LAYER);
        add(body, BorderLayout.CENTER);
        if (memory.fontSize > 0) panes.setFontSize(memory.fontSize);
        panes.setLineNumbers(memory.numbers);
        panes.addListener(new PanesListener(), this);
        Disposer.register(this, telling::close);
        // Esc closes the settings while they are open, wherever the focus is in the viewer.
        new DumbAwareAction() {
            @Override public void actionPerformed(@NotNull AnActionEvent e) { closeSettings(); }

            @Override public void update(@NotNull AnActionEvent e) { e.getPresentation().setEnabled(settingsOpen); }

            @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
        }.registerCustomShortcutSet(CommonShortcuts.ESCAPE, body, this);
        // The session hears where the reader is: the caret or the selection of either side.
        EditorFactory.getInstance().getEventMulticaster().addCaretListener(new CaretListener() {
            @Override public void caretPositionChanged(@NotNull CaretEvent e) { if (ours(e.getEditor())) tell(); }
        }, this);
        EditorFactory.getInstance().getEventMulticaster().addSelectionListener(new SelectionListener() {
            @Override public void selectionChanged(@NotNull SelectionEvent e) { if (ours(e.getEditor())) tell(); }
        }, this);
        follow();
        start();
    }

    // ── start: the checkout, the sources, the first file ──────────────────

    private void start() {
        String base = project.getBasePath();
        if (base == null) {
            say("No project folder");
            return;
        }
        CompletableFuture.supplyAsync(() -> {
            Path root = Path.of(base);
            try {
                root = Path.of(new GitCli(root).text("rev-parse", "--show-toplevel"));
            } catch (Exception e) {
                LOG.info("diff viewer: " + base + " is not in a git checkout: " + e.getMessage());
            }
            Sources s = new Sources(project, root, now -> ui(this::offer));
            // A tab closed meanwhile still releases the session client.
            if (!Disposer.tryRegister(this, s)) {
                Disposer.dispose(s);
                return null;
            }
            s.waitListed(1500);
            return s;
        }, AppExecutorUtil.getAppExecutorService()).whenComplete((s, err) -> ui(() -> {
            if (err != null) {
                LOG.warn("diff viewer: the sources did not start", err);
                say("The viewer did not start: " + root(err).getMessage());
                return;
            }
            if (s == null) return;
            sources = s;
            checkout = s.root().toString();
            // Claude points at lines of the session shown: web_diff.point writes __point__.
            s.client().addListener(new WebDiffSessionClient.Listener() {
                @Override public void onItemChanged(String sid, String anchor, long version) {
                    if ("__point__".equals(anchor)) pointed(sid);
                    // The follower beats: the Live dot fills once saved files arrive, as the page's does.
                    if ("__live__".equals(anchor)) ui(() -> { if (source instanceof WebDiffSource w && w.sid().equals(sid)) showSource(); });
                }
            });
            use(s.first(mine().base, mine().newest));
        }));
    }

    /** Shows the files of a source; the one shown before is disposed. */
    void use(Sources.Choice c) {
        if (disposed || sources == null) return;
        if (source != null) Disposer.dispose(source);
        choice = c;
        mine().base = c.key();
        mine().newest = sources.newest();
        DiffSource s = sources.open(c);
        source = s;
        Disposer.register(this, s);
        s.addListener(paths -> ui(() -> { if (s == source) relist(paths); }));
        talks.attach(s instanceof WebDiffSource w ? w.client() : null, s instanceof WebDiffSource w ? w.sid() : null);
        at = -1;
        lit = null;
        unmarked = null;
        say("");
        int asked = ++listings;
        s.listing().whenComplete((listing, err) -> ui(() -> {
            if (s != source || asked != listings) return;
            if (err != null) {
                say("The diff did not load: " + root(err).getMessage());
                return;
            }
            setFiles(listing);
            showSource();
            String last = mine().lastFile;
            int i = 0;
            for (int k = 0; k < order.size(); k++) if (order.get(k).path().equals(last)) i = k;
            if (order.isEmpty()) say("No changes");
            else go(out(order.get(i)) ? nearest(i) : i, DiffPanes.Landing.FIRST);
        }));
    }

    private void setFiles(DiffSource.Listing listing) {
        allFiles = inTreeOrder(listing.all());
        unstagedFiles = listing.unstaged() == null ? null : inTreeOrder(listing.unstaged());
        order = unstaged() ? unstagedFiles : allFiles;
        arrange();
    }

    private List<Listed> inTreeOrder(List<DiffFile> files) {
        List<Listed> listed = new ArrayList<>();
        for (DiffFile f : files) listed.add(new Listed(f));
        return FileGroups.inOrder(FileGroups.tree(listed, Listed::path, rootName()));
    }

    /** The Unstaged view is shown: only what is not staged, against what is. */
    public boolean unstaged() {
        return unstagedFiles != null && "unstaged".equals(mine().view);
    }

    // ── files ───────────────────────────────────────────────────────────────

    /** Shows file {@code index} of the view's order. */
    void go(int index, DiffPanes.Landing landing) {
        go(index, landing, null);
    }

    /** Shows file {@code index}; {@code then} runs once it is on screen. */
    private void go(int index, DiffPanes.Landing landing, Runnable then) {
        if (source == null || index < 0 || index >= order.size()) return;
        at = index;
        DiffFile f = order.get(index).file();
        int mine = ++loading;
        boolean focus = focusInside();
        heads();
        tree.refresh(order.get(index));
        mine().lastFile = f.path();
        DiffSource s = source;
        s.load(f).whenComplete((sides, err) -> ui(() -> {
            if (mine != loading || s != source) return;
            if (err != null) {
                say("The file did not load: " + root(err).getMessage());
                return;
            }
            say("");
            panes.show(sides, landing).thenRun(() -> {
                if (mine != loading) return;
                shown();
                if (then != null) then.run();
                else if (focus) focusCode();
            });
        }));
    }

    private void shown() {
        heads();
        talks.shown();
        // Lines Claude pointed at in this file stay framed until a click in the code.
        if (lit != null && at >= 0 && at < order.size() && lit.path().equals(order.get(at).path())) panes.frame(lit.side(), lit.line(), lit.last(), false);
        tell();
    }

    /** The bar's file, place, counts, arrows and viewed mark. */
    private void heads() {
        if (at < 0 || at >= order.size()) return;
        Listed on = order.get(at);
        DiffFile f = on.file();
        DiffModel m = f.path().equals(panes.shownPath()) ? panes.model() : null;
        Counts c = m == null ? null : m.counts;
        List<Listed> listed = tree.order();
        bar.setFile(f.name(), f.folder(), listed.indexOf(on), listed.size(), c == null ? f.added() : c.added(), c == null ? f.removed() : c.removed());
        bar.setMoves(inRange(beyond(-1)), inRange(beyond(1)));
        bar.setSeen(seen(on));
    }

    /** The view has no file: a file still loading is not shown any more. */
    private void nothing() {
        at = -1;
        loading++;
        say("No changes");
    }

    private boolean inRange(int i) {
        return i >= 0 && i < order.size();
    }

    /** The source says some files changed: the lists again, and the file on screen when it is one of them. */
    private void relist(List<String> paths) {
        DiffSource s = source;
        int asked = ++listings;
        s.listing().whenComplete((listing, err) -> ui(() -> {
            if (s != source || asked != listings || err != null) return;
            String path = at >= 0 && at < order.size() ? order.get(at).path() : null;
            int was = at;
            setFiles(listing);
            int same = indexOf(order, path);
            if (order.isEmpty()) {
                nothing();
                return;
            }
            if (same < 0) {
                // The file on screen has no change left in this view: the nearest one to read.
                go(nearest(Math.min(Math.max(was, 0), order.size() - 1)), DiffPanes.Landing.FIRST);
                return;
            }
            at = same;
            heads();
            tree.refresh(order.get(at));
            if (paths.isEmpty() || paths.contains(path)) reload(null);
        }));
    }

    /**
     * The file on screen again, from the source: the line in view, the cursor and a comment being written stay;
     * {@code then} runs after.
     */
    private void reload(Runnable then) {
        DiffFile f = order.get(at).file();
        DiffSource s = source;
        int mine = ++loading;
        s.load(f).whenComplete((sides, err) -> ui(() -> {
            if (mine != loading || s != source || err != null) return;
            FileSides was = panes.sides();
            // The right side is the project's own document: what is typed is on screen already.
            if (was != null && sides.live() && was.live() && was.rightFile().equals(sides.rightFile())
                && java.util.Objects.equals(was.left(), sides.left()) && was.file().status() == sides.file().status()) {
                heads(); // the cards stay, with what is typed in them and the focus
                if (then != null) then.run();
                return;
            }
            DiffModel m = panes.model();
            List<String> wasLeft = m == null ? List.of() : m.lines(Side.LEFT), wasRight = m == null ? List.of() : m.lines(Side.RIGHT);
            int[] caret = caret();
            String typing = talks.focused();
            boolean focus = focusInside();
            panes.update(sides).thenRun(() -> {
                if (mine != loading) return;
                talks.moved(wasLeft, wasRight);
                shown();
                restoreCaret(caret, wasLeft, wasRight);
                if (typing != null) talks.focus(typing);
                else if (focus) focusCode();
                if (then != null) then.run();
            });
        }));
    }

    /** The caret of the side it is on: {side, line, column}, or null. */
    private int[] caret() {
        for (Side side : Side.values()) {
            EditorEx ed = panes.editor(side);
            if (ed != null && ed.getContentComponent().isFocusOwner()) {
                LogicalPosition p = ed.getCaretModel().getLogicalPosition();
                return new int[]{side.ordinal(), p.line + 1, p.column};
            }
        }
        return null;
    }

    private void restoreCaret(int[] caret, List<String> wasLeft, List<String> wasRight) {
        if (caret == null) return;
        Side side = Side.values()[caret[0]];
        EditorEx ed = panes.editor(side);
        DiffModel m = panes.model();
        if (ed == null || m == null) return;
        int line = LineFollow.follows(side == Side.LEFT ? wasLeft : wasRight, m.lines(side), caret[1]);
        if (line < 1 || line > ed.getDocument().getLineCount()) return;
        ed.getCaretModel().moveToLogicalPosition(new LogicalPosition(line - 1, caret[2]));
    }

    /** The next or previous file to read: a hidden or viewed one, or one whose imports alone changed, is passed over. */
    void nextFile(int by) {
        int i = beyond(by);
        if (inRange(i)) go(i, DiffPanes.Landing.FIRST);
    }

    void step(int by) {
        if (panes.model() == null) {
            int i = beyond(by);
            if (inRange(i)) go(i, by < 0 ? DiffPanes.Landing.LAST : DiffPanes.Landing.FIRST);
        } else {
            panes.step(by);
        }
    }

    /** Files with nothing to read, as the page's {@code toRead} has them the other way round. */
    private boolean[] skips() {
        boolean[] skip = new boolean[order.size()];
        for (int i = 0; i < skip.length; i++) {
            Listed f = order.get(i);
            skip[i] = f.quiet() || seen(f) || out(f);
        }
        return skip;
    }

    private int beyond(int by) {
        return Steps.beyond(skips(), at, by);
    }

    private int nearest(int i) {
        return Steps.nearest(skips(), i);
    }

    private static int indexOf(List<Listed> files, String path) {
        if (files == null || path == null) return -1;
        for (int k = 0; k < files.size(); k++) if (files.get(k).path().equals(path)) return k;
        return -1;
    }

    // ── viewed and hidden ───────────────────────────────────────────────────

    private String seenKey(boolean part) {
        return choice.key() + (part ? ViewerMemory.UNSTAGED : "");
    }

    private boolean seen(Listed f) {
        return seen(f, unstaged());
    }

    private boolean seen(Listed f, boolean part) {
        return source != null && choice != null && memory.seen(checkout, seenKey(part), f.path(), source.version(f.file()));
    }

    /** Out of the tree, its counts and the keys; a link still opens it. A file with unsaved text is never out of sight. */
    private boolean out(Listed f) {
        return out(f, unstaged());
    }

    private boolean out(Listed f, boolean part) {
        ViewerMemory.Checkout c = mine();
        return ((c.hideTests && TestPaths.isTest(f.path())) || (c.hideViewed && seen(f, part))) && !unsaved(f);
    }

    private boolean unsaved(Listed f) {
        if (source == null || source.kind() != DiffSource.Kind.LIVE) return false;
        String root = source.checkout().isEmpty() ? checkout : source.checkout();
        Path want = Path.of(root).resolve(f.path()).normalize();
        // The few unsaved documents, not a look-up of every file: that reads the IDE's file records on the UI thread.
        FileDocumentManager fdm = FileDocumentManager.getInstance();
        for (var d : fdm.getUnsavedDocuments()) {
            VirtualFile vf = fdm.getFile(d);
            if (vf != null && vf.isInLocalFileSystem() && vf.toNioPath().equals(want)) return true;
        }
        return false;
    }

    /** ✓: marks the file viewed and opens the next one to read; on a viewed file it takes the mark away. */
    void markSeen() {
        if (at < 0 || at >= order.size() || choice == null) return;
        Listed f = order.get(at);
        boolean was = seen(f);
        int next = nearest(at + 1);
        setSeen(f, !was);
        if (!was && inRange(next) && next != at) go(next, DiffPanes.Landing.FIRST);
    }

    private void setSeen(Listed f, boolean on) {
        memory.setSeen(checkout, seenKey(unstaged()), f.path(), source.version(f.file()), on);
        arrange();
    }

    /** Hide tests ({@code tests}) or Hide viewed, on or off; the file on screen gives way when it is hidden now. */
    void hide(boolean tests, boolean on) {
        if (tests) mine().hideTests = on;
        else mine().hideViewed = on;
        arrange();
        if (at >= 0 && at < order.size() && out(order.get(at))) {
            int next = nearest(at);
            if (next != at && inRange(next)) go(next, DiffPanes.Landing.FIRST);
        }
    }

    /** Takes every viewed mark of the source off; pressed again before the settings close, puts them back. */
    void unmarkAll() {
        if (choice == null) return;
        if (unmarked != null) {
            memory.putBack(checkout, unmarked);
            unmarked = null;
        } else {
            unmarked = memory.unmarkAll(checkout, choice.key());
        }
        arrange();
    }

    /** The tree, its counts and the switches, after a mark, a switch, a view or the files changed. */
    private void arrange() {
        boolean part = unstaged();
        List<Listed> shown = new ArrayList<>();
        for (Listed f : order) if (!out(f, part)) shown.add(f);
        tree.setFiles(shown);
        bar.setViews(unstagedFiles != null, count(allFiles, false), count(unstagedFiles, true), part);
        hideTestsChip.set(mine().hideTests, tests());
        hideViewedChip.set(mine().hideViewed, viewed());
        if (settingsOpen) settings.refresh();
        heads();
        if (treeOpen) tree.repaint();
    }

    private int count(List<Listed> files, boolean part) {
        if (files == null) return 0;
        int n = 0;
        for (Listed f : files) if (!out(f, part)) n++;
        return n;
    }

    private int tests() {
        int n = 0;
        for (Listed f : order) if (TestPaths.isTest(f.path())) n++;
        return n;
    }

    private int viewed() {
        int n = 0;
        for (Listed f : order) if (seen(f)) n++;
        return n;
    }

    // ── All and Unstaged ────────────────────────────────────────────────────

    /** Both views show the files on disk on the right, so the lines in view stay where they are. */
    void setView(boolean part) {
        if (unstagedFiles == null || part == unstaged()) return;
        String path = at >= 0 && at < order.size() ? order.get(at).path() : null;
        mine().view = part ? "unstaged" : "all";
        talks.dropAsking();
        order = part ? unstagedFiles : allFiles;
        arrange();
        int same = indexOf(order, path);
        if (order.isEmpty()) {
            nothing();
            return;
        }
        if (same < 0) {
            go(nearest(0), DiffPanes.Landing.FIRST);
            return;
        }
        at = same;
        heads();
        // The next change is the first one from the top of the screen on.
        reload(panes::changeFromView);
    }

    // ── lines Claude points at, and where the reader is ─────────────────────

    /** The session wrote {@code __point__}: when it is the session shown, its place is read and shown. */
    private void pointed(String sid) {
        CompletableFuture.supplyAsync(() -> {
            try {
                return sources.client().item(sid, "__point__");
            } catch (Exception e) {
                LOG.info("diff viewer: the place pointed at did not load: " + e.getMessage());
                return null;
            }
        }, AppExecutorUtil.getAppExecutorService()).thenAccept(p -> ui(() -> {
            if (p == null || !(source instanceof WebDiffSource w) || !w.sid().equals(sid)) return;
            point(WebDiffSessionClient.str(p, "path"), "l".equals(WebDiffSessionClient.str(p, "side")) ? Side.LEFT : Side.RIGHT,
                p.has("line") ? p.get("line").getAsInt() : 0, p.has("last") ? p.get("last").getAsInt() : 0);
        }));
    }

    /**
     * Opens a file at lines {@code line} to {@code last} of a side and frames them until a click in the code; the
     * viewer's tab comes to the front of its window. The old side, and a file with nothing unstaged, are only among
     * all changes. A hidden file opens too.
     */
    public void point(String path, Side side, int line, int last) {
        if (source == null || line < 1 || indexOf(allFiles, path) < 0) return;
        if (unstaged() && (side == Side.LEFT || indexOf(unstagedFiles, path) < 0)) {
            mine().view = "all";
            talks.dropAsking();
            order = allFiles;
            arrange();
        }
        int i = indexOf(order, path);
        if (i < 0) return;
        front();
        lit = new Lit(path, side, line, Math.max(line, last));
        told = ""; // whoever pointed waits to hear that the viewer moved, also when it stood there already
        Runnable frame = () -> {
            panes.frame(side, line, Math.max(line, last), true);
            tell();
        };
        if (i == at && path.equals(panes.shownPath())) frame.run();
        else go(i, DiffPanes.Landing.TOP, frame);
    }

    /** The viewer's tab is chosen in its window; in full screen the viewer is in front already. */
    private void front() {
        if (full.on()) return;
        FileEditorManager.getInstance(project).openFile(ViewerService.get(project).file(), false);
    }

    private boolean ours(Editor e) {
        return e != null && (e == panes.editor(Side.LEFT) || e == panes.editor(Side.RIGHT));
    }

    private void tell() {
        if (source instanceof WebDiffSource) telling.poke();
    }

    /** Writes {@code __here__} as the page does: the file, and the lines selected or framed, else the caret's line. */
    private void tellNow() {
        if (!(source instanceof WebDiffSource w) || at < 0 || at >= order.size() || !body.isShowing()) return;
        String path = order.get(at).path();
        JsonObject here = new JsonObject();
        here.addProperty("view", unstaged() ? "unstaged" : "all");
        here.addProperty("path", path);
        EditorEx ed = focusedEditor();
        Side side = ed == null ? null : ed == panes.editor(Side.LEFT) ? Side.LEFT : Side.RIGHT;
        SelectionModel sel = ed == null ? null : ed.getSelectionModel();
        boolean picked = sel != null && sel.hasSelection();
        boolean framed = !picked && lit != null && lit.path().equals(path) && panes.framed();
        int line = 0, last = 0;
        String text = "";
        if (framed) {
            side = lit.side();
            line = lit.line();
            last = lit.last();
        } else if (picked) {
            var doc = ed.getDocument();
            line = doc.getLineNumber(sel.getSelectionStart()) + 1;
            int end = sel.getSelectionEnd();
            last = doc.getLineNumber(end) + 1;
            // A selection that ends before the first letter of a line does not hold that line.
            if (last > line && end == doc.getLineStartOffset(last - 1)) last--;
            text = sel.getSelectedText() == null ? "" : sel.getSelectedText();
        } else if (ed != null) {
            line = ed.getCaretModel().getLogicalPosition().line + 1;
            last = line;
        }
        here.addProperty("side", side == null ? "" : side == Side.LEFT ? "l" : "r");
        here.addProperty("line", line);
        here.addProperty("last", last);
        here.addProperty("text", text);
        String now = here.toString();
        if (now.equals(told)) return;
        told = now;
        here.addProperty("at", System.currentTimeMillis() / 1000.0);
        WebDiffSessionClient client = w.client();
        String sid = w.sid();
        CompletableFuture.runAsync(() -> {
            try {
                client.putItem(sid, "__here__", here);
            } catch (Exception e) {
                ui(() -> told = "");
                LOG.info("diff viewer: the session does not know the place: " + e.getMessage());
            }
        }, AppExecutorUtil.getAppExecutorService());
    }

    // ── the tree, the settings, full screen, size ───────────────────────────

    void toggleTree() {
        if (treeOpen) closeTree();
        else openTree();
    }

    private void openTree() {
        treeOpen = true;
        tree.setVisible(true);
        body.revalidate();
        body.doLayout();
        tree.reveal(at >= 0 && at < order.size() ? order.get(at) : null);
    }

    private void closeTree() {
        treeOpen = false;
        tree.setVisible(false);
        body.revalidate();
        body.repaint();
        focusCode();
    }

    boolean treeOpen() {
        return treeOpen;
    }

    void toggleSettings() {
        if (settingsOpen) closeSettings();
        else openSettings();
    }

    private void openSettings() {
        settingsOpen = true;
        unmarked = null;
        settings.refresh();
        settings.setVisible(true);
        bar.setSettings(true);
        body.revalidate();
        body.doLayout();
        settings.focusFirst();
        // A click outside the panel closes it; the settings button closes it by itself.
        outside = e -> {
            if (e.getID() != MouseEvent.MOUSE_PRESSED || !(e.getSource() instanceof Component c)) return;
            if (SwingUtilities.isDescendingFrom(c, settings) || SwingUtilities.isDescendingFrom(c, bar.settingsButton())) return;
            ApplicationManager.getApplication().invokeLater(this::closeSettings, ModalityState.any());
        };
        Toolkit.getDefaultToolkit().addAWTEventListener(outside, AWTEvent.MOUSE_EVENT_MASK);
    }

    void closeSettings() {
        if (!settingsOpen) return;
        settingsOpen = false;
        unmarked = null;
        if (outside != null) Toolkit.getDefaultToolkit().removeAWTEventListener(outside);
        outside = null;
        settings.setVisible(false);
        bar.setSettings(false);
        body.revalidate();
        body.repaint();
        if (!treeOpen) focusCode();
    }

    public boolean settingsOpen() {
        return settingsOpen;
    }

    void toggleFull() {
        full.toggle();
        bar.setFull(full.on());
        body.revalidate();
        body.repaint();
        ApplicationManager.getApplication().invokeLater(this::focusCode, ModalityState.any());
    }

    public boolean fullScreen() {
        return full.on();
    }

    /** Puts the body back into the tab, after full screen. */
    private void home() {
        if (body.getParent() != this) add(body, BorderLayout.CENTER);
        revalidate();
        repaint();
    }

    void bigger(int by) {
        int size = Math.max(8, Math.min(28, panes.fontSize() + by));
        panes.setFontSize(size);
        memory.fontSize = size;
        if (settingsOpen) settings.refresh();
    }

    private void numbersOn(boolean on) {
        panes.setLineNumbers(on);
        memory.numbers = on;
        if (settingsOpen) settings.refresh();
    }

    // ── the source button ───────────────────────────────────────────────────

    private void showSource() {
        DiffSource s = source;
        if (s == null) return;
        ViewerBar.Source b = switch (s.kind()) {
            case LIVE -> ViewerBar.Source.live(true);
            // The label is "#123", or "Pull request" when the session gave no number.
            case PULL_REQUEST -> new ViewerBar.Source(s.label(), s.link(), false, true);
            case REVISIONS -> new ViewerBar.Source(s.label(), null, false, true);
        };
        shownSource = b;
        offer();
        if (s instanceof WebDiffSource w && s.kind() == DiffSource.Kind.LIVE) {
            CompletableFuture.supplyAsync(() -> sources.alive(w.sid()), AppExecutorUtil.getAppExecutorService())
                .thenAccept(alive -> ui(() -> {
                    if (s != source) return;
                    shownSource = ViewerBar.Source.live(alive);
                    bar.setSource(shownSource);
                }));
        }
    }

    /** The bar's list of sources: every session of the checkout, then git. */
    private void offer() {
        if (sources == null) return;
        offered = sources.choices();
        offeredBar.clear();
        for (Sources.Choice c : offered) {
            String mark = choice != null && c.key().equals(choice.key()) ? "✓ " : "";
            offeredBar.add(new ViewerBar.Source(mark + c.title(), null, false, true));
        }
        if (shownSource != null) bar.setSource(shownSource);
    }

    private void pick(ViewerBar.Source s) {
        int i = offeredBar.indexOf(s);
        if (i < 0 || i >= offered.size()) return;
        Sources.Choice c = offered.get(i);
        if (c instanceof Sources.Git g && g.base() instanceof GitDiffSource.Base.Revision r && r.revision().isEmpty()) {
            String typed = Messages.showInputDialog(project, "Compare the files on disk with", "Diff Viewer", null);
            if (typed == null || typed.isBlank()) return;
            c = new Sources.Git(new GitDiffSource.Base.Revision(typed.trim()));
        }
        use(c);
    }

    // ── focus ───────────────────────────────────────────────────────────────

    /** The code the focus goes to: the right side, else the left one. */
    public JComponent focusTarget() {
        EditorEx ed = panes.editor(Side.RIGHT) != null ? panes.editor(Side.RIGHT) : panes.editor(Side.LEFT);
        return ed != null ? ed.getContentComponent() : body;
    }

    void focusCode() {
        if (disposed) return;
        JComponent target = focusTarget();
        if (target.isShowing()) target.requestFocusInWindow();
    }

    /** The side the focus is in, else the right one, else the left one. */
    private EditorEx focusedEditor() {
        for (Side side : Side.values()) {
            EditorEx ed = panes.editor(side);
            if (ed != null && ed.getContentComponent().isFocusOwner()) return ed;
        }
        return panes.editor(Side.RIGHT) != null ? panes.editor(Side.RIGHT) : panes.editor(Side.LEFT);
    }

    private boolean focusInside() {
        Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        return owner == null || SwingUtilities.isDescendingFrom(owner, body);
    }

    // ── following the IDE ───────────────────────────────────────────────────

    /** Full screen ends when another tab is chosen or a tool window opens, so what they show is never hidden under it. */
    private void follow() {
        var bus = project.getMessageBus().connect(this);
        bus.subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, new FileEditorManagerListener() {
            @Override public void selectionChanged(@NotNull FileEditorManagerEvent event) {
                if (full.on() && !(event.getNewFile() instanceof ViewerFile)) toggleFull();
                if (event.getNewFile() instanceof ViewerFile) tell();
            }
        });
        bus.subscribe(ToolWindowManagerListener.TOPIC, new ToolWindowManagerListener() {
            @Override public void toolWindowShown(@NotNull com.intellij.openapi.wm.ToolWindow toolWindow) {
                if (full.on()) toggleFull();
            }
        });
    }

    // ── plumbing ────────────────────────────────────────────────────────────

    private ViewerMemory.Checkout mine() {
        return memory.checkout(checkout.isEmpty() ? String.valueOf(project.getBasePath()) : checkout);
    }

    private String rootName() {
        String base = project.getBasePath();
        return base == null ? "" : Path.of(base).getFileName().toString();
    }

    private void say(String text) {
        blank.setText(text);
        blank.setVisible(!text.isEmpty());
        // A message stands alone: panes left from the file before would contradict the bar.
        panes.setVisible(text.isEmpty());
        body.revalidate();
        body.repaint();
    }

    private void ui(Runnable r) {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (!disposed && !project.isDisposed()) r.run();
        }, ModalityState.any());
    }

    private static Throwable root(Throwable t) {
        while (t.getCause() != null && t != t.getCause()) t = t.getCause();
        return t;
    }

    @Override public void dispose() {
        disposed = true;
        if (outside != null) Toolkit.getDefaultToolkit().removeAWTEventListener(outside);
        outside = null;
        if (full.on()) full.leave();
    }

    // ── for tests and the harness ───────────────────────────────────────────

    public DiffPanes panes() { return panes; }

    public ViewerBar bar() { return bar; }

    public FileTree<?> tree() { return tree; }

    public JComponent settingsPanel() { return settings; }

    public DiffSource source() { return source; }

    public int fileIndex() { return at; }

    public int fileCount() { return order.size(); }

    /** The files the tree lists now, in its order. */
    public List<String> listed() {
        List<String> out = new ArrayList<>();
        for (Listed f : tree.order()) out.add(f.path());
        return out;
    }

    /** The bar's views as they read: "All 72", "Unstaged 27", or nothing when the source has one view. */
    public List<String> views() {
        if (unstagedFiles == null) return List.of();
        return List.of(bar.viewChip(false).text(), bar.viewChip(true).text());
    }

    /** The lines framed now: "path:side:line-last", or "". */
    public String framed() {
        return lit == null || !panes.framed() ? "" : lit.path() + ":" + lit.side() + ":" + lit.line() + "-" + lit.last();
    }

    public String filePath() { return at >= 0 && at < order.size() ? order.get(at).path() : null; }

    public JComponent body() { return body; }

    Talks talks() { return talks; }

    /** Shows the file at {@code path}; false when it is not in the diff. */
    public boolean open(String path) {
        int k = indexOf(order, path);
        if (k < 0) return false;
        go(k, DiffPanes.Landing.FIRST);
        return true;
    }

    /** Marks a file viewed or not, as a click on its tick in the tree does. */
    public boolean tick(String path) {
        int k = indexOf(order, path);
        if (k < 0) return false;
        setSeen(order.get(k), !seen(order.get(k)));
        return true;
    }

    public void lineClicked(Side side, int line) {
        talks.click(side, line);
    }

    public int conversations() { return talks.cardCount(); }

    public List<String> conversationAnchors() { return talks.openAnchors(); }

    public Conversation conversation(String anchor) { return talks.card(anchor); }

    public void pickSource(String key) {
        if (sources == null) return;
        for (Sources.Choice c : sources.choices()) if (c.key().equals(key)) use(c);
        if (key.startsWith("git:rev:")) use(Sources.git(key));
    }

    public String sourceKey() { return choice == null ? "" : choice.key(); }

    /** The lines of the source button's list, as it shows them. */
    public List<String> sourceTitles() {
        List<String> out = new ArrayList<>();
        for (ViewerBar.Source s : offeredBar) out.add(s.label());
        return out;
    }

    /** What a press of a bar button does. */
    public void press(ViewerBar.Control c) { new BarHandler().run(c); }

    /** The line numbers switch of the settings. */
    public void numbers(boolean on) { numbersOn(on); }

    // ── the parts' hosts ────────────────────────────────────────────────────

    /** The bar, the panes, the tree and the settings, in layers: the tree, the settings and, in full screen, the bar stand over the code. */
    private final class Body extends JLayeredPane implements UiDataProvider {
        Body() {
            setLayout(null);
            setOpaque(true);
        }

        @Override public void uiDataSnapshot(@NotNull DataSink sink) {
            sink.set(KEY, DiffViewer.this);
            // Undo, redo and the other editor actions find their editor through the file editor; the tab is the
            // viewer, so the side with the focus stands in for it, as a text editor of its own document.
            EditorEx ed = focusedEditor();
            if (ed != null) sink.set(com.intellij.openapi.actionSystem.PlatformCoreDataKeys.FILE_EDITOR,
                com.intellij.openapi.fileEditor.impl.text.TextEditorProvider.getInstance().getTextEditor(ed));
        }

        @Override public void doLayout() {
            int w = getWidth(), h = getHeight(), bh = JBUI.scale(ViewerBar.HEIGHT);
            boolean fs = full.on();
            int top = fs ? 0 : bh;
            bar.setVisible(!fs || barShown);
            bar.setBounds(0, 0, w, bh);
            panes.setBounds(0, top, w, h - top);
            blank.setBounds(0, top, w, h - top);
            int over = fs && barShown ? bh : top;
            tree.setBounds(0, over, FileTree.widthFor(w), h - over);
            int sw = SettingsPanel.widthFor(w);
            settings.setBounds(w - sw, over, sw, h - over);
        }

        @Override public void updateUI() {
            super.updateUI();
            setBackground(UIUtil.getPanelBackground());
        }
    }

    private final class BarHandler implements ViewerBar.Handler {
        @Override public void run(ViewerBar.Control c) {
            switch (c) {
                case FILES -> toggleTree();
                case PREVIOUS_FILE -> nextFile(-1);
                case NEXT_FILE -> nextFile(1);
                case PREVIOUS_CHANGE -> step(-1);
                case NEXT_CHANGE -> step(1);
                case SEEN -> markSeen();
                case FULL -> toggleFull();
                case BIGGER -> bigger(1);
                case SMALLER -> bigger(-1);
                case SETTINGS -> toggleSettings();
            }
        }

        @Override public void numbers(boolean on) {
            numbersOn(on);
        }

        @Override public void view(boolean unstaged) {
            setView(unstaged);
        }

        @Override public List<ViewerBar.Source> sources() {
            return offeredBar;
        }

        @Override public void pick(ViewerBar.Source source) {
            DiffViewer.this.pick(source);
        }
    }

    private final class SettingsHost implements SettingsPanel.Host {
        @Override public boolean hideTests() { return mine().hideTests; }

        @Override public boolean hideViewed() { return mine().hideViewed; }

        @Override public int tests() { return DiffViewer.this.tests(); }

        @Override public int viewed() { return DiffViewer.this.viewed(); }

        @Override public void hide(boolean tests, boolean on) { DiffViewer.this.hide(tests, on); }

        @Override public boolean undoable() { return unmarked != null; }

        @Override public boolean anyViewed() { return choice != null && memory.anySeen(checkout, choice.key()); }

        @Override public void unmarkAll() { DiffViewer.this.unmarkAll(); }

        @Override public boolean numbers() { return panes.lineNumbers(); }

        @Override public void numbers(boolean on) { numbersOn(on); }

        @Override public int size() { return panes.fontSize(); }

        @Override public void bigger(int by) { DiffViewer.this.bigger(by); }

        @Override public List<String[]> keys() {
            List<String[]> out = new ArrayList<>();
            key(out, "File tree", ViewerBar.Control.FILES);
            pair(out, "Previous, next change", ViewerBar.Control.PREVIOUS_CHANGE, ViewerBar.Control.NEXT_CHANGE);
            pair(out, "Previous, next file", ViewerBar.Control.PREVIOUS_FILE, ViewerBar.Control.NEXT_FILE);
            key(out, "Viewed, next file", ViewerBar.Control.SEEN);
            pair(out, "Smaller, bigger", ViewerBar.Control.SMALLER, ViewerBar.Control.BIGGER);
            key(out, "Full screen", ViewerBar.Control.FULL);
            return out;
        }

        private void key(List<String[]> out, String what, ViewerBar.Control c) {
            String k = ViewerBar.keyOf(c);
            if (!k.isEmpty()) out.add(new String[]{what, k});
        }

        private void pair(List<String[]> out, String what, ViewerBar.Control a, ViewerBar.Control b) {
            String ka = ViewerBar.keyOf(a), kb = ViewerBar.keyOf(b);
            if (!ka.isEmpty() || !kb.isEmpty()) out.add(new String[]{what, (ka + " " + kb).trim()});
        }
    }

    private final class TreeHost implements FileTree.Host<Listed> {
        @Override public boolean seen(Listed file) { return DiffViewer.this.seen(file); }

        @Override public boolean talked(Listed file) { return talks.talkedPaths().contains(file.path()); }

        @Override public void open(Listed file) {
            int i = order.indexOf(file);
            closeTree();
            if (i >= 0) go(i, DiffPanes.Landing.FIRST);
        }

        @Override public void dismiss() { closeTree(); }

        @Override public void toggleSeen(Listed file) { setSeen(file, !DiffViewer.this.seen(file)); }
    }

    private final class TalkHost implements Talks.Host {
        /** The file whose lines are on screen, which is not yet the bar's file while that one loads. */
        @Override public String path() { return panes.shownPath() != null ? panes.shownPath() : filePath(); }

        @Override public List<String> paths() {
            List<String> out = new ArrayList<>();
            for (Listed f : order) out.add(f.path());
            return out;
        }

        @Override public void open(int file, int line) {
            if (file < 0 || file >= order.size()) return;
            if (file == at) {
                toLine(line);
                return;
            }
            go(file, DiffPanes.Landing.TOP, line > 0 ? () -> toLine(line) : null);
        }

        @Override public ViewerMemory.Checkout memory() { return mine(); }

        @Override public void focusCode() { DiffViewer.this.focusCode(); }

        @Override public boolean unstaged() { return DiffViewer.this.unstaged(); }
    }

    private void toLine(int line) {
        EditorEx ed = panes.editor(Side.RIGHT) != null ? panes.editor(Side.RIGHT) : panes.editor(Side.LEFT);
        if (ed == null || line < 1 || line > ed.getDocument().getLineCount()) return;
        ed.getCaretModel().moveToLogicalPosition(new LogicalPosition(line - 1, 0));
        ed.getScrollingModel().scrollToCaret(com.intellij.openapi.editor.ScrollType.CENTER);
        ed.getContentComponent().requestFocusInWindow();
    }

    private final class PanesListener implements DiffPanes.Listener {
        @Override public void lineClicked(Side side, int line, MouseEvent event) {
            talks.click(side, line);
        }

        @Override public void placeChanged(int change, int count) {
            bar.setChange(change, count);
        }

        @Override public void ranPast(int by) {
            int i = beyond(by);
            if (inRange(i)) go(i, by < 0 ? DiffPanes.Landing.LAST : DiffPanes.Landing.FIRST);
        }

        @Override public void modelChanged(DiffModel model) {
            if (at < 0 || at >= order.size()) return;
            heads();
            // Typed text that is not saved keeps a hidden file in the tree.
            if (out(order.get(at)) != !tree.order().contains(order.get(at))) arrange();
        }

        @Override public void codeClicked(Side side) {
            if (lit == null) return;
            lit = null;
            panes.unframe();
            tell();
        }
    }
}
