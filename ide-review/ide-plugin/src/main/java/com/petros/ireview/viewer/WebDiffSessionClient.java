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

        /** Every discovery poll: the sessions of the checkout, newest first. */
        default void onSessions(java.util.List<SessionInfo> sessions) {}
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

    /** Writes an item of the session, as the page writes {@code __here__}. Blocking. */
    public void putItem(String sid, String anchor, JsonObject body) throws IOException {
        answer(request(sid, "items/" + URLEncoder.encode(anchor, StandardCharsets.UTF_8).replace("+", "%20"))
            .header("Content-Type", "application/json").PUT(HttpRequest.BodyPublishers.ofString(body.toString())).build(), "items/" + anchor);
    }

    /** Sends a comment, as the page's {@code send} does: the anchor is {@code <path>:old|new:<line>}. */
    public CompletableFuture<Void> send(String anchor, String text) {
        return submit(anchor, text);
    }

    /**
     * A comment of the viewer, as the page's {@code send} makes it: the event to the session, then the reader's words
     * into the conversation with the line's text, so it is shown at once and follows its line. Blocking.
     */
    public void say(String sid, String anchor, String event, String said, String lineText) throws IOException {
        JsonObject submit = new JsonObject();
        submit.addProperty("anchor", anchor);
        submit.addProperty("text", event);
        JsonObject answer = post(sid, "api/submit", submit);
        String eventId = str(answer, "event_id");
        JsonObject message = new JsonObject();
        message.addProperty("text", said);
        message.addProperty("role", "user");
        message.addProperty("anchor_text", lineText);
        if (!eventId.isEmpty()) message.addProperty("source_event_id", eventId + ":asked");
        post(sid, "threads/" + URLEncoder.encode(anchor, StandardCharsets.UTF_8).replace("+", "%20"), message);
    }

    /** Every conversation of the session with all its messages: {@code {anchor: {messages, anchor_text, ...}}}. Blocking. */
    public JsonObject threads(String sid) throws IOException {
        return get(sid, "threads");
    }

    /** The session's state: {@code items} holds the version of each item. Blocking. */
    public JsonObject poll(String sid) throws IOException {
        return get(sid, "poll");
    }

    /** The web-diff sessions of this checkout, newest first. Blocking. */
    public java.util.List<SessionInfo> sessions() throws IOException {
        try {
            java.util.List<SessionInfo> out = new java.util.ArrayList<>();
            for (JsonObject row : sessionRows()) out.add(toSession(row));
            out.sort((a, b) -> b.sid().compareTo(a.sid()));
            return out;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }

    private JsonObject get(String sid, String route) throws IOException {
        return answer(request(sid, route).GET().build(), route);
    }

    private JsonObject post(String sid, String route, JsonObject body) throws IOException {
        return answer(request(sid, route).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(), route);
    }

    private JsonObject answer(HttpRequest req, String route) throws IOException {
        try {
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() / 100 != 2) throw new IOException(route + ": HTTP " + resp.statusCode());
            JsonElement body = resp.body() == null || resp.body().isBlank() ? null : JsonParser.parseString(resp.body());
            return body != null && body.isJsonObject() ? body.getAsJsonObject() : new JsonObject();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        } catch (RuntimeException e) {
            throw new IOException(route + ": " + e.getMessage(), e);
        }
    }

    @Override protected void onSessionsListed(java.util.List<JsonObject> rows) {
        java.util.List<SessionInfo> out = new java.util.ArrayList<>();
        for (JsonObject row : rows) out.add(toSession(row));
        out.sort((a, b) -> b.sid().compareTo(a.sid()));
        fire("onSessions", l -> l.onSessions(out));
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
