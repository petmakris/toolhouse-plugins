package com.petros.ireview.viewer;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The changed files as an IDE's commit window shows them: modules, then folders, then files. The same grouping as the
 * web page's {@code static/tree.js}; both run {@code skills/web_diff/tests/tree_cases.json}. No IntelliJ imports.
 */
public final class FileGroups {

    /** "shop/src/main/java/com/acme/A.java" is in module "shop.main", at "java/com/acme". Any other file is in the root module. */
    private static final Pattern MODULE = Pattern.compile("^(?:(.+)/)?src/([^/]+)/(?=(?:java|kotlin|groovy|scala|resources)/)");

    private FileGroups() {}

    /** A module or a folder. {@code key} stays the same while the files change, so a closed folder stays closed. */
    public record Node<T>(String key, String name, boolean module, List<Node<T>> dirs, List<Leaf<T>> files, int count) {}

    /** A file in its folder, under its own name. */
    public record Leaf<T>(String name, T file) {}

    /** The root module first, then the others by name; in each, folders by name, then files by name. A folder that holds only one folder is joined with it. */
    public static <T> List<Node<T>> tree(List<T> files, Function<T, String> pathOf, String root) {
        Map<String, Building<T>> modules = new LinkedHashMap<>();
        for (T f : files) {
            String path = pathOf.apply(f);
            Matcher m = MODULE.matcher(path);
            boolean inModule = m.find();
            String id = inModule ? m.group() : "";
            Building<T> at = modules.computeIfAbsent(id, k -> {
                String name = inModule ? String.join(".", m.group(1) == null ? root : m.group(1).replace('/', '.'), m.group(2)) : root;
                return new Building<>(id.isEmpty() ? "/" : id, name, true, !inModule);
            });
            at.count++;
            String[] steps = path.substring(id.length()).split("/", -1);
            for (int i = 0; i < steps.length - 1; i++) {
                String s = steps[i];
                Building<T> parent = at;
                at = parent.dirs.computeIfAbsent(s, k -> new Building<>(parent.key + s + "/", s, false, false));
                at.count++;
            }
            at.files.add(new Leaf<>(steps[steps.length - 1], f));
        }
        List<Node<T>> out = new ArrayList<>();
        for (Building<T> b : modules.values()) out.add(settle(b));
        out.sort(Comparator.<Node<T>, Boolean>comparing(n -> !modules.get(moduleId(n)).first).thenComparing(Node::name, FileGroups::byName));
        return out;
    }

    /** Every file under these nodes, in the order the tree shows them. Next file goes down this list. */
    public static <T> List<T> inOrder(List<Node<T>> nodes) {
        List<T> out = new ArrayList<>();
        for (Node<T> n : nodes) {
            out.addAll(inOrder(n.dirs()));
            for (Leaf<T> l : n.files()) out.add(l.file());
        }
        return out;
    }

    private static String moduleId(Node<?> n) {
        return n.key().equals("/") ? "" : n.key();
    }

    private static <T> Node<T> settle(Building<T> n) {
        String name = n.name;
        while (!n.module && n.dirs.size() == 1 && n.files.isEmpty()) {
            Building<T> only = n.dirs.values().iterator().next();
            name = name + "/" + only.name;
            n = only;
        }
        List<Node<T>> dirs = new ArrayList<>();
        for (Building<T> d : n.dirs.values()) dirs.add(settle(d));
        dirs.sort(Comparator.comparing(Node::name, FileGroups::byName));
        List<Leaf<T>> leaves = new ArrayList<>(n.files);
        leaves.sort(Comparator.comparing(Leaf::name, FileGroups::byName));
        return new Node<>(n.key, name, n.module, List.copyOf(dirs), List.copyOf(leaves), n.count);
    }

    /**
     * The order of {@code localeCompare("en", {sensitivity: "base", numeric: true})}: case and accents do not count, a run
     * of digits counts by its value, signs come before digits and digits before letters, as Unicode's collation has them.
     */
    static int byName(String a, String b) {
        String x = plain(a), y = plain(b);
        int i = 0, j = 0;
        while (i < x.length() && j < y.length()) {
            char c = x.charAt(i), d = y.charAt(j);
            if (Character.isDigit(c) && Character.isDigit(d)) {
                int ei = run(x, i), ej = run(y, j);
                int byValue = compareNumbers(x.substring(i, ei), y.substring(j, ej));
                if (byValue != 0) return byValue;
                i = ei;
                j = ej;
                continue;
            }
            int byRank = Integer.compare(rank(c), rank(d));
            if (byRank != 0) return byRank;
            if (c != d) return Character.compare(c, d);
            i++;
            j++;
        }
        return Integer.compare(x.length() - i, y.length() - j);
    }

    // Unicode's root collation puts these signs in this order, all before digits and letters.
    private static final String SIGNS = " _-,;:!?.'\"()[]{}@*/\\&#%`^+<=>|~$";

    private static int rank(char c) {
        int sign = SIGNS.indexOf(c);
        if (sign >= 0) return sign;
        if (Character.isDigit(c)) return SIGNS.length();
        if (Character.isLetter(c)) return SIGNS.length() + 1;
        return SIGNS.length() - 1;
    }

    private static String plain(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT);
    }

    private static int run(String s, int from) {
        int k = from;
        while (k < s.length() && Character.isDigit(s.charAt(k))) k++;
        return k;
    }

    private static int compareNumbers(String a, String b) {
        String x = a.replaceFirst("^0+(?=.)", ""), y = b.replaceFirst("^0+(?=.)", "");
        return x.length() != y.length() ? Integer.compare(x.length(), y.length()) : x.compareTo(y);
    }

    private static final class Building<T> {
        final String key;
        final String name;
        final boolean module;
        final boolean first;
        final Map<String, Building<T>> dirs = new LinkedHashMap<>();
        final List<Leaf<T>> files = new ArrayList<>();
        int count;

        Building(String key, String name, boolean module, boolean first) {
            this.key = key;
            this.name = name;
            this.module = module;
            this.first = first;
        }
    }
}
