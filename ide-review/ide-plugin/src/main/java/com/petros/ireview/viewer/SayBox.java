package com.petros.ireview.viewer;

import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.JBUI;

import javax.swing.*;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.Consumer;

/**
 * The box to write in: Enter sends, Shift+Enter is a new line, Esc closes. What is typed is kept as a draft on every
 * change, so closing loses nothing. A failed send turns the border red and keeps the words.
 */
final class SayBox extends JPanel {

    private final JBTextArea text = new JBTextArea();
    private final Send send = new Send();
    private final Palette p;
    private boolean failed;
    private boolean busy;

    SayBox(String draft, String placeholder, Palette p, Font font, Consumer<String> keep, Consumer<String> say, Runnable close) {
        super(null);
        this.p = p;
        setOpaque(false);
        text.setText(draft);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setOpaque(false);
        text.setFont(font);
        text.setForeground(p.ink());
        text.setCaretColor(p.ink());
        text.setBorder(JBUI.Borders.empty(5, 8));
        text.getEmptyText().setText(placeholder);
        text.getAccessibleContext().setAccessibleName("Comment");
        text.getDocument().addDocumentListener(new com.intellij.ui.DocumentAdapter() {
            @Override protected void textChanged(javax.swing.event.DocumentEvent e) {
                keep.accept(text.getText());
                send.repaint();
                revalidate();
            }
        });
        InputMap keys = text.getInputMap(JComponent.WHEN_FOCUSED);
        keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "say");
        keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.SHIFT_DOWN_MASK), "newline");
        keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "close");
        text.getActionMap().put("say", action(() -> submit(say)));
        text.getActionMap().put("newline", action(() -> text.replaceSelection("\n")));
        text.getActionMap().put("close", action(close));
        text.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) { repaint(); }
            @Override public void focusLost(FocusEvent e) { repaint(); }
        });
        send.setToolTipText("Send (Enter)");
        send.addMouseListener(new MouseAdapter() {
            @Override public void mouseReleased(MouseEvent e) { if (SwingUtilities.isLeftMouseButton(e)) submit(say); }
        });
        add(text);
        add(send);
    }

    JBTextArea area() {
        return text;
    }

    void submit(Consumer<String> say) {
        String said = text.getText().strip();
        if (said.isEmpty() || busy) return;
        busy = true;
        failed = false;
        repaint();
        say.accept(said);
    }

    /** The words reached the session: the box empties. */
    void sent() {
        busy = false;
        text.setText("");
    }

    /** The words did not reach the session: the box keeps them and says so with its border. */
    void failed() {
        busy = false;
        failed = true;
        repaint();
    }

    boolean hasFailed() {
        return failed;
    }

    @Override public Dimension getPreferredSize() {
        int w = Math.max(getWidth(), JBUI.scale(200));
        int s = JBUI.scale(30), pad = JBUI.scale(4);
        text.setSize(w - s - 3 * pad, Short.MAX_VALUE);
        int h = Math.min(JBUI.scale(240), Math.max(s, text.getPreferredSize().height));
        return new Dimension(w, h + 2 * pad);
    }

    @Override public void doLayout() {
        int s = JBUI.scale(30), pad = JBUI.scale(4);
        text.setBounds(pad, pad, getWidth() - s - 3 * pad, getHeight() - 2 * pad);
        send.setBounds(getWidth() - s - pad, getHeight() - s - pad, s, s);
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arc = JBUI.scale(10);
            g.setColor(p.ground());
            g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g.setColor(failed ? p.minus() : text.hasFocus() ? p.accent() : p.line());
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
        } finally {
            g.dispose();
        }
    }

    private static Action action(Runnable r) {
        return new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { r.run(); }
        };
    }

    /** The send button: an arrow up on the send colour, hollow while there is nothing to send. */
    private final class Send extends JComponent {
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                boolean ready = !text.getText().isBlank() && !busy;
                int w = getWidth(), h = getHeight(), arc = JBUI.scale(7);
                if (ready) {
                    g.setColor(p.send());
                    g.fillRoundRect(0, 0, w, h, arc, arc);
                }
                g.setColor(ready ? p.sendInk() : p.dim());
                g.setStroke(new BasicStroke(JBUI.scale(1.5f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                int cx = w / 2, top = h / 2 - JBUI.scale(5), bottom = h / 2 + JBUI.scale(5), arm = JBUI.scale(4);
                g.drawLine(cx, top, cx, bottom);
                g.drawLine(cx - arm, top + arm, cx, top);
                g.drawLine(cx + arm, top + arm, cx, top);
            } finally {
                g.dispose();
            }
        }
    }
}
