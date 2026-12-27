package com.petros.ireview.viewer;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Test code is told from production code as the page's isTest tells it: both run test_paths_cases.json. */
class TestPathsTest {
    @Test void everyCaseOfThePageIsAnsweredAlike() throws Exception {
        JsonObject cases = JsonParser.parseString(Files.readString(Path.of("../skills/web_diff/tests/test_paths_cases.json"))).getAsJsonObject();
        for (JsonElement p : cases.getAsJsonArray("tests")) assertEquals(true, TestPaths.isTest(p.getAsString()), p.getAsString());
        for (JsonElement p : cases.getAsJsonArray("code")) assertEquals(false, TestPaths.isTest(p.getAsString()), p.getAsString());
    }
}
