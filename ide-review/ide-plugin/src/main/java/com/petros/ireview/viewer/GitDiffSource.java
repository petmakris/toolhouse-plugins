package com.petros.ireview.viewer;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.openapi.vfs.newvfs.BulkFileListener;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.petros.ireview.BaseBranchResolver;
import com.petros.ireview.DiffSettings;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;

/**
 * The files on disk of a checkout against a base, with no Claude session: {@code HEAD}, the fork point with the base
 * branch, or a revision the user types. The right side is each file's own document; the changed ranges come from the
 * IDE's diff. A saved, added or deleted file, a commit and a checkout tell the listeners.
 */
public final class GitDiffSource implements DiffSource {
    private static final Logger LOG = Logger.getInstance(GitDiffSource.class);

    /** What the files on disk are compared with. */
    public sealed interface Base {
        record Head() implements Base {}

        /** Where the branch forked from the base branch {@link BaseBranchResolver} picks. */
        record ForkPoint() implements Base {}

        record Revision(String revision) implements Base {}
    }

    private final Project project;
    private final GitCli git;
    private final Base base;
    private final ExecutorService exec = AppExecutorUtil.createBoundedApplicationPoolExecutor("Diff viewer git", 1);
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    /** A listing after saves runs on {@link #exec}, the thread of every other listing, so two never overlap. */
    private final Settle settle = new Settle(this::relistLater, 250);
    /** The left text of each path at the base the last listing used. */
    private final Map<String, String> lefts = new HashMap<>();
    private volatile String baseSha = "";
    private volatile List<DiffFile> last = List.of();
    private volatile Map<String, String> versions = Map.of();
    private volatile boolean disposed;

    public GitDiffSource(@NotNull Project project, @NotNull Path root, @NotNull Base base) {
        this.project = project;
        this.git = new GitCli(root);
        this.base = base;
        project.getMessageBus().connect(this).subscribe(VirtualFileManager.VFS_CHANGES, new BulkFileListener() {
            @Override public void after(@NotNull List<? extends @NotNull VFileEvent> events) {
                if (events.stream().anyMatch(e -> concerns(e.getPath()))) settle.poke();
            }
        });
    }

    @Override public Kind kind() { return Kind.LIVE; }

    @Override public String label() { return "Live"; }

    @Override public String link() { return null; }

    @Override public String checkout() { return git.root().toString(); }

    @Override public boolean comments() { return false; }

    @Override public CompletableFuture<List<DiffFile>> files() {
        return CompletableFuture.supplyAsync(this::list, exec);
    }

    @Override public String version(DiffFile file) {
        return versions.getOrDefault(file.path(), "");
    }

    @Override public CompletableFuture<FileSides> load(DiffFile file) {
        return CompletableFuture.supplyAsync(() -> {
            String left;
            synchronized (lefts) { left = lefts.get(file.oldPath()); }
            if (left == null && file.status() != DiffFile.Status.ADDED) {
                try {
                    byte[] b = git.show(baseSha, List.of(file.oldPath())).get(file.oldPath());
                    left = b == null ? "" : Texts.of(b);
                } catch (IOException e) {
                    throw new IllegalStateException(e.getMessage(), e);
                }
            }
            if (left == null) left = "";
            VirtualFile vf = file.status() == DiffFile.Status.DELETED ? null : find(file.path());
            String right = vf == null ? "" : readText(vf);
            boolean binary = file.binary() || right == null;
            return new FileSides(file, left, right == null ? "" : right, binary ? null : vf, null,
                ImportRules.language(file.path()), binary);
        }, exec);
    }

    @Override public void addListener(Listener l) { listeners.add(l); }

    @Override public void removeListener(Listener l) { listeners.remove(l); }

    @Override public void dispose() {
        disposed = true;
        settle.close();
        listeners.clear();
        exec.shutdownNow();
    }

    // ── listing ─────────────────────────────────────────────────────────────

