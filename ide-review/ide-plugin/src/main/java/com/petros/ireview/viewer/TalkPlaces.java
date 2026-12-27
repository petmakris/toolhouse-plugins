package com.petros.ireview.viewer;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Where the conversations of a file stand, as the page's {@code placeThreads} and {@code isShut} say: each under the
 * line it was asked on, followed to where that line's text is now. A closed one stays behind its marked line number
 * and opens again by itself when its conversation grows. No IntelliJ imports.
 */
public final class TalkPlaces {
    private TalkPlaces() {}

    /** A conversation as the daemon keeps it. {@code anchorText} is the line's text when it was asked. */
    public record Talk(String anchor, List<TalkThread.Message> messages, String anchorText) {}

    /** One conversation on screen: under {@code line} of {@code side}; {@code open} when its card stands there. */
    public record Place(String anchor, Side side, int line, List<TalkThread.Message> messages, boolean open) {}

    /** The bulk {@code threads} route: {@code {anchor: {messages, anchor_text, ...}}}. Conversations with no message are left out. */
    public static Map<String, Talk> parse(JsonObject bulk) {
        Map<String, Talk> out = new LinkedHashMap<>();
        if (bulk == null) return out;
        for (Map.Entry<String, JsonElement> e : bulk.entrySet()) {
            if (!e.getValue().isJsonObject()) continue;
            JsonObject t = e.getValue().getAsJsonObject();
            List<TalkThread.Message> messages = TalkThread.messages(t);
            if (messages.isEmpty()) continue;
            JsonElement text = t.get("anchor_text");
            out.put(e.getKey(), new Talk(e.getKey(), messages, text != null && text.isJsonPrimitive() ? text.getAsString() : null));
        }
        return out;
    }

    /** Closed, and nothing was said since. */
    public static boolean shut(Talk talk, Integer shutAt) {
        return shutAt != null && shutAt == talk.messages().size();
    }

    /**
     * The conversations of {@code path}, with the lines of its two sides now; {@code asking} is a new comment's anchor
     * with no conversation yet, or null.
     */
    public static List<Place> of(String path, List<String> left, List<String> right, Map<String, Talk> talks,
                                 Map<String, Integer> shut, String asking) {
        return of(path, left, right, talks, shut, asking, false);
    }

    /** {@code unstaged}: the Unstaged view, whose left side is what is staged; a left conversation shows only in its own view. */
    public static List<Place> of(String path, List<String> left, List<String> right, Map<String, Talk> talks,
                                 Map<String, Integer> shut, String asking, boolean unstaged) {
        List<Place> out = new ArrayList<>();
        for (Talk t : talks.values()) {
            Anchors.Anchor a = Anchors.parse(t.anchor());
            if (a == null || !a.path().equals(path) || (a.side() == Side.LEFT && a.staged() != unstaged)) continue;
            List<String> lines = a.side() == Side.LEFT ? left : right;
            int line = LineFollow.moved(lines, a.line(), t.anchorText());
            if (line == 0) line = Math.min(a.line(), lines.size());
            if (line < 1) continue;
            out.add(new Place(t.anchor(), a.side(), line, t.messages(), !shut(t, shut.get(t.anchor()))));
        }
        Anchors.Anchor ask = Anchors.parse(asking);
        if (ask != null && ask.path().equals(path) && !talks.containsKey(asking)) {
            int size = (ask.side() == Side.LEFT ? left : right).size();
            if (ask.line() >= 1 && ask.line() <= size) out.add(new Place(asking, ask.side(), ask.line(), List.of(), true));
        }
        return out;
    }
}
