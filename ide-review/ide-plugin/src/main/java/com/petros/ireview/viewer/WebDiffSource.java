package com.petros.ireview.viewer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.concurrency.AppExecutorUtil;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;

/**
 * One /web-diff session's diff: the items push.py writes ({@code __meta__}, {@code __files__}, {@code file:<n>}). The
 * browser page and the viewer show the same diff. When the session is of the files on disk, the right side is the
 * project's own document, and a file the session's follower sends is read again from the disk at once.
 */
public final class WebDiffSource implements DiffSource {
    private final WebDiffSessionClient client;
    private final String sid;
    private final ExecutorService exec = AppExecutorUtil.createBoundedApplicationPoolExecutor("Diff viewer session", 2);
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Settle settle = new Settle(this::announce, 150);
    private final Set<String> changedIds = new LinkedHashSet<>();
    private final WebDiffSessionClient.Listener follow;
    private volatile JsonObject meta;
    private volatile Map<String, String> pathOfId = Map.of();
    private volatile Map<String, String> versions = Map.of();

    /** {@code client} is attached to session {@code sid}; the source does not stop it. */
    public WebDiffSource(WebDiffSessionClient client, String sid) {
        this.client = client;
        this.sid = sid;
        this.follow = new WebDiffSessionClient.Listener() {
            @Override public void onItemChanged(String from, String anchor, long version) {
                if (!sid.equals(from) || !(anchor.equals("__files__") || anchor.startsWith("file:") || anchor.startsWith(UNSTAGED))) return;
                synchronized (changedIds) { changedIds.add(anchor); }
                // One push writes many items: one answer for all of them.
                settle.poke();
            }
        };
        client.addListener(follow);
    }

    public String sid() { return sid; }

    public WebDiffSessionClient client() { return client; }

    /** The session's {@code __meta__}: checkout, base, head ("worktree" for the files on disk), title, pr. Blocking. */
    public JsonObject meta() throws IOException {
        JsonObject m = meta;
        if (m == null) {
            m = client.item(sid, "__meta__");
            if (m == null) throw new IOException("the session has no __meta__ yet");
            meta = m;
        }
        return m;
    }

    @Override public Kind kind() {
        JsonObject m = metaOrNull();
        if (m == null) return Kind.REVISIONS;
        if ("worktree".equals(WebDiffSessionClient.str(m, "head"))) return Kind.LIVE;
        return m.has("pr") && m.get("pr").isJsonObject() ? Kind.PULL_REQUEST : Kind.REVISIONS;
    }

    @Override public String label() {
        JsonObject m = metaOrNull();
        if (m == null) return "";
        return switch (kind()) {
            case LIVE -> "Live";
            case PULL_REQUEST -> m.getAsJsonObject("pr").has("number") ? "#" + m.getAsJsonObject("pr").get("number").getAsString() : "Pull request";
            case REVISIONS -> {
                String head = WebDiffSessionClient.str(m, "head");
                yield head.substring(0, Math.min(8, head.length()));
            }
        };
    }

    @Override public String link() {
        JsonObject m = metaOrNull();
        return m != null && kind() == Kind.PULL_REQUEST ? WebDiffSessionClient.str(m.getAsJsonObject("pr"), "url") : null;
    }

    @Override public String checkout() {
        JsonObject m = metaOrNull();
        return m == null ? "" : WebDiffSessionClient.str(m, "checkout");
    }

    @Override public boolean comments() { return true; }

    @Override public CompletableFuture<List<DiffFile>> files() {
        return listing().thenApply(Listing::all);
    }

    /** A page of the files on disk has a second list, {@code unstaged}: what is not staged, against what is. */
    @Override public CompletableFuture<Listing> listing() {
        return CompletableFuture.supplyAsync(() -> {
            try {
                meta();
                JsonObject body = client.item(sid, "__files__");
                List<DiffFile> out = parseFiles(body, "files");
                List<DiffFile> part = body != null && body.has("unstaged") && body.get("unstaged").isJsonArray() ? parseFiles(body, "unstaged") : null;
                versions = versions(client.poll(sid));
                Map<String, String> ids = new HashMap<>();
                for (DiffFile f : out) ids.put(f.id(), f.path());
                if (part != null) for (DiffFile f : part) ids.put(f.id(), f.path());
                pathOfId = ids;
                return new Listing(out, part);
            } catch (IOException e) {
                throw new IllegalStateException(e.getMessage(), e);
            }
        }, exec);
    }

