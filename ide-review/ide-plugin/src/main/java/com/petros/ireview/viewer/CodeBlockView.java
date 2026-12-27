package com.petros.ireview.viewer;

import com.intellij.icons.AllIcons;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;

import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.function.Consumer;

/**
 * A code block of an answer: the text in the IDE's colours and editor font, never wrapped (a long line scrolls sideways),
 * added and removed lines of a {@code diff} fence on their changed-line grounds, and a copy button in its corner.
 */
final class CodeBlockView extends JPanel {

    private final String text;
    private final Palette palette;
    private final BarButton copy;
    private final JBScrollPane scroll;
    private Timer back;

    CodeBlockView(MessageParts.CodeBlock block, Palette p, CodeColours colours, Consumer<String> copier) {
        super(null);
        this.text = block.text();
        this.palette = p;
        setOpaque(false);
        Lines lines = new Lines(block, p, colours.colour(block.text(), block.lang()), colours.font());
        scroll = new JBScrollPane(lines, ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        scroll.setBorder(JBUI.Borders.empty());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        copy = new BarButton(AllIcons.Actions.Copy, "Copy", () -> {
            copier.accept(text);
            showCopied();
        });
        add(copy);
        add(scroll);
    }

    String text() {
        return text;
    }

    BarButton copyButton() {
        return copy;
    }

    private void showCopied() {
        copy.setIcon(AllIcons.Actions.Checked);
        if (back != null) back.stop();
        back = new Timer(1200, e -> copy.setIcon(AllIcons.Actions.Copy));
        back.setRepeats(false);
        back.start();
    }

    @Override public void removeNotify() {
        if (back != null) back.stop();
        super.removeNotify();
    }

    @Override public Dimension getPreferredSize() {
        Dimension view = scroll.getViewport().getView().getPreferredSize();
        int bar = view.width > getWidth() - 2 && getWidth() > 0 ? scroll.getHorizontalScrollBar().getPreferredSize().height : 0;
        return new Dimension(view.width + 2, view.height + bar + 2);
    }

    @Override public void doLayout() {
        int w = getWidth(), h = getHeight(), s = JBUI.scale(28), m = JBUI.scale(5);
        scroll.setBounds(1, 1, w - 2, h - 2);
        copy.setBounds(w - s - m, m, s, s);
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arc = JBUI.scale(8);
            g.setColor(palette.ground());
            g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g.setColor(palette.line());
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
        } finally {
            g.dispose();
        }
    }

    @Override protected void paintChildren(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        try {
            int arc = JBUI.scale(8);
            g.clip(new java.awt.geom.RoundRectangle2D.Float(1, 1, getWidth() - 2, getHeight() - 2, arc, arc));
            super.paintChildren(g);
        } finally {
            g.dispose();
        }
    }

    /** The lines themselves, painted run by run. */
    private static final class Lines extends JComponent {
        private final String[] lines;
        private final List<String> marks;
        private final Palette p;
        private final List<CodeColours.Run> runs;
        private final Font font;
        private final int[] starts;

        Lines(MessageParts.CodeBlock block, Palette p, List<CodeColours.Run> runs, Font font) {
            this.lines = block.text().split("\n", -1);
            this.marks = block.marks();
            this.p = p;
            this.runs = runs;
            this.font = font;
            starts = new int[lines.length];
            for (int i = 1; i < lines.length; i++) starts[i] = starts[i - 1] + lines[i - 1].length() + 1;
            setOpaque(false);
        }

        private int lineHeight() {
            return (int) Math.ceil(getFontMetrics(font).getHeight() * 1.2);
        }

        private int pad() {
            return JBUI.scale(14);
        }

        @Override public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(font);
            int w = 0;
            for (String l : lines) w = Math.max(w, fm.stringWidth(l.replace("\t", "    ")));
            return new Dimension(w + 2 * pad() + JBUI.scale(30), lines.length * lineHeight() + 2 * JBUI.scale(10));
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                com.intellij.util.ui.GraphicsUtil.setupAntialiasing(g);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
                int lh = lineHeight(), top = JBUI.scale(10);
                for (int i = 0; i < lines.length; i++) {
                    String mark = i < marks.size() ? marks.get(i) : "";
                    Color ground = "add".equals(mark) ? p.add() : "del".equals(mark) ? p.del() : p.ground();
                    int y = top + i * lh;
                    if (ground != p.ground()) {
                        g.setColor(ground);
                        g.fillRect(0, y, Math.max(getWidth(), getParent().getWidth()), lh);
                    }
                    paintLine(g, i, y, lh, ground);
                }
            } finally {
                g.dispose();
            }
        }

        private void paintLine(Graphics2D g, int i, int y, int lh, Color ground) {
            String line = lines[i];
            int start = starts[i], end = start + line.length();
            FontMetrics fm = g.getFontMetrics(font);
            int base = y + (lh - fm.getHeight()) / 2 + fm.getAscent();
            int x = pad(), at = start;
            for (CodeColours.Run r : runs) {
                if (r.end() <= at || r.start() >= end) continue;
                if (r.start() > at) x = draw(g, line.substring(at - start, r.start() - start), x, base, p.ink(), Font.PLAIN, ground);
                int from = Math.max(at, r.start()), to = Math.min(end, r.end());
                x = draw(g, line.substring(from - start, to - start), x, base, r.colour() == null ? p.ink() : r.colour(), r.style(), ground);
                at = to;
            }
            if (at < end) draw(g, line.substring(at - start), x, base, p.ink(), Font.PLAIN, ground);
        }

        private int draw(Graphics2D g, String s, int x, int base, Color colour, int style, Color ground) {
            s = s.replace("\t", "    ");
            Font f = style == Font.PLAIN ? font : font.deriveFont(style);
            g.setFont(f);
            g.setColor(p.on(colour, ground));
            g.drawString(s, x, base);
            return x + g.getFontMetrics(f).stringWidth(s);
        }
    }
}
