package com.petros.ireview.viewer;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.petros.ireview.DaemonSessionClient;

import java.io.IOException;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Follows the newest /web-diff session of the webcompanion daemon for a checkout (see {@link DaemonSessionClient} for
 * the lifecycle): its items, which push.py writes, and its threads. Comments go to the session with {@link #send}.
 */
public final class WebDiffSessionClient extends DaemonSessionClient<
        WebDiffSessionClient.SessionInfo, WebDiffSessionClient.ThreadInfo, WebDiffSessionClient.Listener> {

    public static final String KIND = "web-diff";

    public record SessionInfo(String sid, String title) implements DaemonSessionClient.Session {}

    public record ThreadInfo(String synthesis, int version, String anchorText, String question, long updatedAt)
            implements DaemonSessionClient.ThreadView {}

    public interface Listener extends DaemonSessionClient.SessionListener<SessionInfo> {
        /** An item of the session changed: {@code __files__}, {@code __meta__}, {@code __live__} or a {@code file:<n>}. */
        default void onItemChanged(String sid, String anchor, long version) {}

        default void onThreadChanged(String anchor, ThreadInfo thread) {}

        default void onThreadDeleted(String anchor) {}
    }

    public WebDiffSessionClient(Supplier<String> baseUrl, String checkout, Duration pollInterval) {
        super(KIND, 3, "web-diff-sse", baseUrl, checkout, pollInterval);
    }

    /** One item's body, or null when the session has no such item. Blocking: never on the UI thread. */
    public JsonObject item(String sid, String anchor) throws IOException {
        HttpRequest req = request(sid, "items/" + URLEncoder.encode(anchor, StandardCharsets.UTF_8).replace("+", "%20")).GET().build();
        try {
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 404) return null;
            if (resp.statusCode() / 100 != 2) throw new IOException("item " + anchor + ": HTTP " + resp.statusCode());
            JsonElement body = JsonParser.parseString(resp.body()).getAsJsonObject().get("body");
            return body != null && body.isJsonObject() ? body.getAsJsonObject() : null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }

    /** Sends a comment, as the page's {@code send} does: the anchor is {@code <path>:old|new:<line>}. */
    public CompletableFuture<Void> send(String anchor, String text) {
        return submit(anchor, text);
    }

    @Override protected SessionInfo toSession(JsonObject row) {
        return new SessionInfo(str(row, "sid"), str(row, "title"));
    }

    @Override protected ThreadInfo toThread(BulkThread t) {
        return new ThreadInfo(t.synthesis(), t.version(), t.anchorText(), t.question(), t.updatedAt());
    }

    @Override protected void notifyThreadChanged(Listener l, String anchor, ThreadInfo t) {
        l.onThreadChanged(anchor, t);
    }

    @Override protected void notifyThreadDeleted(Listener l, String anchor) {
        l.onThreadDeleted(anchor);
    }

    @Override protected String resumeCommand() { return "/web-diff"; }

    @Override protected String threadSeedWarning() {
        return "The conversations of this diff did not load; they come back when the connection does.";
    }

    @Override protected void onStreamEvent(String sid, String name, JsonObject data, long gen) {
        if (!"item-changed".equals(name)) return;
        JsonElement initial = data.get("initial");
        if (initial != null && initial.isJsonPrimitive() && initial.getAsBoolean()) return;
        String anchor = str(data, "anchor");
        JsonElement v = data.get("version");
        long version = v != null && v.isJsonPrimitive() ? v.getAsLong() : -1;
        fire("onItemChanged", l -> l.onItemChanged(sid, anchor, version));
    }

    static String str(JsonObject o, String key) {
        JsonElement v = o == null ? null : o.get(key);
        return v == null || !v.isJsonPrimitive() ? "" : v.getAsString();
    }
}
