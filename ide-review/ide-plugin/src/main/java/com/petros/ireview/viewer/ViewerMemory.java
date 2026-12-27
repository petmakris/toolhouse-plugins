package com.petros.ireview.viewer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the viewer keeps across restarts, as one JSON text: the text size and the line numbers switch for every diff,
 * and for each checkout the last file, the source picked, the view (All or Unstaged), the two hide switches, the closed
 * folders, the viewed marks of each source and view, the unsent comments and the closed conversations. No IntelliJ imports; {@code ViewerStore} saves it with the IDE's settings.
 */
public final class ViewerMemory {
    /** The viewed marks of a source's Unstaged view are kept under its key with this after it. */
    public static final String UNSTAGED = "|unstaged";
    /** Viewed marks are kept for this many sources (and views) of a checkout, the newest. */
    static final int SOURCES_KEPT = 20;
    private static final Gson GSON = new GsonBuilder().create();

    public int fontSize = -1;
    public boolean numbers = true;
    public Map<String, Checkout> checkouts = new LinkedHashMap<>();

    public static final class Checkout {
        public String lastFile = "";
        /** The source shown last: "git:fork", "git:head", "git:rev:<revision>" or "session:<sid>". */
        public String base = "";
        /** The sid of the newest session when {@code base} was chosen: a newer one is shown first. */
        public String newest = "";
        /** "all", or "unstaged": only what is not staged, against what is. */
        public String view = "all";
        /** Test code leaves the tree, the counts and the keys. Off from the start. */
        public boolean hideTests;
        /** A viewed file leaves the tree, the counts and the keys. On from the start. */
        public boolean hideViewed = true;
        public List<String> closed = new ArrayList<>();
        /** Source key → path → the version the file had when it was marked seen. */
        public LinkedHashMap<String, Map<String, String>> seen = new LinkedHashMap<>();
        public Map<String, String> drafts = new HashMap<>();
        /** Anchor → how many messages the conversation had when it was closed. */
        public Map<String, Integer> shut = new HashMap<>();
    }

    public Checkout checkout(String root) {
        Checkout c = checkouts.computeIfAbsent(root, k -> new Checkout());
        if (c.closed == null) c.closed = new ArrayList<>();
        if (c.seen == null) c.seen = new LinkedHashMap<>();
        if (c.drafts == null) c.drafts = new HashMap<>();
        if (c.shut == null) c.shut = new HashMap<>();
        if (c.lastFile == null) c.lastFile = "";
        if (c.base == null) c.base = "";
        if (c.newest == null) c.newest = "";
        if (c.view == null) c.view = "all";
        return c;
    }

    /** A file is seen while its version is the one it had when it was marked; a file with no version is never seen. */
    public boolean seen(String root, String source, String path, String version) {
        if (version == null || version.isEmpty()) return false;
        Map<String, String> s = checkout(root).seen.get(source);
        return s != null && version.equals(s.get(path));
    }

    /** Marks a file seen, or unseen when it was; the answer is whether it is seen now. */
    public boolean toggleSeen(String root, String source, String path, String version) {
        Checkout c = checkout(root);
        Map<String, String> s = c.seen.remove(source);
        if (s == null) s = new HashMap<>();
        c.seen.put(source, s); // the source used last goes to the end
        boolean now = !version.isEmpty() && !version.equals(s.get(path));
        if (now) s.put(path, version);
        else s.remove(path);
        while (c.seen.size() > SOURCES_KEPT) c.seen.remove(c.seen.keySet().iterator().next());
        return now;
    }

    /** Marks a file viewed or not. */
    public void setSeen(String root, String source, String path, String version, boolean on) {
        boolean now = seen(root, source, path, version);
        if (now != on && !(on && (version == null || version.isEmpty()))) toggleSeen(root, source, path, version);
    }

    /** Takes every viewed mark of a source, both views, off; the answer puts them back with {@link #putBack}. */
    public Map<String, Map<String, String>> unmarkAll(String root, String source) {
        Checkout c = checkout(root);
        Map<String, Map<String, String>> taken = new LinkedHashMap<>();
        for (String key : List.of(source, source + UNSTAGED)) {
            Map<String, String> s = c.seen.get(key);
            if (s != null && !s.isEmpty()) taken.put(key, new HashMap<>(s));
            if (s != null) s.clear();
        }
        return taken;
    }

    /** The marks {@link #unmarkAll} took, back; a mark set since stays as it is. */
    public void putBack(String root, Map<String, Map<String, String>> taken) {
        Checkout c = checkout(root);
        for (Map.Entry<String, Map<String, String>> e : taken.entrySet()) {
            Map<String, String> s = c.seen.computeIfAbsent(e.getKey(), k -> new HashMap<>());
            for (Map.Entry<String, String> m : e.getValue().entrySet()) s.putIfAbsent(m.getKey(), m.getValue());
        }
    }

    /** True when a source has a viewed mark in either view. */
    public boolean anySeen(String root, String source) {
        Checkout c = checkout(root);
        for (String key : List.of(source, source + UNSTAGED)) if (c.seen.get(key) != null && !c.seen.get(key).isEmpty()) return true;
        return false;
    }

    public String json() {
        return GSON.toJson(this);
    }

    public static ViewerMemory of(String json) {
        if (json == null || json.isBlank()) return new ViewerMemory();
        try {
            ViewerMemory m = GSON.fromJson(json, ViewerMemory.class);
            if (m == null) return new ViewerMemory();
            if (m.checkouts == null) m.checkouts = new LinkedHashMap<>();
            return m;
        } catch (JsonParseException e) {
            return new ViewerMemory();
        }
    }
}
