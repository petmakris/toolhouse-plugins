package com.petros.ireview.viewer;

import com.intellij.util.ui.JBUI;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.Supplier;

/**
 * A word and its count that switches something on or off, as the page's chips and views: in the file tree a framed chip
 * whose frame and word take the accent when it is on ("Hide tests 24"), on the bar a tab underlined when it is the one
 * shown ("All 72", "Unstaged 27").
 */
final class Chip extends JComponent {
    enum Look { FRAME, TAB }

    private final String text;
    private final Look look;
    private final Supplier<Palette> palette;
    private final Runnable run;
    private String count = "";
    private boolean on;
    private boolean hover;

    Chip(String text, String tooltip, Look look, Supplier<Palette> palette, Runnable run) {
        this.text = text;
        this.look = look;
        this.palette = palette;
        this.run = run;
        setToolTipText(tooltip);
        setFocusable(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
            @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
            @Override public void mouseReleased(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) click();
            }
        });
    }

    void click() {
        if (isEnabled()) run.run();
    }

    void set(boolean on, int count) {
        this.on = on;
        this.count = String.valueOf(count);
        revalidate();
        repaint();
    }

    boolean isOn() {
        return on;
    }

    String text() {
        return text + " " + count;
    }

    private Font font() {
        return JBUI.Fonts.label();
    }

    private Font small() {
        return JBUI.Fonts.smallFont();
    }

    private int pad() {
        return JBUI.scale(look == Look.FRAME ? 10 : 8);
    }

    @Override public Dimension getPreferredSize() {
        FontMetrics f = getFontMetrics(font()), s = getFontMetrics(small());
        int w = 2 * pad() + f.stringWidth(text) + JBUI.scale(6) + s.stringWidth(count);
        return new Dimension(w, JBUI.scale(look == Look.FRAME ? 26 : ViewerBar.HEIGHT));
    }

    @Override public Dimension getMinimumSize() {
        return getPreferredSize();
    }

    @Override public Dimension getMaximumSize() {
        return getPreferredSize();
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        try {
            com.intellij.util.ui.GraphicsUtil.setupAntialiasing(g);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Palette p = palette.get();
            int w = getWidth(), h = getHeight(), arc = JBUI.scale(4);
            if (look == Look.FRAME) {
                if (hover) {
                    g.setColor(p.line());
                    g.fillRoundRect(0, 0, w - 1, h - 1, arc, arc);
                }
                g.setColor(on ? p.accent() : p.line());
                g.drawRoundRect(0, 0, w - 1, h - 1, arc, arc);
            } else if (on) {
                g.setColor(p.accent());
                g.fillRect(0, h - JBUI.scale(2), w, JBUI.scale(2));
            }
            FontMetrics f = g.getFontMetrics(font()), s = g.getFontMetrics(small());
            int base = (h - f.getHeight()) / 2 + f.getAscent();
            g.setFont(font());
            g.setColor(look == Look.FRAME ? (on ? p.accent() : p.ink()) : (on || hover ? p.ink() : p.dim()));
            g.drawString(text, pad(), base);
            g.setFont(small());
            g.setColor(p.dim());
            g.drawString(count, pad() + f.stringWidth(text) + JBUI.scale(6), base);
        } finally {
            g.dispose();
        }
    }
}
