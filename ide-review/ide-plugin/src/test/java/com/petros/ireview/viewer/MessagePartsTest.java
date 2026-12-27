package com.petros.ireview.viewer;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The words of an answer, as the page's prose.js reads them: both run prose_cases.json. */
class MessagePartsTest {

    private static final List<String> PATHS = List.of("shop/src/main/java/com/acme/Shop.java", "README.md");

    @Test void everyCaseOfThePageNamesTheSameFileAndMarksTheSameLines() throws Exception {
        JsonObject cases = JsonParser.parseString(Files.readString(Path.of("../skills/web_diff/tests/prose_cases.json"))).getAsJsonObject();
        List<String> paths = new ArrayList<>();
        cases.getAsJsonArray("paths").forEach(p -> paths.add(p.getAsString()));
        for (JsonElement e : cases.getAsJsonArray("files")) {
            JsonObject c = e.getAsJsonObject();
            MessageParts.FileRef to = MessageParts.fileOf(c.get("text").getAsString(), paths);
            JsonElement want = c.get("to");
            if (want == null || want.isJsonNull()) assertNull(to, c.get("text").getAsString());
            else assertEquals(new MessageParts.FileRef(want.getAsJsonObject().get("file").getAsInt(), want.getAsJsonObject().get("line").getAsInt()), to, c.get("text").getAsString());
        }
        for (JsonElement e : cases.getAsJsonArray("fences")) {
            JsonObject c = e.getAsJsonObject(), want = c.getAsJsonObject("out");
            MessageParts.CodeBlock got = MessageParts.fence(c.get("info").getAsString(), c.get("text").getAsString());
            List<String> marks = new ArrayList<>();
            want.getAsJsonArray("marks").forEach(m -> marks.add(m.getAsString()));
            assertEquals(new MessageParts.CodeBlock(want.get("lang").getAsString(), want.get("text").getAsString(), marks), got, c.get("info").getAsString());
        }
    }

    @Test void htmlInAMessageIsShownAsTextAndNeverRuns() {
        String html = prose("Look <script>alert(1)</script> <b>here</b>\n\n<div onclick=\"x()\">block</div>");
        assertFalse(html.contains("<script"), html);
        assertFalse(html.contains("<b>"), html);
        assertFalse(html.contains("<div"), html);
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"), html);
        assertTrue(html.contains("&lt;div onclick=&quot;x()&quot;&gt;block&lt;/div&gt;"), html);
    }

    @Test void aLinkGoesOnlyToTheWebOrToMailAndAnImageIsItsWords() {
        String html = prose("[web](https://example.com/a) [mail](mailto:a@b.c) [run](javascript:alert(1)) [disk](file:///etc/passwd) ![a cat](https://example.com/cat.png)");
        assertTrue(html.contains("<a href=\"https://example.com/a\">web</a>"), html);
        assertTrue(html.contains("<a href=\"mailto:a@b.c\">mail</a>"), html);
        assertFalse(html.contains("javascript:"), html);
        assertFalse(html.contains("file:///"), html);
        assertFalse(html.contains("<img"), html);
        assertTrue(html.contains("run") && html.contains("disk") && html.contains("a cat"), html);
    }

    @Test void aFileOfTheDiffInBackticksIsAButtonToItsLine() {
        String html = prose("See `Shop.java:12`, `README` and `notAFile`.");
        assertTrue(html.contains("<a href=\"file:0:12\" title=\"shop/src/main/java/com/acme/Shop.java\"><code>Shop.java:12</code></a>"), html);
        assertTrue(html.contains("<a href=\"file:1:0\""), html);
        assertTrue(html.contains("<code>notAFile</code>") && !html.contains("notAFile</code></a>"), html);
    }

    @Test void codeBlocksAndChoicesStandBetweenTheProse() {
        String text = "Two ways:\n\n```java\nint a;\n```\n\n| a | b |\n|---|---|\n| 1 | 2 |\n\n```diff java\n-int a;\n+int b;\n```\n\nWhich?\n\n```choices\nThe first\n\n  The second \n```\n";
        List<MessageParts.Part> parts = MessageParts.parts(text, PATHS, true);
        assertEquals(List.of(MessageParts.Prose.class, MessageParts.CodeBlock.class, MessageParts.Prose.class, MessageParts.CodeBlock.class,
            MessageParts.Prose.class, MessageParts.Choices.class), parts.stream().map(Object::getClass).toList());
        assertEquals(new MessageParts.CodeBlock("java", "int a;", List.of()), parts.get(1));
        assertEquals(new MessageParts.CodeBlock("java", "int a;\nint b;", List.of("del", "add")), parts.get(3));
        assertTrue(((MessageParts.Prose) parts.get(2)).html().contains("<table>"));
        assertEquals(List.of("The first", "The second"), ((MessageParts.Choices) parts.get(5)).options());
        assertFalse(MessageParts.parts(text, PATHS, false).stream().anyMatch(p -> p instanceof MessageParts.Choices), "only the last answer offers choices");
    }

    @Test void headingsStartTwoLevelsDownAndListsStayLists() {
        String html = prose("# Big\n\n#### Small\n\n- one\n- two\n\n1. first");
        assertTrue(html.contains("<h3>Big</h3>") && html.contains("<h6>Small</h6>"), html);
        assertTrue(html.contains("<ul>") && html.contains("<ol>"), html);
    }

    @Test void theReadersWordsKeepTheirLinesAndShowTheirHtmlAsText() {
        assertEquals("<p>why &lt;b&gt;?<br>and this</p>", MessageParts.plainHtml(" why <b>?\nand this "));
    }

    private static String prose(String text) {
        StringBuilder b = new StringBuilder();
        for (MessageParts.Part p : MessageParts.parts(text, PATHS, true)) if (p instanceof MessageParts.Prose pr) b.append(pr.html());
        return b.toString();
    }
}
