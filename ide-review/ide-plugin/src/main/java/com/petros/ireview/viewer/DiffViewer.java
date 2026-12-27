package com.petros.ireview.viewer;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.DataKey;
import com.intellij.openapi.actionSystem.DataSink;
import com.intellij.openapi.actionSystem.UiDataProvider;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.LogicalPosition;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.FileEditorManagerEvent;
import com.intellij.openapi.fileEditor.FileEditorManagerListener;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.Disposer;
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
import java.awt.BorderLayout;
import java.awt.KeyboardFocusManager;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * The diff viewer of one project: the bar, the two panes, the file tree over them and the conversations between the
 * lines, over a /web-diff session or git. It lives in its editor tab ({@link ViewerTab}); its body moves over the whole
 * window in full screen ({@link FullScreen}). Git, HTTP and the diffs run off the UI thread; everything else on it.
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
    private final JBLabel blank = new JBLabel("", SwingConstants.CENTER);
    private final Talks talks;
    private final FullScreen full;
    private String checkout = "";
    private Sources sources;
    private DiffSource source;
    private Sources.Choice choice;
    private List<Listed> order = List.of();
    private int at = -1;
    private int loading;
    private boolean treeOpen;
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
        body.add(bar, JLayeredPane.MODAL_LAYER);
        add(body, BorderLayout.CENTER);
        if (memory.fontSize > 0) panes.setFontSize(memory.fontSize);
        panes.setLineNumbers(memory.numbers);
        bar.setLook(panes.fontSize(), memory.numbers);
        panes.addListener(new PanesListener(), this);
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
        say("");
        s.files().whenComplete((files, err) -> ui(() -> {
            if (s != source) return;
            if (err != null) {
                say("The diff did not load: " + root(err).getMessage());
                return;
            }
            setFiles(files);
            showSource();
            String last = mine().lastFile;
            int i = 0;
            for (int k = 0; k < order.size(); k++) if (order.get(k).path().equals(last)) i = k;
            if (order.isEmpty()) say("No changes");
            else go(i, DiffPanes.Landing.FIRST);
        }));
    }

    private void setFiles(List<DiffFile> files) {
        List<Listed> listed = new ArrayList<>();
        for (DiffFile f : files) listed.add(new Listed(f));
        tree.setFiles(listed);
        order = tree.order();
    }

    // ── files ───────────────────────────────────────────────────────────────

    /** Shows file {@code index} of the tree's order. */
    void go(int index, DiffPanes.Landing landing) {
        if (source == null || index < 0 || index >= order.size()) return;
        at = index;
        DiffFile f = order.get(index).file();
        int mine = ++loading;
        boolean focus = focusInside();
        bar.setFile(f.name(), f.folder(), index, order.size(), f.added(), f.removed());
        bar.setSeen(seen(order.get(index)));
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
                if (focus) focusCode();
            });
        }));
    }

    private void shown() {
        showCounts();
        talks.shown();
    }

    private void showCounts() {
        DiffModel m = panes.model();
        if (at >= 0 && at < order.size()) {
            DiffFile f = order.get(at).file();
            Counts c = m == null ? null : m.counts;
            bar.setFile(f.name(), f.folder(), at, order.size(), c == null ? f.added() : c.added(), c == null ? f.removed() : c.removed());
        }
    }

    /** The source says some files changed: the list again, and the file on screen when it is one of them. */
    private void relist(List<String> paths) {
        DiffSource s = source;
        s.files().whenComplete((files, err) -> ui(() -> {
            if (s != source || err != null) return;
            String path = at >= 0 && at < order.size() ? order.get(at).path() : null;
            setFiles(files);
            int same = -1;
            for (int k = 0; k < order.size(); k++) if (order.get(k).path().equals(path)) same = k;
            if (order.isEmpty()) {
                at = -1;
                say("No changes");
                return;
            }
            if (same < 0) {
                go(Math.min(Math.max(at, 0), order.size() - 1), DiffPanes.Landing.FIRST);
                return;
            }
            at = same;
            bar.setSeen(seen(order.get(at)));
            tree.refresh(order.get(at));
            if (paths.isEmpty() || paths.contains(path)) reload();
            else showCounts();
        }));
    }

    /** The file on screen again, from the source: the line in view, the cursor and a comment being written stay. */
    private void reload() {
        DiffFile f = order.get(at).file();
        DiffSource s = source;
        int mine = ++loading;
        s.load(f).whenComplete((sides, err) -> ui(() -> {
            if (mine != loading || s != source || err != null) return;
            FileSides was = panes.sides();
            // The right side is the project's own document: what is typed is on screen already.
            if (was != null && sides.live() && was.live() && was.rightFile().equals(sides.rightFile())
                && java.util.Objects.equals(was.left(), sides.left()) && was.file().status() == sides.file().status()) {
                showCounts(); // the cards stay, with what is typed in them and the focus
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

    void nextFile(int by) {
        go(at + by, DiffPanes.Landing.FIRST);
    }

    void step(int by) {
        if (panes.model() == null) beyond(by);
        else panes.step(by);
    }

    private void beyond(int by) {
        boolean[] quiet = new boolean[order.size()];
        for (int i = 0; i < quiet.length; i++) quiet[i] = order.get(i).quiet();
        int i = Steps.beyond(quiet, at, by);
        if (i >= 0 && i < order.size()) go(i, by < 0 ? DiffPanes.Landing.LAST : DiffPanes.Landing.FIRST);
    }

    // ── seen ────────────────────────────────────────────────────────────────

    private boolean seen(Listed f) {
        return source != null && choice != null && memory.seen(checkout, choice.key(), f.path(), source.version(f.file()));
    }

    /** ✓: marks the file seen and opens the next unseen one; on a seen file it takes the mark away. */
    void markSeen() {
        if (at < 0 || at >= order.size() || choice == null) return;
        Listed f = order.get(at);
        boolean now = memory.toggleSeen(checkout, choice.key(), f.path(), source.version(f.file()));
        bar.setSeen(now);
        tree.refresh(f);
        if (!now) return;
        for (int i = at + 1; i < order.size(); i++) {
            if (!order.get(i).quiet() && !seen(order.get(i))) {
                go(i, DiffPanes.Landing.FIRST);
                return;
            }
        }
    }

    // ── the tree, full screen, size ─────────────────────────────────────────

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
        bar.setLook(size, panes.lineNumbers());
    }

    // ── the source button ───────────────────────────────────────────────────

    private void showSource() {
        DiffSource s = source;
        if (s == null) return;
        ViewerBar.Source b = switch (s.kind()) {
            case LIVE -> ViewerBar.Source.live(true);
            case PULL_REQUEST -> ViewerBar.Source.pullRequest(Integer.parseInt(s.label().substring(1)), s.link());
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
        java.awt.Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        return owner == null || javax.swing.SwingUtilities.isDescendingFrom(owner, body);
    }

    // ── following the IDE ───────────────────────────────────────────────────

    /** Full screen ends when another tab is chosen or a tool window opens, so what they show is never hidden under it. */
    private void follow() {
        var bus = project.getMessageBus().connect(this);
        bus.subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, new FileEditorManagerListener() {
            @Override public void selectionChanged(@NotNull FileEditorManagerEvent event) {
                if (full.on() && !(event.getNewFile() instanceof ViewerFile)) toggleFull();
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
        if (full.on()) full.leave();
    }

    // ── for tests and the harness ───────────────────────────────────────────

    public DiffPanes panes() { return panes; }

    public ViewerBar bar() { return bar; }

    public FileTree<?> tree() { return tree; }

    public DiffSource source() { return source; }

    public int fileIndex() { return at; }

    public int fileCount() { return order.size(); }

    public String filePath() { return at >= 0 && at < order.size() ? order.get(at).path() : null; }

    public JComponent body() { return body; }

    Talks talks() { return talks; }

    /** Shows the file at {@code path}; false when it is not in the diff. */
    public boolean open(String path) {
        for (int k = 0; k < order.size(); k++) {
            if (order.get(k).path().equals(path)) {
                go(k, DiffPanes.Landing.FIRST);
                return true;
            }
        }
        return false;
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

    /** The line numbers switch of the bar's look popup. */
    public void numbers(boolean on) { new BarHandler().numbers(on); }

    // ── the parts' hosts ────────────────────────────────────────────────────

    /** The bar, the panes and the tree, in layers: the tree and, in full screen, the bar stand over the code. */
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
            int treeTop = fs && barShown ? bh : top;
            tree.setBounds(0, treeTop, FileTree.widthFor(w), h - treeTop);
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
                case LOOK -> { }
            }
        }

        @Override public void numbers(boolean on) {
            panes.setLineNumbers(on);
            memory.numbers = on;
            bar.setLook(panes.fontSize(), on);
        }

        @Override public List<ViewerBar.Source> sources() {
            return offeredBar;
        }

        @Override public void pick(ViewerBar.Source source) {
            DiffViewer.this.pick(source);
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
            int mine = loading + 1;
            go(file, DiffPanes.Landing.TOP);
            if (line > 0) {
                // The file shows once its future ends; the line is then moved to.
                ApplicationManager.getApplication().invokeLater(() -> waitThenLine(mine, line, 40), ModalityState.any());
            }
        }

        @Override public ViewerMemory.Checkout memory() { return mine(); }

        @Override public void focusCode() { DiffViewer.this.focusCode(); }
    }

    private void waitThenLine(int mine, int line, int tries) {
        if (disposed || mine != loading) return;
        if (panes.model() == null || tries <= 0) return;
        FileSides s = panes.sides();
        if (s != null && at >= 0 && at < order.size() && s.file().path().equals(order.get(at).path())) {
            toLine(line);
            return;
        }
        AppExecutorUtil.getAppScheduledExecutorService().schedule(() -> ui(() -> waitThenLine(mine, line, tries - 1)), 50, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private void toLine(int line) {
        EditorEx ed = panes.editor(Side.RIGHT) != null ? panes.editor(Side.RIGHT) : panes.editor(Side.LEFT);
        if (ed == null || line < 1 || line > ed.getDocument().getLineCount()) return;
        ed.getCaretModel().moveToLogicalPosition(new LogicalPosition(line - 1, 0));
        ed.getScrollingModel().scrollToCaret(com.intellij.openapi.editor.ScrollType.CENTER);
        ed.getContentComponent().requestFocusInWindow();
    }

    private final class PanesListener implements DiffPanes.Listener {
        @Override public void lineClicked(Side side, int line, java.awt.event.MouseEvent event) {
            talks.click(side, line);
        }

        @Override public void placeChanged(int change, int count) {
            bar.setChange(change, count);
        }

        @Override public void ranPast(int by) {
            beyond(by);
        }

        @Override public void modelChanged(DiffModel model) {
            if (at < 0 || at >= order.size()) return;
            DiffFile f = order.get(at).file();
            bar.setFile(f.name(), f.folder(), at, order.size(), model.counts.added(), model.counts.removed());
        }
    }
}
