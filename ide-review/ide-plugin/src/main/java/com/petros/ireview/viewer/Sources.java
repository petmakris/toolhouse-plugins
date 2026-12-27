package com.petros.ireview.viewer;

import com.google.gson.JsonObject;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.petros.ireview.ServerDiscovery;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Where the viewer's files can come from for one checkout: each /web-diff session of the webcompanion daemon for it,
 * newest first, and git with no session (against HEAD, the fork point or a revision). It follows the daemon's sessions
 * for as long as the viewer is open, so a session that starts is offered at once.
 */
final class Sources implements Disposable {

    /** One source the bar offers. {@code key} names it in {@link ViewerMemory}; {@code title} is its line in the list. */
    sealed interface Choice {
        String key();

        String title();
    }

    record Session(String sid, String name) implements Choice {
        @Override public String key() { return "session:" + sid; }

        /** "Session 09:53: <title>": the time of day is in the sid, yyMMdd-HHmmss-…, and tells sessions of the same title apart. */
        @Override public String title() {
            String at = sid.matches("\\d{6}-\\d{6}.*") ? " " + sid.substring(7, 9) + ":" + sid.substring(9, 11) : "";
            return "Session" + at + ": " + (name == null || name.isBlank() ? sid : name);
        }
    }

    record Git(GitDiffSource.Base base) implements Choice {
        @Override public String key() {
            return switch (base) {
                case GitDiffSource.Base.Head h -> "git:head";
                case GitDiffSource.Base.ForkPoint f -> "git:fork";
                case GitDiffSource.Base.Revision r -> "git:rev:" + r.revision();
            };
        }

        @Override public String title() {
            return switch (base) {
                case GitDiffSource.Base.Head h -> "Git: the files on disk against HEAD";
                case GitDiffSource.Base.ForkPoint f -> "Git: the files on disk against the fork point";
                case GitDiffSource.Base.Revision r -> r.revision().isEmpty() ? "Git: the files on disk against a revision…" : "Git: against " + r.revision();
            };
        }
    }

    private final Project project;
    private final Path root;
    private final WebDiffSessionClient client;
    private volatile List<WebDiffSessionClient.SessionInfo> sessions = List.of();
    private volatile boolean listed;

    /** {@code changed} hears, off the UI thread, every listing whose sessions differ from the last one. */
    Sources(Project project, Path root, Consumer<List<WebDiffSessionClient.SessionInfo>> changed) {
        this.project = project;
        this.root = root;
        this.client = new WebDiffSessionClient(() -> ServerDiscovery.resolve(Path.of(System.getProperty("user.home"))),
            root.toString(), Duration.ofSeconds(3));
        client.addListener(new WebDiffSessionClient.Listener() {
            @Override public void onSessions(List<WebDiffSessionClient.SessionInfo> now) {
                boolean differ = !now.equals(sessions);
                sessions = List.copyOf(now);
                listed = true;
                if (differ) changed.accept(sessions);
            }
        });
        client.start();
    }

    Path root() {
        return root;
    }

    WebDiffSessionClient client() {
        return client;
    }

    /** True once the daemon answered a listing, or could not be reached for {@code ms}. Blocking. */
    boolean waitListed(long ms) {
        long end = System.currentTimeMillis() + ms;
        while (!listed && System.currentTimeMillis() < end) {
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return listed;
    }

    /** Every choice, sessions first and newest first, then git. */
    List<Choice> choices() {
        List<Choice> out = new ArrayList<>();
        for (WebDiffSessionClient.SessionInfo s : sessions) out.add(new Session(s.sid(), s.title()));
        out.add(new Git(new GitDiffSource.Base.ForkPoint()));
        out.add(new Git(new GitDiffSource.Base.Head()));
        out.add(new Git(new GitDiffSource.Base.Revision("")));
        return out;
    }

    /** The sid of the newest session, or "". */
    String newest() {
        return sessions.isEmpty() ? "" : sessions.get(0).sid();
    }

    /**
     * What to show first: a session newer than {@code newestThen} (the newest when the remembered choice was made), else
     * the remembered choice when it still exists, else the newest session, else git against the fork point. A
     * {@code /web-diff} run since the viewer was last used is what the reader wants to see.
     */
    Choice first(String remembered, String newestThen) {
        return first(sessions, remembered, newestThen);
    }

    static Choice first(List<WebDiffSessionClient.SessionInfo> sessions, String remembered, String newestThen) {
        if (!sessions.isEmpty() && !sessions.get(0).sid().equals(newestThen)) return new Session(sessions.get(0).sid(), sessions.get(0).title());
        if (remembered != null && remembered.startsWith("git:")) return git(remembered);
        if (remembered != null && remembered.startsWith("session:")) {
            String sid = remembered.substring("session:".length());
            for (WebDiffSessionClient.SessionInfo s : sessions) if (s.sid().equals(sid)) return new Session(s.sid(), s.title());
        }
        if (!sessions.isEmpty()) return new Session(sessions.get(0).sid(), sessions.get(0).title());
        return new Git(new GitDiffSource.Base.ForkPoint());
    }

    static Choice git(String key) {
        if (key.equals("git:head")) return new Git(new GitDiffSource.Base.Head());
        if (key.startsWith("git:rev:")) return new Git(new GitDiffSource.Base.Revision(key.substring("git:rev:".length())));
        return new Git(new GitDiffSource.Base.ForkPoint());
    }

    /** The source of a choice; the caller disposes it. A session's source makes the client follow that session. */
    DiffSource open(Choice c) {
        return switch (c) {
            case Session s -> {
                client.pin(s.sid());
                yield new WebDiffSource(client, s.sid());
            }
            case Git g -> new GitDiffSource(project, root, g.base());
        };
    }

    /** The session's follower beat lately: saved files arrive by themselves. Blocking. */
    boolean alive(String sid) {
        try {
            JsonObject live = client.item(sid, "__live__");
            if (live == null || !live.has("on") || !live.get("on").getAsBoolean()) return false;
            double at = live.has("at") ? live.get("at").getAsDouble() : 0;
            return System.currentTimeMillis() / 1000.0 - at < 150;
        } catch (Exception e) {
            return false;
        }
    }

    @Override public void dispose() {
        client.stop();
    }

}
