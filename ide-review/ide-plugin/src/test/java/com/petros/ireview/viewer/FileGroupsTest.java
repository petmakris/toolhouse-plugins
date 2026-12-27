package com.petros.ireview.viewer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** The tree runs every case of the web page's tree_cases.json, the file static/tree.js runs too. */
class FileGroupsTest {

    @Test void everyCaseOfThePageGivesTheSameTree() throws Exception {
        JsonArray cases = JsonParser.parseString(Files.readString(Path.of("../skills/web_diff/tests/tree_cases.json")))
            .getAsJsonObject().getAsJsonArray("cases");
        assertTrue(cases.size() >= 8);
        for (JsonElement e : cases) {
            JsonObject c = e.getAsJsonObject();
            List<String> paths = strings(c.getAsJsonArray("paths"));
            List<FileGroups.Node<String>> t = FileGroups.tree(paths, Function.identity(), c.get("root").getAsString());
            String name = c.get("name").getAsString();
            assertEquals(c.get("tree").toString(), show(t).toString(), name);
            assertEquals(strings(c.getAsJsonArray("keys")), t.stream().map(FileGroups.Node::key).toList(), name);
            assertEquals(strings(c.getAsJsonArray("order")), FileGroups.inOrder(t), name);
        }
    }

    @Test void aFolderKeepsItsKeyWhenItsFilesChange() {
        String before = FileGroups.tree(List.of("a/b/x.txt"), Function.<String>identity(), "r").get(0).dirs().get(0).key();
        String after = FileGroups.tree(List.of("a/b/x.txt", "a/b/y.txt"), Function.<String>identity(), "r").get(0).dirs().get(0).key();
        assertEquals(before, after);
    }

    private static JsonArray show(List<FileGroups.Node<String>> nodes) {
        JsonArray out = new JsonArray();
        for (FileGroups.Node<String> n : nodes) {
            JsonArray one = new JsonArray();
            one.add(n.name());
            one.add(n.count());
            one.add(show(n.dirs()));
            JsonArray files = new JsonArray();
            n.files().forEach(l -> files.add(l.name()));
            one.add(files);
            out.add(one);
        }
        return out;
    }

    private static List<String> strings(JsonArray a) {
        List<String> out = new ArrayList<>();
        a.forEach(x -> out.add(x.getAsString()));
        return out;
    }
}
