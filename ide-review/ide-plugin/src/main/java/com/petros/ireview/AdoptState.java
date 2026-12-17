package com.petros.ireview;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * One adoption as the plugin shows it, read from the two files {@code webcompanion adopt}
 * writes: {@code state.json} (every step, what is in, declined and in conflict) and
 * {@code current.json} (the step last brought in, its files and their changed ranges).
 * The formats are in webcompanion's {@code docs/adopt.md}. No IntelliJ imports.
 */
public record AdoptState(String repo, String branch, String source, List<Step> steps,
                         Current current, Integer next) {

    public enum StepState { PENDING, APPLIED, CONFLICT, DECLINED }

    /** Step {@code n} (from 1). {@code declinedPaths} holds the files left out of a step partly declined. */
    public record Step(int n, String name, String why, StepState state, List<String> declinedPaths) {}

    /** A changed range of a file after the merge: lines {@code at..at+lines-1} are new and replaced {@code removed} lines. */
    public record Range(int at, int lines, int removed) {}

    /** A file of the current step. {@code conflict} is "conflict", "binary" or null; base/ours/theirs are snapshot paths. */
    public record FileChange(String path, String result, List<Range> ranges, String conflict, boolean open,
                             String base, String ours, String theirs) {
        /** A text conflict whose markers are still in the file: the one the three-way merge settles. */
        public boolean needsMerge() {
            return "conflict".equals(conflict) && open && base != null && ours != null && theirs != null;
        }
    }

    /** The step last brought in ({@code step} 0 before the first). {@code from} differs from {@code step} for a range. */
    public record Current(int from, int step, String name, String why, List<FileChange> files) {
        public static final Current NONE = new Current(0, 0, "", "", List.of());
    }

    /** A change the Alt+N / Alt+P keys walk to: range {@code range} of file {@code file} of the current step. */
    public record Unit(int file, int range) {}

    /** Parses both files. {@code currentJson} may be null (the flow has no current.json yet). Null when the flow is stopped. */
    public static AdoptState parse(String stateJson, String currentJson) {
        JsonObject state = JsonParser.parseString(stateJson).getAsJsonObject();
        if (bool(state, "stopped")) return null;

        Set<Integer> applied = new HashSet<>();
        for (JsonElement e : array(state, "applied")) {
            JsonObject entry = e.getAsJsonObject();
            for (int k = integer(entry, "from", 0); k <= integer(entry, "to", 0); k++) applied.add(k);
        }
        Set<Integer> conflicted = new HashSet<>();
        for (JsonElement e : array(state, "conflicts")) conflicted.add(integer(e.getAsJsonObject(), "step", 0));

        JsonArray stepsJson = array(state, "steps");
        List<Step> steps = new ArrayList<>();
        for (int i = 0; i < stepsJson.size(); i++) {
            int n = i + 1;
            JsonObject s = stepsJson.get(i).getAsJsonObject();
            boolean whole = false;
            List<String> paths = new ArrayList<>();
            for (JsonElement e : array(state, "declined")) {
                JsonObject d = e.getAsJsonObject();
                if (integer(d, "step", 0) != n) continue;
                String path = string(d, "path");
                if (path == null) whole = true; else paths.add(path);
            }
            StepState st = applied.contains(n) ? (conflicted.contains(n) ? StepState.CONFLICT : StepState.APPLIED)
                : whole ? StepState.DECLINED : StepState.PENDING;
            steps.add(new Step(n, string(s, "name", ""), string(s, "why", ""), st, List.copyOf(paths)));
        }

        Current current = Current.NONE;
        Integer next = null;
        if (currentJson != null && !currentJson.isBlank()) {
            JsonObject c = JsonParser.parseString(currentJson).getAsJsonObject();
            List<FileChange> files = new ArrayList<>();
            for (JsonElement e : array(c, "files")) {
                JsonObject f = e.getAsJsonObject();
                List<Range> ranges = new ArrayList<>();
                for (JsonElement r : array(f, "ranges")) {
                    JsonObject ro = r.getAsJsonObject();
                    ranges.add(new Range(integer(ro, "at", 1), integer(ro, "lines", 0), integer(ro, "removed", 0)));
                }
                files.add(new FileChange(string(f, "path", ""), string(f, "result", ""), List.copyOf(ranges),
                    string(f, "conflict"), bool(f, "open"), string(f, "base"), string(f, "ours"), string(f, "theirs")));
            }
            current = new Current(integer(c, "from", 0), integer(c, "step", 0), string(c, "name", ""),
                string(c, "why", ""), List.copyOf(files));
            next = c.has("next") && !c.get("next").isJsonNull() ? c.get("next").getAsInt() : null;
        } else {
            for (Step s : steps) {
                if (s.state() == StepState.PENDING) { next = s.n(); break; }
            }
        }
        return new AdoptState(string(state, "repo", ""), string(state, "branch", ""), string(state, "source", ""),
            List.copyOf(steps), current, next);
    }

    public int count() { return steps.size(); }

    /** The step last brought in, or null before the first. */
    public Step currentStep() {
        int k = current.step();
        return k >= 1 && k <= steps.size() ? steps.get(k - 1) : null;
    }

    /** Every changed range of the current step, file by file, in the order the keys walk them. */
    public List<Unit> units() {
        List<Unit> out = new ArrayList<>();
        for (int f = 0; f < current.files().size(); f++) {
            for (int r = 0; r < current.files().get(f).ranges().size(); r++) out.add(new Unit(f, r));
        }
        return out;
    }

    /** The current step's files whose conflict markers are still there. */
    public List<FileChange> openConflicts() {
        return current.files().stream().filter(f -> "conflict".equals(f.conflict()) && f.open()).toList();
    }

    // --- JSON helpers that never throw on a missing or null key ---

    private static JsonArray array(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && !e.isJsonNull() ? e.getAsString() : null;
    }

    private static String string(JsonObject o, String key, String otherwise) {
        String s = string(o, key);
        return s != null ? s : otherwise;
    }

    private static int integer(JsonObject o, String key, int otherwise) {
        JsonElement e = o.get(key);
        return e != null && !e.isJsonNull() ? e.getAsInt() : otherwise;
    }

    private static boolean bool(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && !e.isJsonNull() && e.getAsBoolean();
    }
}
