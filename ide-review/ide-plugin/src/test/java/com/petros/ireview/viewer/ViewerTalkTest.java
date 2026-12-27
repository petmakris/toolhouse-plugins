package com.petros.ireview.viewer;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.petros.ireview.FakeReviewServer;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** The viewer's comments against the plugin's fake daemon, and the rules of where conversations stand and what is kept. */
class ViewerTalkTest {

    private static void await(BooleanSupplier cond) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            if (cond.getAsBoolean()) return;
            Thread.sleep(25);
        }
        fail("condition not met within 5s");
    }

    private static String row(String sid, String kind) {
        return "{\"sid\":\"" + sid + "\",\"title\":\"t " + sid + "\",\"kind\":\"" + kind + "\"}";
    }

    @Test void aCommentGoesToTheSessionAsThePageSendsItAndItsAnswerArrives() throws Exception {
        try (FakeReviewServer server = new FakeReviewServer()) {
            server.sessionsJson = "[" + row("261226-100000-a", "web-diff") + "]";
            WebDiffSessionClient client = new WebDiffSessionClient(server::baseUrl, "/repo", Duration.ofMillis(100));
            AtomicInteger changed = new AtomicInteger();
            client.addListener(new WebDiffSessionClient.Listener() {
                @Override public void onThreadChanged(String anchor, WebDiffSessionClient.ThreadInfo thread) { changed.incrementAndGet(); }
            });
            client.start();
            try {
                await(() -> client.currentSession().isPresent());
                String sid = client.currentSession().get().sid();
                Anchors.Anchor a = new Anchors.Anchor("src/Shop.java", Side.RIGHT, 12);
                String line = "    int total = 0;";
                client.say(sid, a.toString(), Anchors.event(a, line, "Why zero?\n"), "Why zero?", line);

                JsonObject submit = JsonParser.parseString(server.lastSubmitBody).getAsJsonObject();
                assertEquals("src/Shop.java:new:12", submit.get("anchor").getAsString());
                assertEquals("src/Shop.java:12 (new side)\n> int total = 0;\n\nWhy zero?", submit.get("text").getAsString());
                JsonObject said = JsonParser.parseString(server.lastThreadPostBody).getAsJsonObject();
                assertEquals("Why zero?", said.get("text").getAsString());
                assertEquals("user", said.get("role").getAsString());
                assertEquals(line, said.get("anchor_text").getAsString());
                assertEquals("ev1:asked", said.get("source_event_id").getAsString());

                Map<String, TalkPlaces.Talk> talks = TalkPlaces.parse(client.threads(sid));
                assertTrue(TalkThread.waiting(talks.get("src/Shop.java:new:12").messages()), "the reader spoke last: the dots show");

                JsonObject answer = new JsonObject();
                answer.addProperty("role", "agent");
                answer.addProperty("text", "It starts empty.");
                int v = server.addMessage("src/Shop.java:new:12", answer);
                server.pushSseEvent("thread-changed", "{\"anchor\":\"src/Shop.java:new:12\",\"version\":" + v + "}");
                await(() -> changed.get() > 0);
                talks = TalkPlaces.parse(client.threads(sid));
                assertFalse(TalkThread.waiting(talks.get("src/Shop.java:new:12").messages()));
                assertEquals("It starts empty.", talks.get("src/Shop.java:new:12").messages().get(1).text());
            } finally {
                client.stop();
            }
        }
    }

    @Test void theSessionsOfTheCheckoutAreListedNewestFirstAndAnOlderOneCanBeFollowed() throws Exception {
        try (FakeReviewServer server = new FakeReviewServer()) {
            server.sessionsJson = "[" + row("261226-090000-old", "web-diff") + "," + row("261226-100000-new", "web-diff") + ","
                + row("261226-110000-x", "ask-diff") + "]";
            WebDiffSessionClient client = new WebDiffSessionClient(server::baseUrl, "/repo", Duration.ofMillis(100));
            List<List<WebDiffSessionClient.SessionInfo>> heard = new CopyOnWriteArrayList<>();
            client.addListener(new WebDiffSessionClient.Listener() {
                @Override public void onSessions(List<WebDiffSessionClient.SessionInfo> sessions) { heard.add(sessions); }
            });
            client.start();
            try {
                await(() -> client.currentSession().isPresent());
                assertEquals("261226-100000-new", client.currentSession().get().sid());
                await(() -> !heard.isEmpty());
                assertEquals(List.of("261226-100000-new", "261226-090000-old"), heard.get(0).stream().map(WebDiffSessionClient.SessionInfo::sid).toList());
                assertEquals(2, client.sessions().size());
                client.pin("261226-090000-old");
                await(() -> client.currentSession().map(s -> s.sid().equals("261226-090000-old")).orElse(false));
            } finally {
                client.stop();
            }
        }
    }

    @Test void anchorsAreThePagesOwn() {
        assertEquals("a/b c.java:old:3", Anchors.of("a/b c.java", Side.LEFT, 3));
        Anchors.Anchor a = Anchors.parse("x:y.java:new:40");
        assertEquals(new Anchors.Anchor("x:y.java", Side.RIGHT, 40), a);
        assertNull(Anchors.parse("x.java:R:4"));
        assertNull(Anchors.parse(null));
    }

    @Test void theLeftSideOfTheUnstagedViewIsStagedAndItsConversationsStayInThatView() {
        assertEquals("A.java:staged:3", Anchors.of("A.java", Side.LEFT, 3, true));
        assertEquals("A.java:new:3", Anchors.of("A.java", Side.RIGHT, 3, true), "the right side is the disk in both views");
        Anchors.Anchor a = Anchors.parse("A.java:staged:3");
        assertEquals(Side.LEFT, a.side());
        assertTrue(a.staged());
        assertEquals("A.java:3 (staged side)\n> x\n\nwhy", Anchors.event(a, "x", "why"));
        List<String> lines = List.of("a", "b", "c");
        Map<String, TalkPlaces.Talk> talks = Map.of(
            "A.java:old:1", new TalkPlaces.Talk("A.java:old:1", List.of(new TalkThread.Message("user", "q", 0)), "a"),
            "A.java:staged:2", new TalkPlaces.Talk("A.java:staged:2", List.of(new TalkThread.Message("user", "q", 0)), "b"));
        assertEquals(List.of("A.java:old:1"), TalkPlaces.of("A.java", lines, lines, talks, Map.of(), null, false).stream().map(TalkPlaces.Place::anchor).toList());
        assertEquals(List.of("A.java:staged:2"), TalkPlaces.of("A.java", lines, lines, talks, Map.of(), null, true).stream().map(TalkPlaces.Place::anchor).toList());
    }

    private static TalkPlaces.Talk talk(String anchor, String lineText, String... roles) {
        List<TalkThread.Message> ms = new java.util.ArrayList<>();
        for (String r : roles) ms.add(new TalkThread.Message(r, r + " words", 0));
        return new TalkPlaces.Talk(anchor, ms, lineText);
    }

    @Test void aConversationFollowsItsLineAndAClosedOneOpensAgainWhenItGrows() {
        List<String> left = List.of("a", "b", "c");
        List<String> right = List.of("new", "a", "b", "c");
        Map<String, TalkPlaces.Talk> talks = new HashMap<>();
        talks.put("F.java:new:2", talk("F.java:new:2", "b", "user", "agent"));
        talks.put("F.java:old:1", talk("F.java:old:1", "a", "user"));
        talks.put("G.java:new:1", talk("G.java:new:1", "x", "user"));
        Map<String, Integer> shut = new HashMap<>();
        List<TalkPlaces.Place> places = TalkPlaces.of("F.java", left, right, talks, shut, null);
        assertEquals(2, places.size());
        TalkPlaces.Place moved = places.stream().filter(p -> p.anchor().equals("F.java:new:2")).findFirst().orElseThrow();
        assertEquals(3, moved.line(), "its line's text is on line 3 now");
        assertTrue(moved.open());

        shut.put("F.java:new:2", 2);
        moved = TalkPlaces.of("F.java", left, right, talks, shut, null).stream().filter(p -> p.anchor().equals("F.java:new:2")).findFirst().orElseThrow();
        assertFalse(moved.open(), "closed: it stays behind its marked number");

        talks.put("F.java:new:2", talk("F.java:new:2", "b", "user", "agent", "user", "agent"));
        moved = TalkPlaces.of("F.java", left, right, talks, shut, null).stream().filter(p -> p.anchor().equals("F.java:new:2")).findFirst().orElseThrow();
        assertTrue(moved.open(), "an answer came: it opens again");

        List<TalkPlaces.Place> asking = TalkPlaces.of("F.java", left, right, Map.of(), shut, "F.java:new:4");
        assertEquals(List.of(new TalkPlaces.Place("F.java:new:4", Side.RIGHT, 4, List.of(), true)), asking);
        assertTrue(TalkPlaces.of("F.java", left, right, Map.of(), shut, "F.java:new:9").isEmpty(), "past the end: no card");
    }

    @Test void seenMarksHoldWhileTheFileIsUnchangedAndSurviveAsJson() {
        ViewerMemory m = new ViewerMemory();
        assertTrue(m.toggleSeen("/repo", "git:fork", "A.java", "v1"));
        assertTrue(m.seen("/repo", "git:fork", "A.java", "v1"));
        assertFalse(m.seen("/repo", "git:fork", "A.java", "v2"), "its content changed: unseen again");
        assertFalse(m.seen("/repo", "session:s1", "A.java", "v1"), "each source has its own marks");
        assertFalse(m.toggleSeen("/repo", "", "B.java", ""), "a file with no version is never seen");
        m.fontSize = 15;
        m.numbers = false;
        m.checkout("/repo").lastFile = "A.java";
        m.checkout("/repo").drafts.put("A.java:new:3", "half a");
        ViewerMemory back = ViewerMemory.of(m.json());
        assertEquals(15, back.fontSize);
        assertFalse(back.numbers);
        assertEquals("A.java", back.checkout("/repo").lastFile);
        assertEquals("half a", back.checkout("/repo").drafts.get("A.java:new:3"));
        assertTrue(back.seen("/repo", "git:fork", "A.java", "v1"));
        assertTrue(m.toggleSeen("/repo", "git:fork", "A.java", "v1") == false && !m.seen("/repo", "git:fork", "A.java", "v1"), "✓ again takes the mark away");
        for (int i = 0; i < ViewerMemory.SOURCES_KEPT + 5; i++) m.toggleSeen("/repo", "session:" + i, "A.java", "v");
        assertEquals(ViewerMemory.SOURCES_KEPT, m.checkout("/repo").seen.size(), "marks are kept for the newest sources only");
        assertEquals(new ViewerMemory().json(), ViewerMemory.of("not json").json());
    }

    @Test void theSessionsItemVersionsAreTheFilesVersions() {
        Map<String, String> v = WebDiffSource.versions(JsonParser.parseString("{\"items\":{\"file:0\":3,\"__files__\":7}}").getAsJsonObject());
        assertEquals("3", v.get("file:0"));
        assertTrue(WebDiffSource.versions(null).isEmpty());
    }
}
