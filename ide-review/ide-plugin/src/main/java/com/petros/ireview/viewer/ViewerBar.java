package com.petros.ireview.viewer;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.keymap.KeymapUtil;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The viewer's one thin row: files, previous and next file, the place (7/81), the file's name and folder, its counts,
 * then the source (Live, or the pull request's number), previous and next change, the place (1/5), text size and line
 * numbers, seen and full screen. It is at most {@link #HEIGHT} px high; when it is narrow the folder is cut first.
 */
public final class ViewerBar extends JPanel {

    public static final int HEIGHT = 28;

    /** The bar's buttons. {@code action} is the action whose key the tooltip shows; {@code key} is the key when no action is bound. */
    public enum Control {
        FILES("Files", "com.petros.ireview.viewer.Files", "meta 0"),
        PREVIOUS_FILE("Previous file", "com.petros.ireview.viewer.PreviousFile", null),
        NEXT_FILE("Next file", "com.petros.ireview.viewer.NextFile", null),
        PREVIOUS_CHANGE("Previous change", "PreviousDiff", "meta alt UP"),
        NEXT_CHANGE("Next change", "NextDiff", "meta alt DOWN"),
        LOOK("Text size and line numbers", null, null),
        SEEN("Seen, next file", "com.petros.ireview.viewer.Seen", null),
        FULL("Full screen", "HideAllWindows", "shift meta F12"),
        BIGGER("Bigger", "EditorIncreaseFontSize", "meta EQUALS"),
        SMALLER("Smaller", "EditorDecreaseFontSize", "meta MINUS");

        public final String title;
        public final String action;
        public final String key;

        Control(String title, String action, String key) {
            this.title = title;
            this.action = action;
            this.key = key;
        }
    }

    /** Where the right side comes from: a live checkout, a pull request (with its address) or a revision. */
    public record Source(String label, String url, boolean live, boolean alive) {
        public static Source live(boolean alive) { return new Source("Live", null, true, alive); }
        public static Source pullRequest(int number, String url) { return new Source("#" + number, url, false, true); }
    }

    /** What the bar asks of the viewer. */
    public interface Handler {
        void run(Control control);
        void numbers(boolean on);
        /** The sources the viewer can show; with more than one, the source opens a list of them. */
        default List<Source> sources() { return List.of(); }
        default void pick(Source source) {}
        default void openLink(String url) { com.intellij.ide.BrowserUtil.browse(url); }
        /** The key of a control, as the keymap has it; "" when it has none. */
        default String key(Control c) { return keyOf(c); }
    }

    private final Handler handler;
    private final Supplier<Palette> palette;
    private final Map<Control, BarButton> buttons = new EnumMap<>(Control.class);
    private final JLabel place = count();
    private final JLabel spot = count();
    private final JLabel counts = new JLabel();
    private final Name name = new Name();
    private final SourceLabel source = new SourceLabel();
    private final List<Component> left = new ArrayList<>();
    private final List<Component> right = new ArrayList<>();
    private int size = 12;
    private boolean numbers = true;

    public ViewerBar(Handler handler, Supplier<Palette> palette) {
        super(null);
        this.handler = handler;
        this.palette = palette;
        for (Control c : Control.values()) {
            if (c == Control.BIGGER || c == Control.SMALLER) continue;
            buttons.put(c, new BarButton(iconOf(c), tooltip(c), () -> press(c)));
        }
        left.addAll(List.of(buttons.get(Control.FILES), buttons.get(Control.PREVIOUS_FILE), place, buttons.get(Control.NEXT_FILE), name, counts));
        right.addAll(List.of(source, buttons.get(Control.PREVIOUS_CHANGE), spot, buttons.get(Control.NEXT_CHANGE),
            buttons.get(Control.LOOK), buttons.get(Control.SEEN), buttons.get(Control.FULL)));
        left.forEach(this::add);
        right.forEach(this::add);
        name.setToolTipText(tooltip(Control.FILES));
        name.addMouseListener(new MouseAdapter() {
            @Override public void mouseReleased(MouseEvent e) { if (SwingUtilities.isLeftMouseButton(e)) handler.run(Control.FILES); }
        });
        setLayout(new Row());
        restyle();
        setFile("", "", -1, 0, 0, 0);
        setChange(-1, 0);
        setSource(null);
    }

    /** The file on screen: its name and folder, its place among {@code total} files, and its counted lines. */
    public void setFile(String fileName, String folder, int index, int total, int added, int removed) {
        name.set(fileName, folder);
        place.setText(total > 0 ? (index + 1) + "/" + total : "");
        steady(place, total);
        buttons.get(Control.PREVIOUS_FILE).setEnabled(index > 0);
        buttons.get(Control.NEXT_FILE).setEnabled(index >= 0 && index + 1 < total);
        Palette p = palette.get();
        counts.setText(total > 0 ? "<html><span style='color:" + hex(p.plus()) + "'>+" + added + "</span>&nbsp;<span style='color:" + hex(p.minus()) + "'>−" + removed + "</span></html>" : "");
        revalidate();
        repaint();
    }

    /** The change in view, {@code -1} before the first, of {@code total}. */
    public void setChange(int index, int total) {
        spot.setText(total > 0 ? (index + 1) + "/" + total : "0/0");
        steady(spot, total);
        buttons.get(Control.PREVIOUS_CHANGE).setEnabled(total > 0);
        buttons.get(Control.NEXT_CHANGE).setEnabled(total > 0);
        revalidate();
    }

    public void setSource(Source s) {
        source.set(s);
        revalidate();
        repaint();
    }

    public void setSeen(boolean seen) {
        buttons.get(Control.SEEN).setOn(seen);
    }

    public void setFull(boolean full) {
        BarButton b = buttons.get(Control.FULL);
        b.setIcon(full ? AllIcons.General.CollapseComponent : AllIcons.General.ExpandComponent);
        b.setOn(full);
    }

    public void setLook(int textSize, boolean lineNumbers) {
        size = textSize;
        numbers = lineNumbers;
    }

    public void restyle() {
        Palette p = palette.get();
        setBackground(p.lift());
        setOpaque(true);
        for (JLabel l : List.of(place, spot)) l.setForeground(p.dim());
        counts.setFont(JBUI.Fonts.smallFont());
        repaint();
    }

    @Override public void updateUI() {
        super.updateUI();
        if (source != null) restyle();
    }

    @Override public Dimension getPreferredSize() {
        return new Dimension(super.getPreferredSize().width, JBUI.scale(HEIGHT));
    }

    BarButton button(Control c) {
        return buttons.get(c);
    }

    /** The name and folder as shown now, joined by two spaces; for tests. */
    String shownName() {
        return name.shown();
    }

    String placeText() {
        return place.getText();
    }

    String changeText() {
        return spot.getText();
    }

    LookPanel lookPanel() {
        return new LookPanel(size, numbers, palette.get(), handler, this::setLook);
    }

    private void press(Control c) {
        if (c == Control.LOOK) {
            showLook();
            return;
        }
        handler.run(c);
    }

    private void showLook() {
        if (ApplicationManager.getApplication() == null) return;
        BarButton b = buttons.get(Control.LOOK);
        JBPopupFactory.getInstance().createComponentPopupBuilder(lookPanel(), null)
            .setRequestFocus(false).setCancelOnClickOutside(true).createPopup()
            .show(new RelativePoint(b, new Point(b.getWidth() - JBUI.scale(260), b.getHeight())));
    }

    private String tooltip(Control c) {
        if (c == Control.LOOK) {
            String bigger = handler.key(Control.BIGGER), smaller = handler.key(Control.SMALLER);
            return bigger.isEmpty() ? c.title : c.title + " (" + bigger + " " + smaller + ")";
        }
        String key = handler.key(c);
        return key.isEmpty() ? c.title : c.title + " (" + key + ")";
    }

    /** The key the keymap gives the control's action, else its own default, else "". */
    public static String keyOf(Control c) {
        if (c.action != null && ApplicationManager.getApplication() != null && ActionManager.getInstance().getAction(c.action) != null) {
            String bound = KeymapUtil.getFirstKeyboardShortcutText(c.action);
            if (!bound.isEmpty()) return bound;
        }
        return c.key == null ? "" : KeymapUtil.getKeystrokeText(KeyStroke.getKeyStroke(c.key));
    }

    private static Icon iconOf(Control c) {
        return switch (c) {
            case FILES -> AllIcons.Actions.ListFiles;
            case PREVIOUS_FILE -> AllIcons.Actions.Back;
            case NEXT_FILE -> AllIcons.Actions.Forward;
            case PREVIOUS_CHANGE -> AllIcons.Actions.PreviousOccurence;
            case NEXT_CHANGE -> AllIcons.Actions.NextOccurence;
            case LOOK -> AllIcons.Actions.Show;
            case SEEN -> AllIcons.Actions.Checked;
            case FULL -> AllIcons.General.ExpandComponent;
            default -> AllIcons.Actions.Forward;
        };
    }

    /** A place keeps the width of its widest text, "81/81", so the name does not move from file to file. */
    private static void steady(JLabel l, int total) {
        String widest = total + "/" + total;
        int w = l.getFontMetrics(l.getFont()).stringWidth(widest) + JBUI.scale(8);
        l.setPreferredSize(new Dimension(w, JBUI.scale(HEIGHT)));
    }

    private static JLabel count() {
        JLabel l = new JLabel("", SwingConstants.CENTER);
        l.setFont(JBUI.Fonts.smallFont());
        return l;
    }

    static String hex(Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    /** The name in bold and its folder dimmed after it. A narrow bar cuts the folder at its start, then drops it, then cuts the name. */
    private final class Name extends JComponent {
        private String file = "";
        private String folder = "";
        private String shownFile = "";
        private String shownFolder = "";

        void set(String file, String folder) {
            this.file = file == null ? "" : file;
            this.folder = folder == null ? "" : folder;
        }

        String shown() {
            fit(getWidth());
            return shownFolder.isEmpty() ? shownFile : shownFile + "  " + shownFolder;
        }

        private Font bold() {
            return JBUI.Fonts.label().asBold();
        }

        private Font plain() {
            return JBUI.Fonts.label();
        }

        private int pad() {
            return JBUI.scale(8);
        }

        @Override public Dimension getPreferredSize() {
            FontMetrics b = getFontMetrics(bold()), f = getFontMetrics(plain());
            int w = 2 * pad() + b.stringWidth(file) + (folder.isEmpty() ? 0 : pad() + f.stringWidth(folder));
            return new Dimension(w, JBUI.scale(HEIGHT));
        }

        private void fit(int width) {
            FontMetrics b = getFontMetrics(bold()), f = getFontMetrics(plain());
            int room = width - 2 * pad();
            int fileWidth = b.stringWidth(file);
            if (fileWidth >= room || folder.isEmpty()) {
                shownFile = Fit.end(file, b, room);
                shownFolder = "";
                return;
            }
            shownFile = file;
            int left = room - fileWidth - pad();
            shownFolder = left >= JBUI.scale(48) ? Fit.start(folder, f, left) : "";
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                com.intellij.util.ui.GraphicsUtil.setupAntialiasing(g);
                Palette p = palette.get();
                fit(getWidth());
                FontMetrics b = g.getFontMetrics(bold());
                int base = (getHeight() - b.getHeight()) / 2 + b.getAscent();
                g.setFont(bold());
                g.setColor(p.ink());
                g.drawString(shownFile, pad(), base);
                if (!shownFolder.isEmpty()) {
                    g.setFont(plain());
                    g.setColor(p.dim());
                    g.drawString(shownFolder, 2 * pad() + b.stringWidth(shownFile), base);
                }
            } finally {
                g.dispose();
            }
        }
    }

    /** "● Live", hollow when the follower stopped; or the pull request's number as a link. A click lists the other sources when there are some. */
    private final class SourceLabel extends JComponent {
        private Source source;

        SourceLabel() {
            addMouseListener(new MouseAdapter() {
                @Override public void mouseReleased(MouseEvent e) {
                    if (source == null || !SwingUtilities.isLeftMouseButton(e)) return;
                    List<Source> all = handler.sources();
                    if (all.size() > 1 && ApplicationManager.getApplication() != null) {
                        JBPopupFactory.getInstance().createPopupChooserBuilder(all)
                            .setRenderer(new DefaultListCellRenderer() {
                                @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                                    return super.getListCellRendererComponent(l, ((Source) v).label(), i, s, f);
                                }
                            })
                            .setItemChosenCallback(handler::pick).createPopup().showUnderneathOf(SourceLabel.this);
                    } else if (source.url() != null) {
                        handler.openLink(source.url());
                    }
                }
            });
        }

        void set(Source s) {
            source = s;
            setToolTipText(s == null ? null : s.live() ? (s.alive() ? "Live: a saved file shows here by itself" : "Not live: the follower stopped")
                : s.url() != null ? s.url() : s.label());
            setCursor(s != null && (s.url() != null || handler.sources().size() > 1) ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
        }

        @Override public Dimension getPreferredSize() {
            if (source == null) return new Dimension(0, JBUI.scale(HEIGHT));
            FontMetrics f = getFontMetrics(JBUI.Fonts.smallFont());
            int dot = source.live() ? JBUI.scale(7 + 6) : 0;
            int more = handler.sources().size() > 1 ? JBUI.scale(16) : 0;
            return new Dimension(JBUI.scale(20) + dot + f.stringWidth(source.label()) + more, JBUI.scale(HEIGHT));
        }

        @Override protected void paintComponent(Graphics g0) {
            if (source == null) return;
            Graphics2D g = (Graphics2D) g0.create();
            try {
                com.intellij.util.ui.GraphicsUtil.setupAntialiasing(g);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Palette p = palette.get();
                Font font = JBUI.Fonts.smallFont();
                FontMetrics f = g.getFontMetrics(font);
                int x = JBUI.scale(10), base = (getHeight() - f.getHeight()) / 2 + f.getAscent();
                if (source.live()) {
                    int r = JBUI.scale(7), y = (getHeight() - r) / 2;
                    g.setColor(source.alive() ? p.plus() : p.dim());
                    if (source.alive()) g.fillOval(x, y, r, r);
                    else g.drawOval(x, y, r - 1, r - 1);
                    x += r + JBUI.scale(6);
                }
                g.setFont(font);
                g.setColor(source.url() != null ? p.accent() : source.alive() ? p.ink() : p.dim());
                g.drawString(source.label(), x, base);
                x += f.stringWidth(source.label());
                if (handler.sources().size() > 1) {
                    Icon chevron = AllIcons.General.ChevronDown;
                    chevron.paintIcon(this, g, x + JBUI.scale(2), (getHeight() - chevron.getIconHeight()) / 2);
                }
            } finally {
                g.dispose();
            }
        }
    }

    /** The left group from the left edge, the right group from the right edge, and the name taking what is left, down to nothing. */
    private final class Row implements LayoutManager {
        @Override public void addLayoutComponent(String n, Component c) {}
        @Override public void removeLayoutComponent(Component c) {}

        @Override public Dimension preferredLayoutSize(Container parent) {
            int w = 0;
            for (Component c : parent.getComponents()) w += c.getPreferredSize().width;
            return new Dimension(w, JBUI.scale(HEIGHT));
        }

        @Override public Dimension minimumLayoutSize(Container parent) {
            int w = 0;
            for (Component c : parent.getComponents()) if (c != name) w += c.getPreferredSize().width;
            return new Dimension(w, JBUI.scale(HEIGHT));
        }

        @Override public void layoutContainer(Container parent) {
            int h = parent.getHeight(), fixed = 0;
            for (Component c : parent.getComponents()) if (c != name) fixed += c.getPreferredSize().width;
            int nameWidth = Math.max(0, Math.min(name.getPreferredSize().width, parent.getWidth() - fixed));
            int x = 0;
            for (Component c : left) {
                int w = c == name ? nameWidth : c.getPreferredSize().width;
                c.setBounds(x, 0, w, h);
                x += w;
            }
            int r = parent.getWidth();
            for (int i = right.size() - 1; i >= 0; i--) {
                Component c = right.get(i);
                int w = c.getPreferredSize().width;
                r -= w;
                c.setBounds(r, 0, w, h);
            }
        }
    }

    /** Text size and the line numbers switch, in the small popup under the bar. */
    static final class LookPanel extends JPanel {
        final JLabel size;
        final com.intellij.ui.components.JBCheckBox numbers;

        LookPanel(int textSize, boolean lineNumbers, Palette p, Handler handler, java.util.function.BiConsumer<Integer, Boolean> kept) {
            super(new FlowLayout(FlowLayout.CENTER, JBUI.scale(4), JBUI.scale(6)));
            setBorder(JBUI.Borders.empty(2, 8));
            setBackground(p.lift());
            size = new JLabel(String.valueOf(textSize), SwingConstants.CENTER);
            size.setPreferredSize(new Dimension(JBUI.scale(32), JBUI.scale(28)));
            size.setForeground(p.ink());
            JButton smaller = letter("A", JBUI.Fonts.label(11f), Control.SMALLER, handler);
            JButton bigger = letter("A", JBUI.Fonts.label(17f), Control.BIGGER, handler);
            smaller.addActionListener(e -> size.setText(String.valueOf(Math.max(8, Integer.parseInt(size.getText()) - 1))));
            bigger.addActionListener(e -> size.setText(String.valueOf(Math.min(28, Integer.parseInt(size.getText()) + 1))));
            numbers = new com.intellij.ui.components.JBCheckBox("Line numbers", lineNumbers);
            numbers.setOpaque(false);
            numbers.setForeground(p.ink());
            numbers.setBorder(JBUI.Borders.emptyLeft(16));
            numbers.addActionListener(e -> {
                handler.numbers(numbers.isSelected());
                kept.accept(Integer.parseInt(size.getText()), numbers.isSelected());
            });
            add(smaller);
            add(size);
            add(bigger);
            add(numbers);
        }

        private JButton letter(String text, Font font, Control c, Handler handler) {
            JButton b = new JButton(text);
            b.setFont(font);
            String key = handler.key(c);
            b.setToolTipText(key.isEmpty() ? c.title : c.title + " (" + key + ")");
            b.setMargin(JBUI.emptyInsets());
            b.addActionListener(e -> handler.run(c));
            return b;
        }
    }
}
