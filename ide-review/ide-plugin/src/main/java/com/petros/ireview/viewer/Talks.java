package com.petros.ireview.viewer;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.markup.RangeHighlighter;
import com.intellij.openapi.util.Disposer;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.JBUI;

import javax.swing.JPanel;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * The conversations of the file on screen, as the page has them: a click on a line number opens a card under the line,
 * on its side; Enter sends to the session; ✕ or Esc closes it and keeps the text; the answer arrives by itself; a
 * closed conversation stays behind its marked line number and opens again when it grows. Off while the source has no
 * session. Everything here runs on the UI thread except the requests.
 */
final class Talks implements Disposable {
    private static final Logger LOG = Logger.getInstance(Talks.class);

    interface Host {
        /** The path of the file on screen, or null. */
        String path();

        List<String> paths();

        /** A file button of an answer: the file of the diff at that index, at a line (0 for none). */
        void open(int file, int line);

        ViewerMemory.Checkout memory();

        /** The focus goes back to the code. */
        void focusCode();

        /** The Unstaged view is on: the left side is what is staged. */
        default boolean unstaged() { return false; }
    }

    private record Card(String anchor, Side side, int line, Conversation conversation, Disposable handle, List<TalkThread.Message> messages) {}

    private final DiffPanes panes;
    private final Host host;
    private final Supplier<Palette> palette;
    private final Map<String, Card> cards = new HashMap<>();
    private final List<RangeHighlighter> marks = new ArrayList<>();
    private final WebDiffSessionClient.Listener follow = new WebDiffSessionClient.Listener() {
        // The client calls on its own thread; the cards' state is the UI thread's.
        @Override public void onThreadChanged(String anchor, WebDiffSessionClient.ThreadInfo thread) { reloadLater(); }

        @Override public void onThreadDeleted(String anchor) { reloadLater(); }

        @Override public void onAttached(WebDiffSessionClient.SessionInfo info) { reloadLater(); }
    };
    private WebDiffSessionClient client;
    private String sid;
    private Map<String, TalkPlaces.Talk> talks = Map.of();
    private String asking;
    private int loading;
    private boolean disposed;

    Talks(DiffPanes panes, Host host, Supplier<Palette> palette) {
        this.panes = panes;
        this.host = host;
        this.palette = palette;
    }

    /** Comments go to this session; null turns them off. */
    void attach(WebDiffSessionClient client, String sid) {
        if (this.client != null) this.client.removeListener(follow);
        this.client = client;
        this.sid = sid;
        talks = Map.of();
        asking = null;
        if (client != null) {
            client.addListener(follow);
            reload();
        }
        place();
    }

    boolean on() {
        return client != null && sid != null;
    }

    /** The paths that have a conversation, for the tree's dot. */
    Set<String> talkedPaths() {
        Set<String> out = new HashSet<>();
        for (String a : talks.keySet()) {
            Anchors.Anchor p = Anchors.parse(a);
            if (p != null) out.add(p.path());
        }
        return out;
    }

