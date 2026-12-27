package com.petros.ireview.viewer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The cases /web-diff's page and push.py answer in tests/test_web_diff.py, answered by the viewer's logic. */
class ViewerCasesTest {
    private static final JsonObject CASES = load();

    private static JsonObject load() {
        try {
            return JsonParser.parseString(Files.readString(Path.of("../skills/web_diff/tests/rows_cases.json"))).getAsJsonObject();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<Hunk> hunks(JsonElement e) {
        List<Hunk> out = new ArrayList<>();
        for (JsonElement h : e.getAsJsonArray()) {
            JsonArray a = h.getAsJsonArray();
            out.add(new Hunk(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt(), a.get(3).getAsInt()));
        }
        return out;
    }

    private static List<String> strings(JsonElement e) {
        List<String> out = new ArrayList<>();
        for (JsonElement s : e.getAsJsonArray()) out.add(s.getAsString());
        return out;
    }

    private static String json(Object o) {
        return new com.google.gson.Gson().toJson(o);
    }

    @Test void rowsShowEveryLineOnceAsThePageDoes() {
        for (JsonElement e : CASES.getAsJsonArray("align")) {
            JsonObject c = e.getAsJsonObject();
            List<Object> got = new ArrayList<>();
            for (Row r : Rows.align(c.get("left").getAsInt(), c.get("right").getAsInt(), hunks(c.get("hunks")))) {
                got.add(List.of(r.left, r.right, r.type.name().toLowerCase()));
            }
            assertEquals(c.get("rows").toString(), json(got), c.get("name").getAsString());
        }
    }

    @Test void theLinesThatImportAreThePagesAndPushs() {
        for (JsonElement e : CASES.getAsJsonArray("imports")) {
            JsonObject c = e.getAsJsonObject();
            assertEquals(c.get("lines_that_import").toString(),
                json(new ArrayList<>(ImportFold.importLines(strings(c.get("lines")), c.get("lang").getAsString()))), c.get("lang").getAsString());
        }
    }

    @Test void blocksOfImportsChangesAndCountsAreThePagesAndPushs() {
        for (JsonElement e : CASES.getAsJsonArray("folds")) {
            JsonObject c = e.getAsJsonObject();
            String name = c.get("name").getAsString();
            DiffModel m = DiffModel.of(Rows.splitLines(c.get("left").getAsString()), Rows.splitLines(c.get("right").getAsString()),
                hunks(c.get("hunks")), c.get("lang").getAsString());
            List<Object> folds = new ArrayList<>();
            for (Row r : m.rows) folds.add(r.fold() < 0 ? null : r.fold());
            assertEquals(c.get("fold").toString(), new com.google.gson.GsonBuilder().serializeNulls().create().toJson(folds), name);
            assertEquals(c.get("changes").toString(), json(m.changes), name);
            List<Integer> quiet = new ArrayList<>();
            for (int i = 0; i < m.rows.size(); i++) if (m.rows.get(i).quiet()) quiet.add(i);
            assertEquals(c.get("quiet_rows").toString(), json(quiet), name);
            assertEquals(new Counts(c.get("add").getAsInt(), c.get("gone").getAsInt(), c.get("quiet").getAsBoolean()), m.counts, name);
        }
    }

    @Test void changedWordsAreThePages() {
        for (JsonElement e : CASES.getAsJsonArray("words")) {
            JsonObject c = e.getAsJsonObject();
            WordDiff.Marks m = WordDiff.of(c.get("a").getAsString(), c.get("b").getAsString());
            Map<String, Object> both = new LinkedHashMap<>();
            if (m != null) { both.put("l", m.left()); both.put("r", m.right()); }
            assertEquals(c.get("marks").toString(), m == null ? "null" : json(both), c.get("a").getAsString());
        }
    }

    @Test void linesAreFollowedAsThePageFollowsThem() {
        for (JsonElement e : CASES.getAsJsonArray("follows")) {
            JsonObject c = e.getAsJsonObject();
            assertEquals(c.get("to").getAsInt(), LineFollow.follows(strings(c.get("was")), strings(c.get("now")), c.get("line").getAsInt()));
        }
        for (JsonElement e : CASES.getAsJsonArray("moved")) {
            JsonObject c = e.getAsJsonObject();
            String was = c.get("was").isJsonNull() ? null : c.get("was").getAsString();
            assertEquals(c.get("to").getAsInt(), LineFollow.moved(strings(c.get("lines")), c.get("line").getAsInt(), was));
        }
    }

    @Test void typingKeepsTheChangedRangesAsThePageKeepsThem() {
        for (JsonElement e : CASES.getAsJsonArray("editHunks")) {
            JsonObject c = e.getAsJsonObject();
            List<Hunk> got = HunkEdit.edit(hunks(c.get("hunks")), strings(c.get("left")), strings(c.get("after")),
                c.get("at").getAsInt(), c.get("removed").getAsInt(), c.get("lines").getAsJsonArray().size());
            assertEquals(c.get("to").toString(), json(got.stream().map(Hunk::toArray).toList()));
        }
        for (JsonElement e : CASES.getAsJsonArray("lineDiff")) {
            JsonObject c = e.getAsJsonObject();
            assertEquals(c.get("hunks").toString(), json(HunkEdit.lineDiff(strings(c.get("a")), strings(c.get("b"))).stream().map(Hunk::toArray).toList()));
        }
    }

    @Test void languagesArePushs() {
        JsonObject langs = CASES.getAsJsonObject("languages");
        for (String path : langs.keySet()) assertEquals(langs.get(path).getAsString(), ImportRules.language(path), path);
    }
}
