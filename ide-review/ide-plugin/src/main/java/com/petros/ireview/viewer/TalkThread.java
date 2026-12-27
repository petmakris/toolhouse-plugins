package com.petros.ireview.viewer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/** One conversation on a line, as the daemon keeps it: {@code messages} with {@code role}, {@code text} and {@code ts}. No IntelliJ imports. */
public final class TalkThread {

    private TalkThread() {}

    /** A message: {@code role} is "user" for the reader and "agent" for the answer; {@code ts} is in seconds, 0 when unknown. */
    public record Message(String role, String text, double ts) {
        public boolean agent() {
            return "agent".equals(role);
        }
    }

    public static List<Message> messages(JsonObject thread) {
        List<Message> out = new ArrayList<>();
        JsonElement m = thread == null ? null : thread.get("messages");
        if (m == null || !m.isJsonArray()) return out;
        for (JsonElement e : (JsonArray) m) {
            if (!e.isJsonObject()) continue;
            JsonObject o = e.getAsJsonObject();
            String text = string(o, "text");
            if (text.isEmpty()) continue;
            String role = string(o, "role");
            double ts = o.has("ts") && o.get("ts").isJsonPrimitive() && o.get("ts").getAsJsonPrimitive().isNumber() ? o.get("ts").getAsDouble() : 0;
            out.add(new Message(role.isEmpty() ? "user" : role, text, ts));
        }
        return out;
    }

    /** The reader spoke last: an answer is awaited, and the waiting dots show. */
    public static boolean waiting(List<Message> messages) {
        return !messages.isEmpty() && !messages.get(messages.size() - 1).agent();
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }
}
