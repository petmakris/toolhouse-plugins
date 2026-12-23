package com.petros.ireview;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.WriteIntentReadAction;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.openapi.vfs.newvfs.BulkFileListener;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Adopt mode: follows the adoption {@code webcompanion adopt} keeps for the project's branch.
 *
 * <p>The state is read from {@code state.json} and {@code current.json} in the flow's folder
 * ({@link AdoptLocation}). The plugin watches that folder itself ({@link AdoptWatch}), so a
 * step brought in from the terminal or from Talk shows at once. Next and Back run
 * {@code webcompanion adopt next} and {@code undo}; the plugin itself never writes the git index,
 * never commits and writes no ref.
 */
@Service(Service.Level.PROJECT)
public final class AdoptService implements Disposable {

    private static final Logger LOG = Logger.getInstance(AdoptService.class);
    public static final String TOOL_WINDOW_ID = "Adopt";

    public interface Listener {
        /** The state, the current unit or the last message changed. Called on the EDT. */
        void onChanged(AdoptService service);
    }

    private final Project project;
    private final Path stateRoot;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final AtomicBoolean reloadQueued = new AtomicBoolean();
    private final AdoptHighlights highlights;

    private volatile AdoptCli.Repo repo;
    private volatile Path flowDir;
    private volatile AdoptState state;
    /** The raw current.json last read, to tell a new step from a repeat event. */
    private volatile String currentRaw;
    private volatile int unit = -1;
    private volatile boolean busy;
    private volatile String message = "";
    private AdoptWatch watch;
    private boolean disposed;

    public AdoptService(Project project) {
        this.project = project;
        this.stateRoot = AdoptLocation.stateRoot(System.getenv(), Path.of(System.getProperty("user.home")));
        this.highlights = new AdoptHighlights(project, this);
        project.getMessageBus().connect(this).subscribe(VirtualFileManager.VFS_CHANGES, new BulkFileListener() {
            @Override public void after(@NotNull List<? extends @NotNull VFileEvent> events) {
                for (VFileEvent e : events) {
                    if (concerns(e.getPath())) {
                        queueReload();
                        return;
                    }
                }
            }
        });
        ApplicationManager.getApplication().executeOnPooledThread(this::init);
    }

    public static AdoptService get(Project project) {
        return project.getService(AdoptService.class);
    }

    // --- what the panel and the keys read ---

    /** The open adoption of the project's branch, or null. */
    public AdoptState state() { return state; }

    public boolean isOpen() { return state != null; }

    public AdoptCli.Repo repo() { return repo; }

    public boolean busy() { return busy; }

    public String message() { return message; }

    /** The index into {@link AdoptState#units()} the keys stand on, -1 before the first press. */
    public int unit() { return unit; }

    public void addListener(Listener l) { listeners.add(l); }

    public void removeListener(Listener l) { listeners.remove(l); }