    private void reloadLater() {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (!disposed) reload();
        }, ModalityState.any());
    }

    /** Reads every conversation of the session again. */
    void reload() {
        if (!on()) return;
        WebDiffSessionClient c = client;
        String s = sid;
        int mine = ++loading;
        CompletableFuture.supplyAsync(() -> {
            try {
                return TalkPlaces.parse(c.threads(s));
            } catch (Exception e) {
                LOG.info("diff viewer: the conversations did not load: " + e.getMessage());
                return null;
            }
        }, AppExecutorUtil.getAppExecutorService()).thenAccept(got -> ApplicationManager.getApplication().invokeLater(() -> {
            if (disposed || got == null || mine != loading || c != client) return;
            talks = got;
            if (asking != null && talks.containsKey(asking)) asking = null;
            place();
        }, ModalityState.any()));
    }

    /** A new file is on screen, or the same one again: its cards and marks are made anew. */
    void shown() {
        for (Card c : cards.values()) dispose(c);
        cards.clear();
        marks.clear();
        place();
    }

    /**
     * The file on screen got new content; a comment being written moves with its line, and so does its draft.
     */
    void moved(List<String> wasLeft, List<String> wasRight) {
        Anchors.Anchor a = Anchors.parse(asking);
        DiffModel m = panes.model();
        if (a == null || m == null || !a.path().equals(host.path())) return;
        int line = LineFollow.follows(a.side() == Side.LEFT ? wasLeft : wasRight, m.lines(a.side()), a.line());
        String next = Anchors.of(a.path(), a.side(), line, a.staged());
        if (next.equals(asking)) return;
        Map<String, String> drafts = host.memory().drafts;
        String d = drafts.remove(asking);
        if (d != null) drafts.put(next, d);
        asking = next;
    }

    /** A click on a line number: it opens the card of the line, or closes it. */
    void click(Side side, int line) {
        String path = host.path();
        DiffModel m = panes.model();
        if (!on() || path == null || m == null) return;
        String anchor = null;
        for (TalkPlaces.Place p : places(path, m)) if (p.side() == side && p.line() == line) anchor = p.anchor();
        if (anchor == null) anchor = Anchors.of(path, side, line, host.unstaged());
        if (cards.containsKey(anchor)) {
            dismiss(anchor);
            return;
        }
        if (talks.containsKey(anchor)) host.memory().shut.remove(anchor);
        else asking = anchor;
        place();
        focus(anchor);
    }

    /** The view changed: a comment not yet sent is put away, its text kept as a draft. */
    void dropAsking() {
        asking = null;
        place();
    }

    /** ✕ or Esc: the card closes; what was typed stays, and a conversation stays behind its marked number. */
    void dismiss(String anchor) {
        TalkPlaces.Talk t = talks.get(anchor);
        if (t != null) host.memory().shut.put(anchor, t.messages().size());
        if (anchor.equals(asking)) asking = null;
        place();
        host.focusCode();
    }

    /** The anchor whose card holds the focus, or null. */
    String focused() {
        for (Card c : cards.values()) if (c.conversation().isAncestorOf(java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner())) return c.anchor();
        return null;
    }

    /** The card's box takes the focus once the card is on screen: an inlay's component shows only after a layout. */
    void focus(String anchor) {
        focus(anchor, 20);
    }

    private void focus(String anchor, int tries) {
        Card c = anchor == null || disposed ? null : cards.get(anchor);
        if (c == null) return;
        SayBox box = c.conversation().box();
        if (box != null && box.area().isShowing()) {
            box.area().requestFocusInWindow();
            if (box.area().isFocusOwner() || tries <= 0) return;
        }
        if (tries > 0) AppExecutorUtil.getAppScheduledExecutorService().schedule(() -> ApplicationManager.getApplication().invokeLater(
            () -> focus(anchor, tries - 1), ModalityState.any()), 25, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    int cardCount() {
        return cards.size();
    }

    Conversation card(String anchor) {
        Card c = cards.get(anchor);
        return c == null ? null : c.conversation();
    }

    List<String> openAnchors() {
        return new ArrayList<>(cards.keySet());
    }

    // ── what stands on screen ───────────────────────────────────────────────

    private List<TalkPlaces.Place> places(String path, DiffModel m) {
        return TalkPlaces.of(path, m.lines(Side.LEFT), m.lines(Side.RIGHT), talks, host.memory().shut, asking, host.unstaged());
    }

    private void place() {
        if (disposed) return;
        String path = host.path();
        DiffModel m = panes.model();
        List<TalkPlaces.Place> now = path == null || m == null || !on() ? List.of() : places(path, m);
        Set<String> keep = new HashSet<>();
        for (TalkPlaces.Place p : now) {
            if (!p.open() || panes.editor(p.side()) == null) continue;
            Card c = cards.get(p.anchor());
            if (c != null && (c.side() != p.side() || c.line() != p.line())) {
                dispose(c);
                cards.remove(p.anchor());
                c = null;
            }
            if (c == null) cards.put(p.anchor(), make(p));
            else if (!c.messages().equals(p.messages())) {
                c.conversation().setMessages(p.messages());
                cards.put(p.anchor(), new Card(c.anchor(), c.side(), c.line(), c.conversation(), c.handle(), p.messages()));
            }
            keep.add(p.anchor());
        }
        for (String a : new ArrayList<>(cards.keySet())) {
            if (keep.contains(a)) continue;
            dispose(cards.remove(a));
        }
        for (RangeHighlighter h : marks) if (h.isValid()) h.dispose();
        marks.clear();
        for (TalkPlaces.Place p : now) {
            EditorEx ed = panes.editor(p.side());
            if (ed != null && p.line() <= ed.getDocument().getLineCount()) marks.add(SaidMark.put(ed, p.line(), Palette.mix(palette.get().accent(), palette.get().lift(), 0.45)));
        }
    }

    private Card make(TalkPlaces.Place p) {
        String anchor = p.anchor();
        Conversation conv = new Conversation(new Conversation.Host() {
            @Override public List<String> paths() { return host.paths(); }

            @Override public void open(int file, int line) { host.open(file, line); }

            @Override public CompletableFuture<?> send(String text) { return Talks.this.send(anchor, text); }

            @Override public void close() { dismiss(anchor); }

            @Override public String draft() { return host.memory().drafts.getOrDefault(anchor, ""); }

            @Override public void keep(String draft) {
                if (draft == null || draft.isBlank()) host.memory().drafts.remove(anchor);
                else host.memory().drafts.put(anchor, draft);
            }
        }, palette, new IdeCodeColours(Math.max(10, panes.fontSize() - 1)));
        conv.setMessages(p.messages());
        Holder holder = new Holder(conv, panes.editor(p.side()));
        Disposable handle = panes.addUnder(p.side(), p.line(), holder);
        Disposer.register(handle, conv);
        Disposer.register(handle, holder::stop);
        return new Card(anchor, p.side(), p.line(), conv, handle, p.messages());
    }

    private CompletableFuture<?> send(String anchor, String said) {
        Anchors.Anchor a = Anchors.parse(anchor);
        DiffModel m = panes.model();
        if (!on() || a == null || m == null || said.isBlank()) return CompletableFuture.failedFuture(new IllegalStateException("not sent"));
        List<String> lines = m.lines(a.side());
        String line = a.line() >= 1 && a.line() <= lines.size() ? lines.get(a.line() - 1) : "";
        WebDiffSessionClient c = client;
        String s = sid;
        return CompletableFuture.runAsync(() -> {
            try {
                c.say(s, anchor, Anchors.event(a, line, said), said.trim(), line);
            } catch (Exception e) {
                throw new IllegalStateException(e.getMessage(), e);
            }
        }, AppExecutorUtil.getAppExecutorService()).thenRun(() -> ApplicationManager.getApplication().invokeLater(() -> {
            host.memory().drafts.remove(anchor);
            host.memory().shut.remove(anchor);
            reload();
        }, ModalityState.any()));
    }

    private static void dispose(Card c) {
        if (c != null) Disposer.dispose(c.handle());
    }

    @Override public void dispose() {
        disposed = true;
        if (client != null) client.removeListener(follow);
        for (Card c : cards.values()) dispose(c);
        cards.clear();
        for (RangeHighlighter h : marks) if (h.isValid()) h.dispose();
        marks.clear();
    }

    /**
     * Holds a card as wide as the code in view, and as high as the card needs at that width; it follows the editor's
     * width and the card's growth.
     */
    private static final class Holder extends JPanel {
        private final Conversation conv;
        private final EditorEx editor;
        private final java.awt.event.ComponentListener resize = new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) { fit(); }
        };

        Holder(Conversation conv, EditorEx editor) {
            super(new java.awt.BorderLayout());
            this.conv = conv;
            this.editor = editor;
            setOpaque(false);
            add(conv);
            editor.getScrollPane().getViewport().addComponentListener(resize);
            conv.addContainerListener(new java.awt.event.ContainerAdapter() {
                @Override public void componentAdded(java.awt.event.ContainerEvent e) { ApplicationManager.getApplication().invokeLater(Holder.this::fit, ModalityState.any()); }
            });
        }

        void stop() {
            editor.getScrollPane().getViewport().removeComponentListener(resize);
        }

        private int width() {
            int w = editor.getScrollPane().getViewport().getWidth() - JBUI.scale(8);
            return Math.max(JBUI.scale(240), w);
        }

        @Override public Dimension getPreferredSize() {
            int w = width();
            return new Dimension(w, conv.heightFor(w));
        }

        @Override public void doLayout() {
            super.doLayout();
            Dimension want = getPreferredSize();
            if (want.height != getHeight() || want.width != getWidth()) ApplicationManager.getApplication().invokeLater(this::fit, ModalityState.any());
        }

        void fit() {
            Dimension want = getPreferredSize();
            if (want.height != getHeight() || want.width != getWidth()) {
                setSize(want);
                revalidate();
            }
        }
    }

}