    @Override public String version(DiffFile file) {
        return versions.getOrDefault(file.id(), "");
    }

    /** The version of each item, from the session's {@code poll}: {@code {items: {anchor: version}}}. */
    static Map<String, String> versions(JsonObject poll) {
        Map<String, String> out = new HashMap<>();
        JsonElement items = poll == null ? null : poll.get("items");
        if (items == null || !items.isJsonObject()) return out;
        for (Map.Entry<String, JsonElement> e : items.getAsJsonObject().entrySet()) {
            if (e.getValue().isJsonPrimitive()) out.put(e.getKey(), e.getValue().getAsString());
        }
        return out;
    }

    static List<DiffFile> parseFiles(JsonObject body) {
        return parseFiles(body, "files");
    }

    static List<DiffFile> parseFiles(JsonObject body, String list) {
        List<DiffFile> out = new ArrayList<>();
        if (body == null || !body.has(list) || !body.get(list).isJsonArray()) return out;
        for (JsonElement e : body.getAsJsonArray(list)) {
            JsonObject f = e.getAsJsonObject();
            String path = WebDiffSessionClient.str(f, "path");
            String old = f.has("old") ? WebDiffSessionClient.str(f, "old") : path;
            out.add(new DiffFile(WebDiffSessionClient.str(f, "id"), path, old.isEmpty() ? path : old,
                DiffFile.Status.of(WebDiffSessionClient.str(f, "status")), WebDiffSessionClient.str(f, "kind"),
                num(f, "add"), num(f, "gone"), f.has("quiet") && f.get("quiet").getAsBoolean(), false));
        }
        return out;
    }

    @Override public CompletableFuture<FileSides> load(DiffFile file) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                meta();
                JsonObject body = client.item(sid, file.id());
                if (body == null) throw new IOException("no item " + file.id());
                boolean binary = body.has("binary") && body.get("binary").getAsBoolean();
                String left = WebDiffSessionClient.str(body, "left"), right = WebDiffSessionClient.str(body, "right");
                VirtualFile vf = null;
                if (kind() == Kind.LIVE && !binary && file.status() != DiffFile.Status.DELETED) {
                    vf = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(Path.of(checkout()).resolve(file.path()));
                }
                return new FileSides(file, left, right, vf, vf != null ? null : hunks(body.getAsJsonArray("hunks")),
                    WebDiffSessionClient.str(body, "lang"), binary);
            } catch (IOException e) {
                throw new IllegalStateException(e.getMessage(), e);
            }
        }, exec);
    }

    static List<Hunk> hunks(JsonArray a) {
        List<Hunk> out = new ArrayList<>();
        if (a == null) return out;
        for (JsonElement h : a) {
            JsonArray x = h.getAsJsonArray();
            out.add(new Hunk(x.get(0).getAsInt(), x.get(1).getAsInt(), x.get(2).getAsInt(), x.get(3).getAsInt()));
        }
        return out;
    }

    @Override public void addListener(Listener l) { listeners.add(l); }

    @Override public void removeListener(Listener l) { listeners.remove(l); }

    @Override public void dispose() {
        client.removeListener(follow);
        settle.close();
        listeners.clear();
        exec.shutdownNow();
    }

    private void announce() {
        List<String> anchors;
        synchronized (changedIds) {
            anchors = new ArrayList<>(changedIds);
            changedIds.clear();
        }
        List<String> paths = new ArrayList<>();
        Map<String, String> ids = pathOfId;
        for (String a : anchors) {
            String p = ids.get(a);
            if (p == null) continue;
            paths.add(p);
            // The follower sent a saved file: the document reads the disk now, not when the window gets the focus.
            if (kind() == Kind.LIVE) {
                VirtualFile vf = LocalFileSystem.getInstance().findFileByNioFile(Path.of(checkout()).resolve(p));
                if (vf != null) VfsUtil.markDirtyAndRefresh(true, false, false, vf);
            }
        }
        for (Listener l : listeners) l.filesChanged(paths);
    }

    /** What {@link #meta()} read, never a request: the bar asks on the UI thread. Null until {@link #files()} ran. */
    private JsonObject metaOrNull() {
        return meta;
    }

    private static int num(JsonObject o, String key) {
        JsonElement v = o.get(key);
        return v != null && v.isJsonPrimitive() ? v.getAsInt() : 0;
    }
}
