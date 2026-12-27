package com.petros.ireview.viewer;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import javax.swing.event.HyperlinkEvent;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

/** A conversation of a line, built and driven with no IDE running. */
class ConversationTest {

    private static final class Host implements Conversation.Host {
        final List<String> calls = new ArrayList<>();
        CompletableFuture<Object> reply = CompletableFuture.completedFuture(null);
        String draft = "";
        @Override public List<String> paths() { return List.of("shop/src/main/java/com/acme/Shop.java"); }
        @Override public void open(int file, int line) { calls.add("open " + file + ":" + line); }
        @Override public CompletableFuture<?> send(String text) { calls.add("send " + text); return reply; }
        @Override public void close() { calls.add("close"); }
        @Override public String draft() { return draft; }
        @Override public void keep(String d) { draft = d; }
        @Override public void copy(String text) { calls.add("copy " + text); }
        @Override public void browse(String url) { calls.add("browse " + url); }
    }

    private final Host host = new Host();

    private Conversation talk(TalkThread.Message... messages) throws Exception {
        Conversation[] c = new Conversation[1];
        SwingUtilities.invokeAndWait(() -> {
            c[0] = new Conversation(host, () -> StandIn.palette(false), CodeColours.none(new Font(Font.MONOSPACED, Font.PLAIN, 13)));
            c[0].setMessages(List.of(messages));
            c[0].setSize(600, c[0].heightFor(600));
            c[0].doLayout();
        });
        return c[0];
    }

    private static TalkThread.Message user(String text) { return new TalkThread.Message("user", text, 1); }
    private static TalkThread.Message agent(String text) { return new TalkThread.Message("agent", text, 2); }

    @Test void theDaemonsThreadGivesTheMessagesInOrder() {
        var thread = JsonParser.parseString("{\"messages\":[{\"role\":\"user\",\"text\":\"why?\",\"ts\":1766780000.5},{\"role\":\"agent\",\"text\":\"because\"},{\"role\":\"agent\",\"text\":\"\"}]}").getAsJsonObject();
        List<TalkThread.Message> m = TalkThread.messages(thread);
        assertEquals(List.of(new TalkThread.Message("user", "why?", 1766780000.5), new TalkThread.Message("agent", "because", 0)), m);
        assertFalse(TalkThread.waiting(m));
        assertTrue(TalkThread.waiting(m.subList(0, 1)));
        assertTrue(TalkThread.messages(JsonParser.parseString("{}").getAsJsonObject()).isEmpty());
    }

    @Test void enterSendsTheWordsAndTheBoxEmptiesWhenTheyArrive() throws Exception {
        Conversation c = talk();
        SwingUtilities.invokeAndWait(() -> {
            c.box().area().setText("  why here?  ");
            key(c.box().area(), KeyEvent.VK_ENTER, 0);
        });
        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(List.of("send why here?"), host.calls);
        assertEquals("", c.box().area().getText());
    }

    @Test void shiftEnterIsANewLineAndAnEmptyBoxSendsNothing() throws Exception {
        Conversation c = talk();
        SwingUtilities.invokeAndWait(() -> {
            key(c.box().area(), KeyEvent.VK_ENTER, 0);
            c.box().area().setText("a");
            c.box().area().setCaretPosition(1);
            key(c.box().area(), KeyEvent.VK_ENTER, KeyEvent.SHIFT_DOWN_MASK);
        });
        assertEquals("a\n", c.box().area().getText());
        assertTrue(host.calls.isEmpty());
    }

    @Test void wordsThatDoNotArriveStayAndTheBoxSaysSo() throws Exception {
        host.reply = new CompletableFuture<>();
        Conversation c = talk();
        SwingUtilities.invokeAndWait(() -> {
            c.box().area().setText("lost words");
            key(c.box().area(), KeyEvent.VK_ENTER, 0);
            host.reply.completeExceptionally(new RuntimeException("no daemon"));
        });
        SwingUtilities.invokeAndWait(() -> {});
        assertEquals("lost words", c.box().area().getText());
        assertTrue(c.box().hasFailed());
    }

