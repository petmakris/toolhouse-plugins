package com.petros.ireview.viewer;

import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/** One short answer of a {@code choices} fence: a rounded button that sends its words. */
final class ChoiceButton extends JComponent {

    private final String text;
    private final Palette p;
    private final Runnable run;
    private boolean hover;

    ChoiceButton(String text, Palette p, Runnable run) {
        this.text = text;
        this.p = p;
        this.run = run;
        setFont(JBUI.Fonts.label().asBold());
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
            @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
            @Override public void mouseReleased(MouseEvent e) { if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) click(); }
        });
    }

    String text() {
        return text;
    }

    void click() {
        run.run();
    }

    @Override public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(getFont());
        return new Dimension(fm.stringWidth(text) + JBUI.scale(30), JBUI.scale(28));
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        try {
            com.intellij.util.ui.GraphicsUtil.setupAntialiasing(g);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int h = getHeight() - 1;
            if (hover) {
                g.setColor(p.send());
                g.fillRoundRect(0, 0, getWidth() - 1, h, h, h);
            }
            g.setColor(hover ? p.send() : p.accent());
            g.drawRoundRect(0, 0, getWidth() - 1, h, h, h);
            g.setFont(getFont());
            FontMetrics fm = g.getFontMetrics();
            g.setColor(hover ? p.sendInk() : p.ink());
            g.drawString(text, (getWidth() - fm.stringWidth(text)) / 2, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
        } finally {
            g.dispose();
        }
    }
}
