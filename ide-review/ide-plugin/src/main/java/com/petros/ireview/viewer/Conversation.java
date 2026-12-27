package com.petros.ireview.viewer;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.WrapLayout;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * One conversation of a line, as a card: the reader's words in bubbles at the right, each answer as a page of text
 * (lists, tables, links, code in the IDE's colours with a copy button, {@code diff} fences, names of the diff's files as
 * buttons, choices that send), three beating dots while an answer is awaited, and the box to write in with its draft.
 * It knows nothing of the panes: the viewer gives it a {@link Host} and the thread's messages, and asks
 * {@link #heightFor} to size it.
 */
public final class Conversation extends JPanel implements Disposable {

    /** What the conversation asks of the viewer. */
    public interface Host {
        /** The diff's files, so a name in an answer becomes a button. */
        List<String> paths();
        /** A file button: open the file at the line, 0 for none. */
        void open(int file, int line);
        /** Send the reader's words; the future ends when the session has them. The viewer then gives the new messages. */
        CompletableFuture<?> send(String text);
        /** ✕ or Esc: close the card. The draft stays. */
        void close();
        String draft();
        void keep(String draft);
        default void copy(String text) {
            if (ApplicationManager.getApplication() != null) CopyPasteManager.getInstance().setContents(new StringSelection(text));
            else Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
        }
        default void browse(String url) { com.intellij.ide.BrowserUtil.browse(url); }
    }

    private final Host host;
    private final Supplier<Palette> palette;
    private final CodeColours colours;
    private final JPanel flow = new JPanel(new Column());
    private final BarButton drop;
    private List<TalkThread.Message> messages = List.of();
    private SayBox say;
    private final List<JEditorPane> panes = new ArrayList<>();

    public Conversation(Host host, Supplier<Palette> palette, CodeColours colours) {
        super(null);
        this.host = host;
        this.palette = palette;
        this.colours = colours;
        setOpaque(false);
        flow.setOpaque(false);
        drop = new BarButton(AllIcons.Actions.Close, "Close (Esc)", host::close);
        add(drop);
        add(flow);
        rebuild();
    }

    /** The thread's messages, oldest first. The box and what is typed in it stay. */
    public void setMessages(List<TalkThread.Message> messages) {
        this.messages = List.copyOf(messages);
        rebuild();
    }

    /** The height the card needs at {@code width}, for the space the viewer opens under the line. */
    public int heightFor(int width) {
        setSize(width, Short.MAX_VALUE);
        doLayout();
        Insets in = pads();
        return in.top + columnHeight(flow, width - in.left - in.right) + in.bottom;
    }

    public void focusBox() {
        say.area().requestFocusInWindow();
    }

    @Override public Dimension getPreferredSize() {
        int w = getWidth() > 0 ? getWidth() : JBUI.scale(560);
        return new Dimension(w, heightFor(w));
    }

    @Override public void dispose() {
        disposePanes();
    }

    SayBox box() {
        return say;
    }

    JPanel flow() {
        return flow;
    }

    private void disposePanes() {
        for (JEditorPane p : panes) if (p instanceof Disposable d) Disposer.dispose(d);
        panes.clear();
    }

    private void rebuild() {
        Palette p = palette.get();
        String typed = say == null ? host.draft() : say.area().getText();
        boolean hadFocus = say != null && say.area().hasFocus();
        disposePanes();
        flow.removeAll();
        Font text = JBUI.Fonts.label(14f);
        for (int i = 0; i < messages.size(); i++) {
            TalkThread.Message m = messages.get(i);
            boolean last = i == messages.size() - 1;
            JComponent shown = m.agent() ? answer(m, last, p, text) : bubble(m, p, text);
            if (m.ts() > 0) shown.setToolTipText(new SimpleDateFormat("HH:mm").format(new Date((long) (m.ts() * 1000))));
            flow.add(shown);
        }
        if (TalkThread.waiting(messages)) flow.add(new WaitingDots(p.accent()));
        say = new SayBox(typed, messages.isEmpty() ? "Comment" : "Reply", p, text, host::keep, this::send, host::close);
        flow.add(say);
        revalidate();
        repaint();
        if (hadFocus) focusBox();
    }

    /** The answer's event usually rebuilds the cards before the send returns: the box then told is the one on screen. */
    private void send(String said) {
        host.send(said).whenComplete((ok, error) -> SwingUtilities.invokeLater(() -> {
            if (say == null) return;
            if (error != null) say.failed();
            else say.sent();
        }));
    }

    private JComponent bubble(TalkThread.Message m, Palette p, Font text) {
        JEditorPane pane = pane(MessageParts.plainHtml(m.text()), p, text);
        return new Bubble(pane, Palette.mix(p.accent(), p.lift(), 0.24));
    }

    private JComponent answer(TalkThread.Message m, boolean last, Palette p, Font text) {
        JPanel page = new JPanel(new Column(JBUI.scale(6)));
        page.setOpaque(false);
        for (MessageParts.Part part : MessageParts.parts(m.text(), host.paths(), last)) {
            switch (part) {
                case MessageParts.Prose prose -> page.add(pane(prose.html(), p, text));
                case MessageParts.CodeBlock code -> page.add(new CodeBlockView(code, p, colours, host::copy));
                case MessageParts.Choices choices -> {
                    JPanel row = new JPanel(new WrapLayout(FlowLayout.LEFT, JBUI.scale(8), JBUI.scale(4)));
                    row.setOpaque(false);
                    for (String c : choices.options()) row.add(new ChoiceButton(c, p, () -> send(c)));
                    page.add(row);
                }
            }
        }
        return page;
    }

    private JEditorPane pane(String html, Palette p, Font text) {
        JEditorPane pane = ProsePane.create(html, p, text, colours.font(), this::follow);
        panes.add(pane);
        return pane;
    }

    private void follow(String href) {
        if (href.startsWith(MessageParts.FILE_LINK)) {
            // "file:<index of the file>:<line>", a link MessageParts makes; not an anchor.
            String rest = href.substring(MessageParts.FILE_LINK.length());
            int colon = rest.indexOf(':');
            host.open(Integer.parseInt(colon < 0 ? rest : rest.substring(0, colon)), colon < 0 ? 0 : Integer.parseInt(rest.substring(colon + 1)));
        } else if (href.matches("(?i)^(https?|mailto):.*")) {
            host.browse(href);
        }
    }

    private Insets pads() {
        return JBUI.insets(12, 16, 12, 6 + 28 + 4);
    }

    @Override public void doLayout() {
        Insets in = pads();
        int w = getWidth() - in.left - in.right;
        flow.setBounds(in.left, in.top, w, columnHeight(flow, w));
        int s = JBUI.scale(28);
        drop.setBounds(getWidth() - s - JBUI.scale(6), JBUI.scale(8), s, s);
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        try {
            Palette p = palette.get();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arc = JBUI.scale(10);
            g.setColor(p.lift());
            g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g.setColor(p.line());
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
        } finally {
            g.dispose();
        }
    }

    /** The height of a child at a width: an HTML or text pane wraps to it. */
    static int heightOf(Component c, int width) {
        if (c instanceof JPanel panel && panel.getLayout() instanceof Column) return columnHeight(panel, width);
        if (c instanceof JPanel panel && panel.getLayout() instanceof WrapLayout) {
            panel.setSize(width, Short.MAX_VALUE);
            return panel.getLayout().preferredLayoutSize(panel).height;
        }
        c.setSize(width, Short.MAX_VALUE);
        if (c instanceof Bubble b) return b.heightFor(width);
        return c.getPreferredSize().height;
    }

    static int columnHeight(JPanel panel, int width) {
        Column col = (Column) panel.getLayout();
        int h = 0;
        Component[] kids = panel.getComponents();
        for (int i = 0; i < kids.length; i++) h += heightOf(kids[i], width) + (i > 0 ? col.gap : 0);
        return h;
    }

    /** Children one under the other at the full width, a bubble at the right; {@code gap} between them. */
    static final class Column implements LayoutManager {
        final int gap;

        Column() { this(JBUI.scale(14)); }

        Column(int gap) { this.gap = gap; }

        @Override public void addLayoutComponent(String name, Component comp) {}
        @Override public void removeLayoutComponent(Component comp) {}

        @Override public Dimension preferredLayoutSize(Container parent) {
            int w = parent.getWidth() > 0 ? parent.getWidth() : JBUI.scale(500);
            return new Dimension(w, columnHeight((JPanel) parent, w));
        }

        @Override public Dimension minimumLayoutSize(Container parent) {
            return preferredLayoutSize(parent);
        }

        @Override public void layoutContainer(Container parent) {
            int w = parent.getWidth(), y = 0;
            for (Component c : parent.getComponents()) {
                int h = heightOf(c, w);
                if (c instanceof Bubble b) {
                    int bw = b.widthFor(w);
                    c.setBounds(w - bw, y, bw, h);
                } else if (c instanceof WaitingDots) {
                    c.setBounds(0, y, c.getPreferredSize().width, h);
                } else {
                    c.setBounds(0, y, w, h);
                }
                y += h + gap;
            }
        }
    }

    /** The reader's words, in a rounded bubble at most 85% as wide as the card. */
    static final class Bubble extends JPanel {
        private final JEditorPane pane;
        private final Color ground;

        Bubble(JEditorPane pane, Color ground) {
            super(null);
            this.pane = pane;
            this.ground = ground;
            setOpaque(false);
            add(pane);
        }

        private Insets pads() {
            return JBUI.insets(7, 13);
        }

        int widthFor(int width) {
            Insets in = pads();
            pane.setSize(Short.MAX_VALUE, Short.MAX_VALUE);
            int natural = pane.getPreferredSize().width + in.left + in.right + 2;
            return Math.min(natural, (int) (width * 0.85));
        }

        int heightFor(int width) {
            Insets in = pads();
            int w = widthFor(width) - in.left - in.right;
            pane.setSize(w, Short.MAX_VALUE);
            return pane.getPreferredSize().height + in.top + in.bottom;
        }

        @Override public void doLayout() {
            Insets in = pads();
            pane.setBounds(in.left, in.top, getWidth() - in.left - in.right, getHeight() - in.top - in.bottom);
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int r = JBUI.scale(14), small = JBUI.scale(4), w = getWidth(), h = getHeight();
                g.setColor(ground);
                g.fillRoundRect(0, 0, w, h, 2 * r, 2 * r);
                g.fillRoundRect(w - 2 * r, h - 2 * r, 2 * r, 2 * r, 2 * small, 2 * small);
            } finally {
                g.dispose();
            }
        }
    }
}