    /**
     * Alt+N and Alt+P belong to Adopt mode while an adoption is open and either no walkthrough
     * is loaded or the Adopt tool window is showing. Otherwise they stay the walkthrough's.
     */
    public boolean ownsKeys() {
        AdoptState s = state;
        if (s == null || s.units().isEmpty()) return false;
        if (WalkthroughService.get(project).controller().doc().isEmpty()) return true;
        ToolWindow tw = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID);
        return tw != null && tw.isVisible();
    }

    // --- following the files ---

    private void init() {
        String base = project.getBasePath();
        if (base == null) return;
        repo = AdoptCli.repo(Path.of(base));
        if (repo == null) return;
        try {
            // One folder for all flows of all repositories; the CLI makes the same one on start.
            Files.createDirectories(stateRoot);
        } catch (IOException e) {
            LOG.info("adopt: cannot make " + stateRoot + ": " + e.getMessage());
        }
        synchronized (this) {
            if (disposed) return;
            try {
                watch = new AdoptWatch(stateRoot, stateRoot.resolve(AdoptLocation.key(repo.commonDir())), this::follow);
            } catch (IOException e) {
                LOG.warn("adopt: cannot watch " + stateRoot + ": " + e.getMessage());
            }
        }
        reload();
    }

    /**
     * The command wrote the flow's files: reads them again, and brings the files of the step before
     * and of the step now into the editors, since the IDE itself does that only when it gets the focus.
     */
    private void follow() {
        AdoptCli.Repo r = repo;
        if (r == null) return;
        Set<Path> touched = new LinkedHashSet<>(filesOf(state, r));
        reload();
        touched.addAll(filesOf(state, r));
        if (!touched.isEmpty()) LocalFileSystem.getInstance().refreshNioFiles(touched, true, false, this::fire);
    }

    /** The HEAD that names the branch. */
    private boolean concerns(String path) {
        AdoptCli.Repo r = repo;
        return r != null && Path.of(path).equals(r.gitDir().resolve("HEAD"));
    }

    private void queueReload() {
        if (!reloadQueued.compareAndSet(false, true)) return;
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            reloadQueued.set(false);
            reload();
        });
    }

    /** Reads the branch and the flow's two files again. Off the EDT. */
    public void reload() {
        AdoptCli.Repo r = repo;
        if (r == null) return;
        String branch = null;
        try {
            branch = AdoptLocation.branchFromHead(Files.readString(r.gitDir().resolve("HEAD")));
        } catch (IOException ignored) {
            // no HEAD: no flow
        }
        Path dir = branch == null ? null : AdoptLocation.flowDir(stateRoot, r.commonDir(), branch);
        AdoptState next = null;
        String raw = null;
        if (dir != null) {
            try {
                Path stateFile = dir.resolve("state.json");
                if (Files.isRegularFile(stateFile)) {
                    Path currentFile = dir.resolve("current.json");
                    raw = Files.isRegularFile(currentFile) ? Files.readString(currentFile, StandardCharsets.UTF_8) : null;
                    next = AdoptState.parse(Files.readString(stateFile, StandardCharsets.UTF_8), raw);
                }
            } catch (IOException | RuntimeException e) {
                // A file caught between write and rename; the rename's own event reads it again.
                LOG.info("adopt: cannot read " + dir + ": " + e.getMessage());
                return;
            }
        }
        boolean newStep = !Objects.equals(stepKey(raw), stepKey(currentRaw));
        flowDir = dir;
        state = next;
        currentRaw = raw;
        if (newStep) unit = -1;
        fire();
    }

    /** The part of current.json that names the step; "updated" alone changes on a settle. */
    private static String stepKey(String raw) {
        if (raw == null) return null;
        try {
            var o = com.google.gson.JsonParser.parseString(raw).getAsJsonObject();
            return o.get("from") + "-" + o.get("step") + "-" + o.get("files");
        } catch (RuntimeException e) {
            return raw;
        }
    }

    /** Paints the step again and tells the panel. From any thread. */
    void fire() {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (project.isDisposed()) return;
            highlights.paint();
            for (Listener l : listeners) l.onChanged(this);
        }, project.getDisposed());
    }

    // --- what the user does ---

    /** Next: brings the next step into the working tree. Opens the merge when the step conflicts. */
    public void next() { runCli(true, "next"); }

    /** Back: takes the last step back; the command refuses when its files were edited or staged since. */
    public void back() { runCli(false, "undo"); }

    /** Lets the command notice settled conflicts ({@code status} drops them and rewrites current.json). */
    public void settle() { runCli(false, "status", "--json"); }

    private void runCli(boolean openMerge, String... args) {
        AdoptCli.Repo r = repo;
        if (r == null || busy) return;
        // The command reads the files on disk: unsaved text would be merged over. A Swing button's
        // click holds no lock, and saving asks for one.
        WriteIntentReadAction.run(() -> FileDocumentManager.getInstance().saveAllDocuments());
        busy = true;
        fire();
        Set<Path> touched = new LinkedHashSet<>(filesOf(state, r));
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                String exe = AdoptCli.webcompanion(System.getenv(), Path.of(System.getProperty("user.home")));
                AdoptCli.Result res = AdoptCli.run(AdoptCli.adopt(exe, r.root().toString(), args), r.root(), 300);
                if (!"status".equals(args[0]) || !res.ok()) message = res.said();
                reload();
                touched.addAll(filesOf(state, r));
                // Bring the written files into the editor before anything paints on them.
                LocalFileSystem.getInstance().refreshNioFiles(touched, false, false, () -> {
                    busy = false;
                    fire();
                    if (openMerge && res.exit() == 1) {
                        AdoptState s = state;
                        if (s != null) {
                            s.openConflicts().stream().filter(AdoptState.FileChange::needsMerge).findFirst()
                                .ifPresent(f -> ApplicationManager.getApplication().invokeLater(() -> resolve(f),
                                    project.getDisposed()));
                        }
                    }
                });
            } catch (RuntimeException e) {
                LOG.warn("adopt: " + String.join(" ", args) + " failed", e);
                message = String.join(" ", args) + " failed: " + e.getMessage();
                busy = false;
                fire();
            }
        });
    }

    private static List<Path> filesOf(AdoptState s, AdoptCli.Repo r) {
        List<Path> out = new ArrayList<>();
        if (s == null) return out;
        for (AdoptState.FileChange f : s.current().files()) out.add(r.root().resolve(f.path()));
        return out;
    }

    /** Opens the platform's three-way merge for a conflicted file of the current step. */
    public void resolve(AdoptState.FileChange file) {
        AdoptCli.Repo r = repo;
        AdoptState s = state;
        if (r == null || s == null) return;
        AdoptMerge.open(project, r.root(), s, file, this::settle);
    }

    /** Opens a file of the current step at its first changed line. */
    public void open(AdoptState.FileChange file) {
        AdoptCli.Repo r = repo;
        if (r == null) return;
        VirtualFile vf = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(r.root().resolve(file.path()));
        if (vf == null) return;
        int line = file.ranges().isEmpty() ? 0 : Math.max(0, file.ranges().get(0).at() - 1);
        new OpenFileDescriptor(project, vf, line, 0).navigate(true);
    }

    /** Alt+N: the next changed range of the current step. */
    public void nextUnit() { moveUnit(true); }

    /** Alt+P: the changed range before. */
    public void prevUnit() { moveUnit(false); }

    private void moveUnit(boolean forward) {
        AdoptState s = state;
        AdoptCli.Repo r = repo;
        if (s == null || r == null) return;
        List<AdoptState.Unit> units = s.units();
        int to = forward ? AdoptRanges.next(unit, units.size()) : AdoptRanges.prev(unit, units.size());
        if (to < 0) return;
        unit = to;
        AdoptState.Unit u = units.get(to);
        AdoptState.FileChange f = s.current().files().get(u.file());
        VirtualFile vf = LocalFileSystem.getInstance().findFileByNioFile(r.root().resolve(f.path()));
        if (vf != null) {
            int line = Math.max(0, f.ranges().get(u.range()).at() - 1);
            new OpenFileDescriptor(project, vf, line, 0).navigate(true);
        }
        fire();
    }

    @Override public void dispose() {
        synchronized (this) {
            disposed = true;
            if (watch != null) {
                try {
                    watch.close();
                } catch (IOException e) {
                    LOG.info("adopt: cannot close the watch: " + e.getMessage());
                }
            }
        }
        highlights.clear();
    }
}
