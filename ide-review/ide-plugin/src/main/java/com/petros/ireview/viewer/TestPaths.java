package com.petros.ireview.viewer;

import java.util.regex.Pattern;

/**
 * Test code, as the page's {@code isTest} (static/tree.js) tells it: a source set such as src/test or
 * src/integrationTest, else the names other languages use. A package called "test" inside src/main is production code.
 * Both answer {@code skills/web_diff/tests/test_paths_cases.json}. No IntelliJ imports.
 */
public final class TestPaths {
    private static final Pattern TEST_SET = Pattern.compile("(?:^|/)src/(?:\\w*T|(?:[\\w-]*-)?t)est(?:s|[A-Z]\\w*)?/");
    private static final Pattern TEST_NAME = Pattern.compile("(?:^|/)(?:tests?|__tests__|e2e)/|[._-](?:test|spec)\\.\\w+$|(?:^|/)(?:test_[^/]*|conftest)\\.py$");
    private static final Pattern MAIN = Pattern.compile("(?:^|/)src/main/");

    private TestPaths() {}

    public static boolean isTest(String path) {
        return TEST_SET.matcher(path).find() || (!MAIN.matcher(path).find() && TEST_NAME.matcher(path).find());
    }
}