    @Test void escClosesAndWhatWasTypedIsKeptAsTheDraft() throws Exception {
        Conversation c = talk(user("first"));
        SwingUtilities.invokeAndWait(() -> {
            c.box().area().setText("half a tho");
            key(c.box().area(), KeyEvent.VK_ESCAPE, 0);
        });
        assertEquals(List.of("close"), host.calls);
        assertEquals("half a tho", host.draft);
        Conversation again = talk(user("first"));
        assertEquals("half a tho", again.box().area().getText(), "the next card of the line starts with the draft");
    }

    @Test void aRedrawKeepsTheBoxAndWhatIsInIt() throws Exception {
        Conversation c = talk(user("first"));
        SwingUtilities.invokeAndWait(() -> {
            c.box().area().setText("typing");
            c.setMessages(List.of(user("first"), agent("answer")));
        });
        assertEquals("typing", c.box().area().getText());
    }

    @Test void theDotsShowOnlyWhileAnAnswerIsAwaited() throws Exception {
        assertTrue(kinds(talk(user("why?"))).contains(WaitingDots.class));
        assertFalse(kinds(talk(user("why?"), agent("because"))).contains(WaitingDots.class));
        assertFalse(kinds(talk()).contains(WaitingDots.class));
    }

    @Test void onlyTheLastAnswerOffersChoicesAndAChoiceSendsItself() throws Exception {
        String ask = "Which?\n\n```choices\nThis one\nThat one\n```";
        Conversation c = talk(user("q"), agent(ask), user("This one"), agent(ask));
        List<ChoiceButton> choices = all(c, ChoiceButton.class);
        assertEquals(List.of("This one", "That one"), choices.stream().map(ChoiceButton::text).toList());
        SwingUtilities.invokeAndWait(() -> choices.get(1).click());
        assertEquals(List.of("send That one"), host.calls);
    }

    @Test void codeHasACopyButtonAndAFileNameOpensTheFile() throws Exception {
        Conversation c = talk(agent("See `Shop.java:12` and [docs](https://example.com/d).\n\n```java\nint a;\n```"));
        List<CodeBlockView> code = all(c, CodeBlockView.class);
        assertEquals(1, code.size());
        SwingUtilities.invokeAndWait(() -> code.get(0).copyButton().click());
        JEditorPane prose = all(c, JEditorPane.class).get(0);
        for (String href : List.of("file:0:12", "https://example.com/d", "javascript:alert(1)")) {
            HyperlinkEvent e = new HyperlinkEvent(prose, HyperlinkEvent.EventType.ACTIVATED, null, href);
            for (var l : prose.getHyperlinkListeners()) l.hyperlinkUpdate(e);
        }
        assertEquals(List.of("copy int a;", "open 0:12", "browse https://example.com/d"), host.calls);
    }

    @Test void htmlInAnAnswerOrAQuestionIsShownAsText() throws Exception {
        Conversation c = talk(user("is <b>this</b> safe?"), agent("<img src=x onerror=alert(1)> **bold**"));
        for (JEditorPane p : all(c, JEditorPane.class)) {
            String text = p.getDocument().getText(0, p.getDocument().getLength());
            assertFalse(p.getText().contains("<img"), p.getText());
            assertFalse(p.getText().contains("<b>this"), p.getText());
            assertTrue(text.contains("<b>this</b>") || text.contains("<img src=x onerror=alert(1)>"), text);
        }
    }

    @Test void theCardGrowsWithItsWordsAndShrinksWithItsWidth() throws Exception {
        String longer = "word ".repeat(200);
        Conversation small = talk(agent("short"));
        Conversation big = talk(agent(longer));
        assertTrue(big.heightFor(600) > small.heightFor(600));
        assertTrue(big.heightFor(300) > big.heightFor(600));
    }

    private static void key(JComponent c, int code, int modifiers) {
        Object name = c.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(code, modifiers));
        assertNotNull(name, "no key " + code);
        c.getActionMap().get(name).actionPerformed(new java.awt.event.ActionEvent(c, 0, ""));
    }

    private static List<Class<?>> kinds(Conversation c) {
        List<Class<?>> out = new ArrayList<>();
        for (Component k : c.flow().getComponents()) out.add(k.getClass());
        return out;
    }

    private static <T> List<T> all(Container in, Class<T> type) {
        List<T> out = new ArrayList<>();
        for (Component k : in.getComponents()) {
            if (type.isInstance(k)) out.add(type.cast(k));
            if (k instanceof Container c) out.addAll(all(c, type));
        }
        return out;
    }
}
