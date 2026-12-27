package com.petros.ireview.harness;

import com.google.gson.GsonBuilder;
import com.intellij.ide.ui.LafManager;
import com.intellij.ide.ui.laf.UIThemeLookAndFeelInfo;
import com.intellij.openapi.application.ApplicationInfo;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.FoldRegion;
import com.intellij.openapi.editor.LogicalPosition;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.Disposable;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.petros.ireview.ServerDiscovery;
import com.petros.ireview.viewer.DiffFile;
import com.petros.ireview.viewer.DiffModel;
import com.petros.ireview.viewer.DiffPanes;
import com.petros.ireview.viewer.DiffSource;
import com.petros.ireview.viewer.FileSides;
import com.petros.ireview.viewer.GitDiffSource;
import com.petros.ireview.viewer.Row;
import com.petros.ireview.viewer.Side;
import com.petros.ireview.viewer.WebDiffSessionClient;
import com.petros.ireview.viewer.WebDiffSource;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Drives {@link DiffPanes} in a real IDE from a script and writes what it sees: screenshots and measurements. One
 * command a line; {@code #} starts a comment. The commands are in ide-plugin/CLAUDE.md, "The viewer harness".
 */
final class Harness {
    private static final Logger LOG = Logger.getInstance(Harness.class);

    private final Project project;
    private final Path script;
    private final Path out;
    private final List<String> log = new ArrayList<>();
    private final Map<String, Object> results = new LinkedHashMap<>();
    private JFrame frame;
    private DiffPanes panes;
    private Disposable life;
    private DiffSource source;
    private List<DiffFile> files = List.of();
    private final List<String> events = new ArrayList<>();
    private int editorsBefore = -1;

    Harness(Project project, Path script, Path out) {
        this.project = project;
        this.script = script;
        this.out = out;
    }

    void run() {
        try {
            Files.createDirectories(out);
            note("ide " + ApplicationInfo.getInstance().getFullVersion() + " build " + ApplicationInfo.getInstance().getBuild()
                + (ApplicationManager.getApplication().isInternal() ? ", internal mode" : ""));
            for (String raw : Files.readAllLines(script)) {
                String line = raw.replaceAll("#.*", "").trim();
                if (line.isEmpty()) continue;
                note("> " + line);
                try {
                    command(line.split("\\s+", -1), line);
                } catch (Throwable t) {
                    note("! " + line + ": " + t);
                    LOG.warn("harness: " + line, t);
                }
            }
        } catch (Throwable t) {
            note("! " + t);
        } finally {
            write();
        }
    }

    private void command(String[] a, String line) throws Exception {
        switch (a[0]) {
            case "wait" -> Thread.sleep(Long.parseLong(a[1]));
            case "window" -> edt(() -> window(Integer.parseInt(a[1]), Integer.parseInt(a[2])));
            case "theme" -> edt(() -> theme(a[1]));
            case "source" -> source(a);
            case "file" -> file(a[1], a.length > 2 ? a[2] : "first");
            case "step" -> edt(() -> panes.step(Integer.parseInt(a[1])));
            case "imports" -> edt(() -> panes.setImportsOpen(a[1].equals("open")));
            case "numbers" -> edt(() -> panes.setLineNumbers(a[1].equals("on")));
            case "font" -> edt(() -> panes.setFontSize(Integer.parseInt(a[1])));
            case "scroll" -> edt(() -> scroll(a[1], Integer.parseInt(a[2])));
            case "line" -> edt(() -> toLine(Side.valueOf(a[1].toUpperCase()), Integer.parseInt(a[2])));
            case "insert" -> insert(Integer.parseInt(a[1]), line.substring(line.indexOf(a[1]) + a[1].length() + 1).replace("\\n", "\n"));
            case "keys" -> keys(Integer.parseInt(a[1]), line.substring(line.indexOf(a[1]) + a[1].length() + 1));
            case "under" -> edt(() -> under(Side.valueOf(a[1].toUpperCase()), Integer.parseInt(a[2]), Integer.parseInt(a[3])));
            case "shot" -> shot(a[1]);
            case "measure" -> edt(() -> results.put("measure " + a[1], measure()));
            case "aligned" -> edt(() -> results.put("aligned " + a[1], aligned()));
            case "folds" -> edt(() -> results.put("folds " + a[1], folds()));
            case "timing" -> timing(a[1], Integer.parseInt(a[2]));
            case "doctiming" -> docTiming(a[1], Integer.parseInt(a[2]));
            case "tab" -> edt(() -> results.put("tab " + a[1] + (a.length > 2 ? " " + a[2] : ""), tab(a[1], a.length > 2 && a[2].equals("keep"))));
            case "save" -> edt(() -> com.intellij.openapi.fileEditor.FileDocumentManager.getInstance().saveAllDocuments());
            case "close" -> edt(this::close);
            case "leaks" -> edt(() -> results.put("editors left", EditorFactory.getInstance().getAllEditors().length - editorsBefore));
            case "exit" -> {
                write();
                ApplicationManager.getApplication().invokeLater(() -> ApplicationManager.getApplication().exit(true, true, false));
            }
            default -> {
                if (!viewerCommand(a, line)) note("! unknown command " + a[0]);
            }
        }
    }

    // ── the viewer tab ──────────────────────────────────────────────────────

    private com.petros.ireview.viewer.DiffViewer viewer;
    private final ViewerHarness vh = new ViewerHarness(this);

    /** The commands of the viewer tab: ViewerHarness has them; they share the panes with the commands above. */
    private boolean viewerCommand(String[] a, String line) throws Exception {
        return vh.command(a, line);
    }

    Project project() { return project; }

    Path out() { return out; }

    Map<String, Object> results() { return results; }

    void useViewer(com.petros.ireview.viewer.DiffViewer v) {
        viewer = v;
        panes = v == null ? null : v.panes();
        if (v != null && editorsBefore < 0) editorsBefore = vh.editorsBefore;
    }

    void say(String s) { note(s); }

    void onEdt(Body body) throws Exception { edt(body); }

    List<String> events() { return events; }

    // ── the window ──────────────────────────────────────────────────────────

    private void window(int w, int h) {
        if (frame != null) return;
        editorsBefore = EditorFactory.getInstance().getAllEditors().length;
        life = Disposer.newDisposable("viewer harness");
        frame = new JFrame("Diff viewer harness");
        frame.setUndecorated(true);
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        panes = new DiffPanes(project, life);
        panes.addListener(new DiffPanes.Listener() {
            @Override public void lineClicked(Side side, int line, java.awt.event.MouseEvent e) { events.add("lineClicked " + side + " " + line); }

            @Override public void placeChanged(int change, int count) { events.add("place " + (change + 1) + "/" + count); }

            @Override public void ranPast(int by) { events.add("ranPast " + by); }

            @Override public void modelChanged(DiffModel model) { events.add("model +" + model.counts.added() + " -" + model.counts.removed()); }

            @Override public void importsToggled(boolean open) { events.add("imports " + (open ? "open" : "closed")); }
        }, life);
        JPanel root = new JPanel(new BorderLayout());
        root.setBorder(JBUI.Borders.empty());
        root.add(panes, BorderLayout.CENTER);
        frame.setContentPane(root);
        frame.setBounds(0, 0, w, h);
        frame.setVisible(true);
    }

    private void close() {
        if (frame == null) return;
        Disposer.dispose(life);
        if (source != null) Disposer.dispose(source);
        source = null;
        frame.dispose();
        frame = null;
        panes = null;
    }

    private void theme(String which) {
        boolean dark = which.equals("dark");
        UIThemeLookAndFeelInfo pick = null;
        for (Iterator<UIThemeLookAndFeelInfo> it = LafManager.getInstance().getInstalledThemes().iterator(); it.hasNext(); ) {
            UIThemeLookAndFeelInfo t = it.next();
            String n = t.getName();
            if (dark ? n.equals("Dark") : n.equals("Light")) pick = t;
        }
        if (pick != null) {
            LafManager.getInstance().setCurrentLookAndFeel(pick, false);
            LafManager.getInstance().updateUI();
        }
        EditorColorsManager m = EditorColorsManager.getInstance();
        m.setGlobalScheme(m.getSchemeForCurrentUITheme());
        note("theme " + (pick == null ? "?" : pick.getName()) + ", scheme " + m.getGlobalScheme().getName());
    }

    // ── what is shown ───────────────────────────────────────────────────────

    private void source(String[] a) throws Exception {
        Path root = Path.of(project.getBasePath());
        if (source != null) Disposer.dispose(source);
        source = switch (a[1]) {
            case "head" -> new GitDiffSource(project, root, new GitDiffSource.Base.Head());
            case "fork" -> new GitDiffSource(project, root, new GitDiffSource.Base.ForkPoint());
            case "rev" -> new GitDiffSource(project, root, new GitDiffSource.Base.Revision(a[2]));
            case "web" -> web(root);
            default -> throw new IllegalArgumentException(a[1]);
        };
        source.addListener(paths -> events.add("filesChanged " + paths));
        long t0 = System.nanoTime();
        files = source.files().get(60, TimeUnit.SECONDS);
        results.put("files ms", (System.nanoTime() - t0) / 1_000_000);
        List<String> listed = new ArrayList<>();
        for (DiffFile f : files) listed.add(f.status() + " " + f.path() + " +" + f.added() + " -" + f.removed() + (f.quiet() ? " quiet" : ""));
        results.put("files", listed);
    }

    private DiffSource web(Path root) throws Exception {
        Supplier<String> url = () -> ServerDiscovery.resolve(Path.of(System.getProperty("user.home")));
        WebDiffSessionClient client = new WebDiffSessionClient(url, root.toString(), Duration.ofSeconds(2));
        client.start();
        for (int i = 0; i < 100 && client.currentSession().isEmpty(); i++) Thread.sleep(100);
        String sid = client.currentSession().orElseThrow(() -> new IllegalStateException("no web-diff session for " + root)).sid();
        WebDiffSource s = new WebDiffSource(client, sid);
        Disposer.register(s, client::stop);
        return s;
    }

    private void file(String path, String landing) throws Exception {
        DiffFile f = files.stream().filter(x -> x.path().equals(path)).findFirst().orElseThrow(() -> new IllegalArgumentException("not in the diff: " + path));
        long t0 = System.nanoTime();
        FileSides sides = source.load(f).get(30, TimeUnit.SECONDS);
        java.util.concurrent.CompletableFuture<Void> shown = new java.util.concurrent.CompletableFuture<>();
        edt(() -> panes.show(sides, DiffPanes.Landing.valueOf(landing.toUpperCase())).whenComplete((v, e) -> shown.complete(null)));
        shown.get(30, TimeUnit.SECONDS);
        results.put("show ms " + path, (System.nanoTime() - t0) / 1_000_000);
    }

    private void scroll(String axis, int px) {
        EditorEx main = panes.editor(Side.RIGHT) != null ? panes.editor(Side.RIGHT) : panes.editor(Side.LEFT);
        if (axis.equals("x")) main.getScrollingModel().scrollHorizontally(px);
        else main.getScrollingModel().scrollVertically(px);
    }

    private void toLine(Side side, int line) {
        EditorEx ed = panes.editor(side);
        int y = ed.logicalPositionToXY(new LogicalPosition(line - 1, 0)).y;
        ed.getScrollingModel().scrollVertically(Math.max(0, y - 40));
    }

    /** Types into the right side's document, as a keystroke would: in a command, in a write action. */
    private void insert(int line, String text) throws Exception {
        edt(() -> {
            EditorEx ed = panes.editor(Side.RIGHT);
            Document d = ed.getDocument();
            WriteCommandAction.runWriteCommandAction(project, "harness typing", null,
                () -> d.insertString(d.getLineStartOffset(line - 1), text));
        });
    }

    /** Real keystrokes into the right editor at the start of a line: the IDE's own typing path. */
    private void keys(int line, String text) throws Exception {
        edt(() -> {
            EditorEx ed = panes.editor(Side.RIGHT);
            ed.getCaretModel().moveToOffset(ed.getDocument().getLineStartOffset(line - 1));
            ed.getContentComponent().requestFocusInWindow();
        });
        Thread.sleep(300);
        Robot robot = new Robot();
        robot.setAutoDelay(15);
        for (char ch : text.toCharArray()) {
            if (ch == '|') { robot.keyPress(KeyEvent.VK_ENTER); robot.keyRelease(KeyEvent.VK_ENTER); continue; }
            int code = KeyEvent.getExtendedKeyCodeForChar(ch);
            boolean shift = Character.isUpperCase(ch);
            if (shift) robot.keyPress(KeyEvent.VK_SHIFT);
            robot.keyPress(code);
            robot.keyRelease(code);
            if (shift) robot.keyRelease(KeyEvent.VK_SHIFT);
        }
        Thread.sleep(200);
    }

    /** A plain box under a line, as a conversation will stand there. */
    private void under(Side side, int line, int height) {
        JBLabel box = new JBLabel("  a component under " + side.name().toLowerCase() + " line " + line);
        box.setOpaque(true);
        box.setBackground(JBColor.namedColor("Panel.background", JBColor.PanelBackground));
        box.setPreferredSize(new Dimension(400, height));
        panes.addUnder(side, line, box);
    }

    // ── what is seen ────────────────────────────────────────────────────────

    private void shot(String name) throws Exception {
        Thread.sleep(400);
        Rectangle[] bounds = new Rectangle[1];
        edt(() -> {
            java.awt.Window w = frame != null ? frame : com.intellij.openapi.wm.WindowManager.getInstance().getFrame(project);
            Point p = w.getLocationOnScreen();
            bounds[0] = new Rectangle(p.x, p.y, w.getWidth(), w.getHeight());
        });
        BufferedImage img = new Robot().createScreenCapture(bounds[0]);
        ImageIO.write(img, "png", out.resolve(name + ".png").toFile());
        note("shot " + name);
    }

    /** The surface: the gap between the editors, what stands left of the code, and the share of the area that is code. */
    private Map<String, Object> measure() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("panes", panes.getWidth() + "x" + panes.getHeight());
        EditorEx left = panes.editor(Side.LEFT), right = panes.editor(Side.RIGHT);
        if (left != null && right != null) {
            Rectangle l = SwingUtilities.convertRectangle(left.getComponent().getParent(), left.getComponent().getBounds(), panes);
            Rectangle r = SwingUtilities.convertRectangle(right.getComponent().getParent(), right.getComponent().getBounds(), panes);
            m.put("gap px", r.x - (l.x + l.width));
        }
        long code = 0;
        for (Side side : Side.values()) {
            EditorEx ed = panes.editor(side);
            if (ed == null) continue;
            Map<String, Object> s = new LinkedHashMap<>();
            var g = ed.getGutterComponentEx();
            s.put("gutter px", g.getWidth());
            s.put("line numbers px", g.getLineNumberAreaWidth());
            s.put("gutter offsets", "numbers at " + g.getLineNumberAreaOffset() + ", annotations at " + g.getAnnotationsAreaOffset()
                + ", icons at " + g.getIconAreaOffset() + ", markers at " + g.getLineMarkerAreaOffset() + ", folding at " + g.getFoldingAreaOffset()
                + ", separator at " + g.getWhitespaceSeparatorOffset());
            s.put("line marker area", ed.getSettings().isLineMarkerAreaShown());
            s.put("folding outline", ed.getSettings().isFoldingOutlineShown());
            s.put("right margin", ed.getSettings().isRightMarginShown());
            s.put("soft wraps", ed.getSettings().isUseSoftWraps());
            s.put("vertical bar", ed.getScrollPane().getVerticalScrollBar().isVisible() ? ed.getScrollPane().getVerticalScrollBar().getWidth() : 0);
            s.put("horizontal bar", ed.getScrollPane().getHorizontalScrollBar().isVisible() ? ed.getScrollPane().getHorizontalScrollBar().getHeight() : 0);
            Rectangle view = ed.getScrollPane().getViewport().getBounds();
            s.put("code area", view.width + "x" + view.height);
            s.put("line height", ed.getLineHeight());
            s.put("font", ed.getColorsScheme().getEditorFontName() + " " + ed.getColorsScheme().getEditorFontSize());
            code += (long) view.width * view.height;
            m.put(side.name().toLowerCase(), s);
        }
        m.put("code share %", Math.round(1000.0 * code / ((long) panes.getWidth() * panes.getHeight())) / 10.0);
        return m;
    }

    /** Every row with a line on both sides that is in view: do the two lines stand at the same height? */
    private Map<String, Object> aligned() {
        Map<String, Object> m = new LinkedHashMap<>();
        EditorEx left = panes.editor(Side.LEFT), right = panes.editor(Side.RIGHT);
        DiffModel model = panes.model();
        if (left == null || right == null) {
            m.put("one editor", true);
            return m;
        }
        int checked = 0;
        List<String> off = new ArrayList<>();
        for (Row row : model.rows) {
            if (row.left == 0 || row.right == 0) continue;
            if (left.getFoldingModel().isOffsetCollapsed(left.getDocument().getLineStartOffset(row.left - 1))) continue;
            int yl = left.logicalPositionToXY(new LogicalPosition(row.left - 1, 0)).y;
            int yr = right.logicalPositionToXY(new LogicalPosition(row.right - 1, 0)).y;
            checked++;
            if (yl != yr && off.size() < 10) off.add(row.left + "/" + row.right + ": " + yl + " vs " + yr);
        }
        m.put("rows checked", checked);
        m.put("rows off", off);
        m.put("scroll left", left.getScrollingModel().getVerticalScrollOffset());
        m.put("scroll right", right.getScrollingModel().getVerticalScrollOffset());
        m.put("last events", new ArrayList<>(events.subList(Math.max(0, events.size() - 6), events.size())));
        return m;
    }

    /** The fold regions of each editor: only the viewer's "imports" may be there. */
    private Map<String, Object> folds() {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Side side : Side.values()) {
            EditorEx ed = panes.editor(side);
            if (ed == null) continue;
            List<String> f = new ArrayList<>();
            for (FoldRegion r : ed.getFoldingModel().getAllFoldRegions()) f.add(r.getPlaceholderText() + (r.isExpanded() ? " open" : " closed"));
            m.put(side.name().toLowerCase(), f);
        }
        return m;
    }

    /**
     * Opens a file of the diff in a normal editor tab, as the user has it beside the viewer, and lists what that tab's
     * editor holds: the viewer must have added nothing to it or to the shared document.
     */
    private Map<String, Object> tab(String path, boolean keep) {
        Map<String, Object> m = new LinkedHashMap<>();
        var vf = com.intellij.openapi.vfs.LocalFileSystem.getInstance().findFileByNioFile(Path.of(project.getBasePath()).resolve(path));
        var editors = com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project).openFile(vf, false);
        for (var fe : editors) {
            if (!(fe instanceof com.intellij.openapi.fileEditor.TextEditor te)) continue;
            var ed = te.getEditor();
            List<String> folds = new ArrayList<>();
            for (FoldRegion r : ed.getFoldingModel().getAllFoldRegions()) folds.add(r.getPlaceholderText());
            m.put("folds", folds);
            m.put("block inlays", ed.getInlayModel().getBlockElementsInRange(0, ed.getDocument().getTextLength()).size());
            int diffLayers = 0;
            for (var h : ed.getMarkupModel().getAllHighlighters()) {
                if (h.getLayer() >= com.intellij.diff.util.DiffDrawUtil.STRIPE_LAYER && h.getLayer() <= com.intellij.diff.util.DiffDrawUtil.LINE_MARKER_LAYER) diffLayers++;
            }
            m.put("editor highlighters in the diff layers", diffLayers);
        }
        // The tab's own editor is not the viewer's: close it, so that `leaks` counts the viewer's editors only.
        if (!keep) com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project).closeFile(vf);
        Document d = com.intellij.openapi.fileEditor.FileDocumentManager.getInstance().getDocument(vf);
        int diff = 0;
        for (var h : com.intellij.openapi.editor.impl.DocumentMarkupModel.forDocument(d, project, true).getAllHighlighters()) {
            if (h.getLayer() >= com.intellij.diff.util.DiffDrawUtil.STRIPE_LAYER && h.getLayer() <= com.intellij.diff.util.DiffDrawUtil.LINE_MARKER_LAYER) diff++;
        }
        m.put("document highlighters in the diff layers", diff);
        return m;
    }

    /** How long a keystroke's update of the rows takes on the UI thread, over {@code n} insertions of a line. */
    private void timing(String name, int n) throws Exception {
        long[] worst = {0}, total = {0};
        // A sampler of the UI thread while typing: which methods hold it, for a slow keystroke.
        Thread[] ui = {null};
        ApplicationManager.getApplication().invokeAndWait(() -> ui[0] = Thread.currentThread());
        Map<String, Integer> seen = new java.util.concurrent.ConcurrentHashMap<>();
        boolean[] on = {true};
        Thread sampler = new Thread(() -> {
            while (on[0]) {
                java.util.Set<String> once = new java.util.HashSet<>();
                for (StackTraceElement f : ui[0].getStackTrace()) once.add(f.getClassName() + "." + f.getMethodName());
                for (String k : once) seen.merge(k, 1, Integer::sum);
                // Other threads in the viewer's code or in a read action at the same moment: what the UI thread waits for.
                for (Map.Entry<Thread, StackTraceElement[]> t : Thread.getAllStackTraces().entrySet()) {
                    if (t.getKey() == ui[0]) continue;
                    String mine = null, read = null;
                    for (StackTraceElement f : t.getValue()) {
                        if (mine == null && f.getClassName().startsWith("com.petros.ireview.viewer")) mine = f.getClassName() + "." + f.getMethodName();
                        if (read == null && f.getMethodName().contains("ReadAction")) read = f.getClassName() + "." + f.getMethodName();
                    }
                    if (mine != null) seen.merge("other thread in " + mine, 1, Integer::sum);
                    if (read != null && !seen.containsKey("stack") && java.util.Arrays.stream(t.getValue()).anyMatch(f -> f.getMethodName().equals("copyChildrenToClone"))) {
                        StringBuilder b = new StringBuilder();
                        for (StackTraceElement f : t.getValue()) b.append(f.getClassName()).append('.').append(f.getMethodName()).append(" | ");
                        results.put("clone stack", b.toString());
                        seen.put("stack", 1);
                    }
                    if (read != null && t.getValue().length > 0) seen.merge("other thread reading at " + t.getValue()[0].getClassName() + "." + t.getValue()[0].getMethodName() + " via " + read, 1, Integer::sum);
                }
                try { Thread.sleep(2); } catch (InterruptedException e) { return; }
            }
        });
        sampler.start();
        try {
            timingLoop(name, n, worst, total);
        } finally {
            on[0] = false;
            sampler.join();
        }
        int all = seen.getOrDefault("com.intellij.openapi.command.WriteCommandAction.runWriteCommandAction", 1);
        List<String> top = seen.entrySet().stream().filter(e -> (e.getKey().startsWith("com.") || e.getKey().startsWith("other")) && !e.getKey().startsWith("com.petros.ireview.harness"))
            .sorted((x, y) -> y.getValue() - x.getValue()).limit(60).map(e -> e.getValue() + " " + e.getKey()).toList();
        results.put("profile " + name, top);
    }

    private void timingLoop(String name, int n, long[] worst, long[] total) throws Exception {
        for (int i = 0; i < n; i++) {
            edt(() -> {
                EditorEx ed = panes.editor(Side.RIGHT);
                Document d = ed.getDocument();
                long t0 = System.nanoTime();
                WriteCommandAction.runWriteCommandAction(project, "harness typing", null, () -> d.insertString(d.getLineStartOffset(Math.min(5, d.getLineCount() - 1)), "x\n"));
                long t = System.nanoTime() - t0;
                worst[0] = Math.max(worst[0], t);
                total[0] += t;
            });
        }
        results.put("typing " + name, Map.of("mean ms", total[0] / n / 1e6, "worst ms", worst[0] / 1e6, "n", n));
    }

    /** The same typing as {@code timing}, into a project file's document with no viewer: what the IDE itself costs. */
    private void docTiming(String path, int n) throws Exception {
        long[] worst = {0}, total = {0};
        for (int i = 0; i < n; i++) {
            edt(() -> {
                var vf = com.intellij.openapi.vfs.LocalFileSystem.getInstance().findFileByPath(project.getBasePath() + "/" + path);
                Document d = com.intellij.openapi.fileEditor.FileDocumentManager.getInstance().getDocument(vf);
                long t0 = System.nanoTime();
                WriteCommandAction.runWriteCommandAction(project, "harness typing", null, () -> d.insertString(d.getLineStartOffset(5), "x\n"));
                long t = System.nanoTime() - t0;
                worst[0] = Math.max(worst[0], t);
                total[0] += t;
            });
        }
        results.put("doc typing " + path + " #" + results.size(), Map.of("mean ms", total[0] / n / 1e6, "worst ms", worst[0] / 1e6, "n", n));
    }

    // ── plumbing ────────────────────────────────────────────────────────────

    interface Body {
        void run() throws Exception;
    }

    private void edt(Body body) throws Exception {
        Exception[] err = {null};
        ApplicationManager.getApplication().invokeAndWait(() -> {
            try {
                body.run();
            } catch (Exception e) {
                err[0] = e;
            }
        });
        if (err[0] != null) throw err[0];
    }

    private void note(String s) {
        log.add(s);
        LOG.info("harness: " + s);
    }

    private void write() {
        try {
            results.put("log", log);
            results.put("events", events.size() > 40 ? events.subList(events.size() - 40, events.size()) : events);
            Files.writeString(out.resolve("results.json"), new GsonBuilder().setPrettyPrinting().serializeNulls().create().toJson(results),
                StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.warn(e);
        }
    }
}
