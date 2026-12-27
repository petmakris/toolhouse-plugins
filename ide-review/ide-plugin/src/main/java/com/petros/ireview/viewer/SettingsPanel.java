package com.petros.ireview.viewer;

import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.ui.JBUI;

import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.function.Supplier;

/**
 * The viewer's settings, as the page's: a panel at the right over the code, beside the file tree when both are open.
 * Hide tests and Hide viewed with the number of files each is about, Unmark all viewed (Undo until the panel closes),
 * line numbers, the text size, and the keys that work in the viewer as the keymap has them now. The viewer closes it
 * on Esc and on a click outside.
 */
final class SettingsPanel extends JPanel {

    /** What the panel shows and changes. */
    interface Host {
        boolean hideTests();
        boolean hideViewed();
        /** How many files of the view are tests, and how many are viewed. */
        int tests();
        int viewed();
        void hide(boolean tests, boolean on);
        /** Unmark all viewed was pressed and Undo puts the marks back. */
        boolean undoable();
        boolean anyViewed();
        /** Takes every viewed mark off, or puts them back after it. */
        void unmarkAll();
        boolean numbers();
        void numbers(boolean on);
        int size();
        void bigger(int by);
        /** What a key does and the key, as the keymap has it now; a row only for a key that is bound. */
        List<String[]> keys();
    }

    private final Host host;
    private final Supplier<Palette> palette;
    private final JBCheckBox tests = new JBCheckBox("Hide tests");
    private final JBCheckBox viewed = new JBCheckBox("Hide viewed");
    private final JLabel testCount = count();
    private final JLabel viewedCount = count();
    private final JButton unmark = new JButton("Unmark all viewed");
    private final JBCheckBox numbers = new JBCheckBox("Line numbers");
    private final JLabel size = new JLabel("", SwingConstants.CENTER);
    private final JPanel keys = new JPanel();
    private final JPanel column = new JPanel();

    SettingsPanel(Host host, Supplier<Palette> palette) {
        super(new BorderLayout());
        this.host = host;
        this.palette = palette;
        tests.addActionListener(e -> host.hide(true, tests.isSelected()));
        viewed.addActionListener(e -> host.hide(false, viewed.isSelected()));
        unmark.addActionListener(e -> host.unmarkAll());
        numbers.addActionListener(e -> host.numbers(numbers.isSelected()));
        JButton smaller = letter("A", 11f, "Smaller", -1), bigger = letter("A", 17f, "Bigger", 1);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        column.add(section(row(tests, testCount), row(viewed, viewedCount), row(unmark, null)));
        JPanel sizes = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        sizes.setOpaque(false);
        size.setPreferredSize(new Dimension(JBUI.scale(28), JBUI.scale(24)));
        sizes.add(smaller);
        sizes.add(size);
        sizes.add(bigger);
        column.add(section(row(numbers, null), row(new JLabel("Text size"), sizes)));
        keys.setLayout(new BoxLayout(keys, BoxLayout.Y_AXIS));
        keys.setOpaque(false);
        column.add(section(keys));
        column.add(Box.createVerticalGlue());
        JBScrollPane scroll = new JBScrollPane(column);
        scroll.setBorder(JBUI.Borders.empty());
        scroll.setOverlappingScrollBar(true);
        add(scroll, BorderLayout.CENTER);
        refresh();
    }

    /** The panel's width over code that is {@code available} wide, at most 400 and never all of it. */
    static int widthFor(int available) {
        return Math.min(JBUI.scale(400), (int) (available * 0.95));
    }

    /** The switches, counts and keys again, from the host. */
    void refresh() {
        tests.setSelected(host.hideTests());
        viewed.setSelected(host.hideViewed());
        testCount.setText(String.valueOf(host.tests()));
        viewedCount.setText(String.valueOf(host.viewed()));
        unmark.setText(host.undoable() ? "Undo" : "Unmark all viewed");
        unmark.setEnabled(host.undoable() || host.anyViewed());
        numbers.setSelected(host.numbers());
        size.setText(String.valueOf(host.size()));
        keys.removeAll();
        for (String[] k : host.keys()) keys.add(row(new JLabel(k[0]), new JLabel(k[1])));
        restyle();
        revalidate();
        repaint();
    }

    void restyle() {
        Palette p = palette.get();
        setBackground(p.lift());
        column.setBackground(p.lift());
        setBorder(JBUI.Borders.customLine(p.line(), 0, 1, 0, 0));
        for (JLabel l : List.of(testCount, viewedCount)) l.setForeground(p.dim());
        size.setForeground(p.ink());
        for (JBCheckBox b : List.of(tests, viewed, numbers)) b.setForeground(p.ink());
        // Each key row: what it does, then its key, dimmer.
        for (Component r : keys.getComponents()) {
            if (!(r instanceof Container c)) continue;
            for (Component part : c.getComponents()) {
                if (part instanceof JLabel l) l.setForeground(((BorderLayout) c.getLayout()).getConstraints(l) == BorderLayout.WEST ? p.ink() : p.dim());
            }
        }
    }

    /** The first control takes the focus, so Esc reaches the panel. */
    void focusFirst() {
        tests.requestFocusInWindow();
    }

    private JPanel section(JComponent... rows) {
        JPanel s = new JPanel();
        s.setLayout(new BoxLayout(s, BoxLayout.Y_AXIS));
        s.setOpaque(false);
        s.setBorder(JBUI.Borders.empty(8, 12));
        for (JComponent r : rows) s.add(r);
        s.setAlignmentX(LEFT_ALIGNMENT);
        return s;
    }

    private JPanel row(JComponent left, JComponent right) {
        JPanel r = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        r.setOpaque(false);
        r.setBorder(JBUI.Borders.empty(2, 0));
        left.setOpaque(false);
        r.add(left, BorderLayout.WEST);
        if (right != null) r.add(right, BorderLayout.EAST);
        r.setAlignmentX(LEFT_ALIGNMENT);
        r.setMaximumSize(new Dimension(Integer.MAX_VALUE, Math.max(left.getPreferredSize().height, right == null ? 0 : right.getPreferredSize().height) + JBUI.scale(4)));
        return r;
    }

    private JButton letter(String text, float points, String title, int by) {
        JButton b = new JButton(text);
        b.setFont(JBUI.Fonts.label(points));
        b.setToolTipText(title);
        b.setMargin(JBUI.emptyInsets());
        b.setPreferredSize(new Dimension(JBUI.scale(44), JBUI.scale(28)));
        b.addActionListener(e -> host.bigger(by));
        return b;
    }

    private static JLabel count() {
        JLabel l = new JLabel();
        l.setFont(JBUI.Fonts.smallFont());
        return l;
    }
}