    private List<DiffFile> list() {
        try {
            baseSha = git.text("rev-parse", "--verify", resolveBase() + "^{commit}");
            List<String[]> rows = new ArrayList<>(GitCli.nameStatus(git.run("diff", "-z", "-M", "--name-status", baseSha, "--")));
            for (String p : new String(git.run("ls-files", "--others", "--exclude-standard", "-z"), StandardCharsets.UTF_8).split("\0")) {
                // A nested repository is listed as "sub/": it is not a file.
                if (!p.isEmpty() && !p.endsWith("/")) rows.add(new String[]{"A", p, p});
            }
            List<String> olds = rows.stream().filter(r -> !r[0].equals("A")).map(r -> r[1]).distinct().toList();
            Map<String, byte[]> shown = git.show(baseSha, olds);
            List<DiffFile> out = new ArrayList<>();
            Map<String, String> nextLefts = new HashMap<>();
            Map<String, String> nextVersions = new HashMap<>();
            for (String[] r : rows) {
                DiffFile.Status status = DiffFile.Status.of(r[0]);
                String left = status == DiffFile.Status.ADDED ? "" : textOrNull(shown.get(r[1]));
                VirtualFile vf = status == DiffFile.Status.DELETED ? null : find(r[2]);
                String right = status == DiffFile.Status.DELETED ? "" : vf != null ? readText(vf) : diskText(r[2]);
                boolean binary = left == null || right == null;
                if (!binary) nextLefts.put(r[1], left);
                nextVersions.put(r[2], Integer.toHexString(Objects.hash(baseSha, status.name(), left, right)));
                out.add(describe(r[2], r[1], status, binary ? "" : left, binary ? "" : right, binary));
            }
            synchronized (lefts) {
                lefts.clear();
                lefts.putAll(nextLefts);
            }
            out.sort(Comparator.comparing(DiffFile::path));
            versions = nextVersions;
            last = out;
            return out;
        } catch (IOException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    static DiffFile describe(String path, String old, DiffFile.Status status, String left, String right, boolean binary) {
        if (binary) return new DiffFile(path, path, old, status, Texts.kind(path, ""), 0, 0, false, true);
        List<String> l = Rows.splitLines(left), r = Rows.splitLines(right);
        Counts c;
        if (status == DiffFile.Status.ADDED) c = new Counts(r.size(), 0, false);
        else if (status == DiffFile.Status.DELETED) c = new Counts(0, l.size(), false);
        else c = DiffModel.of(l, r, Comparisons.hunks(l, r), ImportRules.language(path)).counts;
        return new DiffFile(path, path, old, status, Texts.kind(path, right.isEmpty() ? left : right), c.added(), c.removed(), c.quiet(), false);
    }

    private String resolveBase() throws IOException {
        return switch (base) {
            case Base.Head h -> "HEAD";
            case Base.Revision r -> r.revision();
            case Base.ForkPoint f -> {
                Set<String> names = new LinkedHashSet<>(Arrays.asList(
                    new String(git.run("for-each-ref", "--format=%(refname:short)", "refs/heads", "refs/remotes"), StandardCharsets.UTF_8).split("\n")));
                String originHead;
                try {
                    originHead = git.text("rev-parse", "--abbrev-ref", "origin/HEAD");
                } catch (IOException e) {
                    originHead = "";
                }
                String ref = BaseBranchResolver.resolve(DiffSettings.get(project).baseBranch(), originHead, names)
                    .orElseThrow(() -> new IOException("no base branch: tried " + BaseBranchResolver.PIN + ", origin/HEAD and "
                        + String.join(", ", BaseBranchResolver.candidates())));
                yield git.text("merge-base", ref, "HEAD");
            }
        };
    }

    // ── following the disk ──────────────────────────────────────────────────

    private boolean concerns(String path) {
        String root = git.root().toString();
        if (!path.startsWith(root + "/")) return false;
        String rel = path.substring(root.length() + 1);
        if (!rel.startsWith(".git/")) return true;
        return rel.equals(".git/HEAD") || rel.equals(".git/index") || rel.startsWith(".git/refs/");
    }

    private void relistLater() {
        try {
            exec.execute(this::relist);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            // closed meanwhile
        }
    }

    private void relist() {
        if (disposed) return;
        List<DiffFile> before = last;
        List<DiffFile> now;
        try {
            now = list();
        } catch (RuntimeException e) {
            LOG.info("diff viewer: listing failed: " + e.getMessage());
            return;
        }
        List<String> changed = changedPaths(before, now);
        if (!changed.isEmpty()) for (Listener l : listeners) l.filesChanged(changed);
    }

    static List<String> changedPaths(List<DiffFile> before, List<DiffFile> now) {
        Map<String, DiffFile> was = new HashMap<>();
        for (DiffFile f : before) was.put(f.path(), f);
        Set<String> out = new LinkedHashSet<>();
        Set<String> seen = new HashSet<>();
        for (DiffFile f : now) {
            seen.add(f.path());
            if (!Objects.equals(was.get(f.path()), f)) out.add(f.path());
        }
        for (DiffFile f : before) if (!seen.contains(f.path())) out.add(f.path());
        return new ArrayList<>(out);
    }

    // ── reading ─────────────────────────────────────────────────────────────

    private VirtualFile find(String path) {
        return LocalFileSystem.getInstance().findFileByNioFile(git.root().resolve(path));
    }

    private static String readText(VirtualFile vf) {
        return com.intellij.openapi.application.ApplicationManager.getApplication().runReadAction((com.intellij.openapi.util.Computable<String>) () -> textOf(vf));
    }

    /** What the user sees: the document's text when the file is open, unsaved typing included, else the disk's. */
    private static String textOf(VirtualFile vf) {
        if (!vf.isValid() || vf.isDirectory()) return "";
        Document d = FileDocumentManager.getInstance().getCachedDocument(vf);
        if (d != null) return d.getText();
        try {
            return Texts.of(vf.contentsToByteArray());
        } catch (IOException e) {
            return null;
        }
    }

    private String diskText(String path) {
        try {
            Path p = git.root().resolve(path);
            if (Files.isSymbolicLink(p)) return Files.readSymbolicLink(p).toString();
            if (!Files.isRegularFile(p)) return "";
            return Files.size(p) > Texts.MAX_TEXT ? null : Texts.of(Files.readAllBytes(p));
        } catch (IOException e) {
            return null;
        }
    }

    private static String textOrNull(byte[] b) {
        return b == null ? "" : Texts.of(b);
    }
}
