package com.petros.ireview.viewer;

import com.intellij.icons.AllIcons;
import com.intellij.psi.codeStyle.MinusculeMatcher;
import com.intellij.psi.codeStyle.NameUtil;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * The changed files as a tree of modules, folders and files, in a panel the viewer lays over its code: it takes no room
 * of its own. Arrows move and open or close folders, Enter opens, Esc closes, typing filters. Folders closed by the reader
 * stay closed, through {@link Memory}. The tick before a file's name marks it as viewed or takes the mark off; it shows
 * on a viewed file and under the mouse. Above the tree stands what the viewer puts there ({@link #setTop}). Next and previous file follow the tree's order ({@link #order()}).
 */
public final class FileTree<T extends FileTree.Item> extends JPanel {

    /** A changed file as the tree needs it. {@code status} is git's letter: A, M, D, R or T. */
    public interface Item {
        String path();
        String status();
        int added();
        int removed();
        /** Only imports changed: the file is dimmed and next file passes over it. */
        boolean quiet();
        /** The kind of a Java type (class, interface, record, enum, annotation), or "". */
        default String kind() { return ""; }
    }

    /** What the tree asks of the viewer it stands in. */
    public interface Host<T> {
        boolean seen(T file);
        /** A conversation was held on a line of the file. */
        boolean talked(T file);
        /** The reader picked the file; the viewer opens it and closes the tree. */
        void open(T file);
        /** Esc: the viewer closes the tree and gives the focus back to the code. */
        void dismiss();
        /** A click on the tick of a file: viewed, or not any more. */
        default void toggleSeen(T file) {}
    }

    /** Where the closed folders are kept. */
    public interface Memory {
        Set<String> closed();
        void keep(Set<String> closed);

        static Memory inMemory() {
            Set<String> kept = new HashSet<>();
            return new Memory() {
                @Override public Set<String> closed() { return Set.copyOf(kept); }
                @Override public void keep(Set<String> closed) { kept.clear(); kept.addAll(closed); }
            };
        }
    }

    /** One line of the tree: a folder or a file, at its depth. */
    public record Row<T>(int depth, FileGroups.Node<T> dir, FileGroups.Leaf<T> leaf) {
        public String name() { return dir != null ? dir.name() : leaf.name(); }
    }

    private static final int STEP = 18;

    private final String root;
    private final Host<T> host;
    private final Memory memory;
    private final Supplier<Palette> palette;
    private final BiFunction<String, String, Icon> icons;
    private final DefaultListModel<Row<T>> model = new DefaultListModel<>();
    private final JBList<Row<T>> list;
    private final JLabel filterLabel = new JLabel();
    private final JBScrollPane scroll;
    private List<FileGroups.Node<T>> nodes = List.of();
    private List<T> order = List.of();
    private final Set<String> closed = new HashSet<>();
    private final JPanel north = new JPanel(new BorderLayout());
    private T current;
    private int hovered = -1;
    private String filter = "";
    private MinusculeMatcher matcher;

    public FileTree(String root, Host<T> host, Memory memory, Supplier<Palette> palette, BiFunction<String, String, Icon> icons) {
        super(new BorderLayout());
        this.root = root;
        this.host = host;
        this.memory = memory;
        this.palette = palette;
        this.icons = icons;
        closed.addAll(memory.closed());
        list = new JBList<>(model) {
            // Typing filters the tree; the list's own jump to a first letter would fight it.
            @Override public int getNextMatch(String prefix, int startIndex, javax.swing.text.Position.Bias bias) { return -1; }

            @Override public String getToolTipText(MouseEvent e) {
                int i = locationToIndex(e.getPoint());
                if (i < 0 || !onTick(i, e.getPoint())) return null;
                return host.seen(model.get(i).leaf().file()) ? "Not viewed" : "Viewed";
            }
        };
        javax.swing.ToolTipManager.sharedInstance().registerComponent(list);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new Renderer());
        list.setFixedCellHeight(JBUI.scale(24));
        list.getEmptyText().setText("");
        list.addKeyListener(new Keys());
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int i = list.locationToIndex(e.getPoint());
                if (i < 0 || !list.getCellBounds(i, i).contains(e.getPoint()) || !SwingUtilities.isLeftMouseButton(e)) return;
                if (onTick(i, e.getPoint())) {
                    host.toggleSeen(model.get(i).leaf().file());
                    list.repaint();
                    return;
                }
                list.setSelectedIndex(i);
                pick(model.get(i));
            }

            @Override public void mouseMoved(MouseEvent e) {
                int i = list.locationToIndex(e.getPoint());
                if (i >= 0 && !list.getCellBounds(i, i).contains(e.getPoint())) i = -1;
                if (i != hovered) {
                    hovered = i;
                    list.repaint();
                }
            }

            @Override public void mouseExited(MouseEvent e) {
                hovered = -1;
                list.repaint();
            }
        };
        list.addMouseListener(mouse);
        list.addMouseMotionListener(mouse);
        filterLabel.setIcon(AllIcons.Actions.Search);
        filterLabel.setBorder(JBUI.Borders.empty(4, 10));
        filterLabel.setVisible(false);
        scroll = new JBScrollPane(list);
        scroll.setBorder(JBUI.Borders.empty());
        scroll.setOverlappingScrollBar(true);
        scroll.setViewportBorder(JBUI.Borders.empty(4, 0, 8, 0));
        north.setOpaque(false);
        north.add(filterLabel, BorderLayout.SOUTH);
        add(north, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        restyle();
    }

    /** The tree's width over code that is {@code available} wide: as the page's, at most 640 and never all of it. */
    public static int widthFor(int available) {
        return Math.min(JBUI.scale(640), (int) (available * 0.95));
    }

    public void setFiles(List<T> files) {
        nodes = FileGroups.tree(files, Item::path, root);
        order = FileGroups.inOrder(nodes);
        if (current != null && !order.contains(current)) current = order.stream().filter(f -> f.path().equals(current.path())).findFirst().orElse(null);
        // The selected row stays selected, or the row that now stands in its place: a switch or a tick never loses it.
        int was = list.getSelectedIndex();
        Row<T> at = was >= 0 && was < model.size() ? model.get(was) : null;
        rebuild();
        if (at == null) return;
        int i = -1;
        for (int k = 0; k < model.size() && i < 0; k++) {
            Row<T> r = model.get(k);
            if (at.dir() != null ? r.dir() != null && r.dir().key().equals(at.dir().key())
                : r.leaf() != null && r.leaf().file().path().equals(at.leaf().file().path())) i = k;
        }
        if (i < 0) i = indexOfFile(current);
        if (i < 0) i = Math.min(was, model.size() - 1);
        if (i >= 0) list.setSelectedIndex(i);
    }

    /** What stands above the tree, such as the switches that hide files. */
    public void setTop(JComponent top) {
        north.add(top, BorderLayout.NORTH);
        revalidate();
    }

    /** True when the point is on the tick of the file row {@code i}. */
    private boolean onTick(int i, Point p) {
        if (i < 0 || i >= model.size() || model.get(i).leaf() == null) return false;
        Rectangle cell = list.getCellBounds(i, i);
        if (cell == null || !cell.contains(p)) return false;
        int x = JBUI.scale(8) + model.get(i).depth() * JBUI.scale(STEP);
        return p.x >= x - JBUI.scale(3) && p.x < x + JBUI.scale(18);
    }

    /** The files in the tree's order, whatever is closed or filtered. */
    public List<T> order() {
        return order;
    }

    /** The file after {@code file} in the tree's order, or null at the end. */
    public T next(T file) {
        int i = order.indexOf(file);
        return i >= 0 && i + 1 < order.size() ? order.get(i + 1) : null;
    }

    public T previous(T file) {
        int i = order.indexOf(file);
        return i > 0 ? order.get(i - 1) : null;
    }

    /** The file on screen: its folders open, it is selected and centred, and the tree takes the focus. */
    public void reveal(T file) {
        current = file;
        setFilter("");
        if (file != null) {
            boolean changed = false;
            List<String> keys = new ArrayList<>();
            around(nodes, file, keys);
            for (String key : keys) changed |= closed.remove(key);
            if (changed) memory.keep(closed);
        }
        rebuild();
        int i = indexOfFile(file);
        if (i >= 0) {
            list.setSelectedIndex(i);
            centre(i);
        } else if (!model.isEmpty()) {
            list.setSelectedIndex(0);
        }
        list.requestFocusInWindow();
    }

    /** Seen marks, conversations or the file on screen changed: draw again. */
    public void refresh(T file) {
        // The selection that stood on the file on screen moves with it to the next one.
        int sel = list.getSelectedIndex();
        boolean follows = sel < 0 || sel >= model.size() || (model.get(sel).leaf() != null && model.get(sel).leaf().file() == current);
        current = file;
        int i = indexOfFile(file);
        if (follows && i >= 0 && i != sel) list.setSelectedIndex(i);
        list.repaint();
    }

    public void restyle() {
        Palette p = palette.get();
        setBackground(p.lift());
        list.setBackground(p.lift());
        scroll.setBackground(p.lift());
        scroll.getViewport().setBackground(p.lift());
        scroll.getVerticalScrollBar().setBackground(p.lift());
        scroll.getVerticalScrollBar().setOpaque(false);
        setBorder(JBUI.Borders.customLine(p.line(), 0, 0, 0, 1));
        filterLabel.setForeground(p.ink());
        north.setBackground(p.lift());
        filterLabel.setFont(JBUI.Fonts.label());
        repaint();
    }

    @Override public void updateUI() {
        super.updateUI();
        if (scroll != null) restyle();
    }

    @Override public boolean requestFocusInWindow() {
        return list.requestFocusInWindow();
    }

    public String filter() {
        return filter;
    }

    /** The lines shown now, for tests and for the viewer's own keys. */
    public List<Row<T>> rows() {
        List<Row<T>> out = new ArrayList<>();
        for (int i = 0; i < model.size(); i++) out.add(model.get(i));
        return out;
    }

    JBList<Row<T>> listView() {
        return list;
    }

    void toggle(String key) {
        if (!closed.remove(key)) closed.add(key);
        memory.keep(closed);
        Row<T> at = list.getSelectedValue();
        rebuild();
        if (at != null) list.setSelectedIndex(indexOfKey(at.dir() != null ? at.dir().key() : null, at.leaf()));
    }

    void setFilter(String text) {
        filter = text;
        matcher = text.isEmpty() ? null : NameUtil.buildMatcher("*" + text).build();
        filterLabel.setText(text);
        filterLabel.setVisible(!text.isEmpty());
        rebuild();
        for (int i = 0; i < model.size(); i++) {
            if (model.get(i).leaf() != null) {
                list.setSelectedIndex(i);
                list.ensureIndexIsVisible(i);
                break;
            }
        }
        revalidate();
    }

    private void pick(Row<T> row) {
        if (row.dir() != null) toggle(row.dir().key());
        else host.open(row.leaf().file());
    }

    private void rebuild() {
        model.clear();
        for (FileGroups.Node<T> n : nodes) add(n, 0);
    }

    private void add(FileGroups.Node<T> n, int depth) {
        if (matcher != null && !holdsMatch(n)) return;
        model.addElement(new Row<>(depth, n, null));
        if (matcher == null && closed.contains(n.key())) return;
        for (FileGroups.Node<T> d : n.dirs()) add(d, depth + 1);
        for (FileGroups.Leaf<T> l : n.files()) {
            if (matcher == null || matcher.matches(l.name())) model.addElement(new Row<>(depth + 1, null, l));
        }
    }

    private boolean holdsMatch(FileGroups.Node<T> n) {
        for (FileGroups.Leaf<T> l : n.files()) if (matcher.matches(l.name())) return true;
        for (FileGroups.Node<T> d : n.dirs()) if (holdsMatch(d)) return true;
        return false;
    }

    /** The keys of the module and folders that hold {@code file}, outermost first; true when it was found. */
    private boolean around(List<FileGroups.Node<T>> in, T file, List<String> path) {
        for (FileGroups.Node<T> n : in) {
            path.add(n.key());
            if (n.files().stream().anyMatch(l -> l.file() == file) || around(n.dirs(), file, path)) return true;
            path.remove(path.size() - 1);
        }
        return false;
    }

    private int indexOfFile(T file) {
        for (int i = 0; i < model.size(); i++) if (model.get(i).leaf() != null && model.get(i).leaf().file() == file) return i;
        return -1;
    }

    private int indexOfKey(String key, FileGroups.Leaf<T> leaf) {
        for (int i = 0; i < model.size(); i++) {
            Row<T> r = model.get(i);
            if (key != null && r.dir() != null && r.dir().key().equals(key)) return i;
            if (leaf != null && r.leaf() == leaf) return i;
        }
        return -1;
    }

    private void centre(int i) {
        Rectangle cell = list.getCellBounds(i, i);
        Rectangle view = list.getVisibleRect();
        if (cell == null) return;
        int pad = Math.max(0, (view.height - cell.height) / 2);
        list.scrollRectToVisible(new Rectangle(cell.x, Math.max(0, cell.y - pad), cell.width, cell.height + 2 * pad));
    }

    private final class Keys extends KeyAdapter {
        @Override public void keyPressed(KeyEvent e) {
            int i = list.getSelectedIndex();
            Row<T> on = i >= 0 ? model.get(i) : null;
            switch (e.getKeyCode()) {
                case KeyEvent.VK_ENTER -> {
                    if (on != null) pick(on);
                    e.consume();
                }
                case KeyEvent.VK_ESCAPE -> {
                    if (!filter.isEmpty()) setFilter("");
                    else host.dismiss();
                    e.consume();
                }
                case KeyEvent.VK_BACK_SPACE -> {
                    if (!filter.isEmpty()) setFilter(filter.substring(0, filter.length() - 1));
                    e.consume();
                }
                case KeyEvent.VK_RIGHT -> {
                    if (on != null && on.dir() != null && closed.contains(on.dir().key()) && filter.isEmpty()) toggle(on.dir().key());
                    e.consume();
                }
                case KeyEvent.VK_LEFT -> {
                    if (on != null && on.dir() != null && !closed.contains(on.dir().key()) && filter.isEmpty()) toggle(on.dir().key());
                    else if (on != null) {
                        for (int k = i - 1; k >= 0; k--) {
                            if (model.get(k).depth() < on.depth()) {
                                list.setSelectedIndex(k);
                                list.ensureIndexIsVisible(k);
                                break;
                            }
                        }
                    }
                    e.consume();
                }
                default -> { }
            }
        }

        @Override public void keyTyped(KeyEvent e) {
            char c = e.getKeyChar();
            if (c == KeyEvent.CHAR_UNDEFINED || Character.isISOControl(c) || e.isControlDown() || e.isMetaDown() || e.isAltDown()) return;
            setFilter(filter + c);
            e.consume();
        }
    }

    /** Guides for each level, a chevron or the seen mark, the IDE's icon, the name in its status colour, and the counts at the right. */
    private final class Renderer extends JComponent implements ListCellRenderer<Row<T>> {
        private Row<T> row;
        private int index;
        private boolean selected;
        private boolean focused;

        @Override public Component getListCellRendererComponent(JList<? extends Row<T>> l, Row<T> value, int index, boolean isSelected, boolean cellHasFocus) {
            row = value;
            this.index = index;
            selected = isSelected;
            focused = l.hasFocus();
            return this;
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                paintRow(g);
            } finally {
                g.dispose();
            }
        }

        private void paintRow(Graphics2D g) {
            com.intellij.util.ui.GraphicsUtil.setupAntialiasing(g);
            Palette p = palette.get();
            int w = getWidth(), h = getHeight();
            boolean isCurrent = row.leaf() != null && row.leaf().file() == current;
            Color ground = p.lift();
            if (selected) ground = UIUtil.getListSelectionBackground(focused);
            else if (isCurrent) ground = p.ground();
            g.setColor(ground);
            g.fillRect(0, 0, w, h);
            if (isCurrent) {
                g.setColor(p.accent());
                g.fillRect(0, 0, JBUI.scale(3), h);
            }
            int step = JBUI.scale(STEP), left = JBUI.scale(8);
            g.setColor(p.line());
            for (int d = 0; d < row.depth(); d++) g.fillRect(left + d * step + JBUI.scale(7), 0, Math.max(1, JBUI.scale(1)), h);
            int x = left + row.depth() * step;
            T file = row.leaf() == null ? null : row.leaf().file();
            if (file != null && file.quiet() && !selected) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.5f));
            int iconY = (h - JBUI.scale(16)) / 2;
            if (row.dir() != null) {
                Icon chevron = closed.contains(row.dir().key()) && filter.isEmpty() ? AllIcons.General.ChevronRight : AllIcons.General.ChevronDown;
                chevron.paintIcon(this, g, x, (h - chevron.getIconHeight()) / 2);
                Icon icon = row.dir().module() ? AllIcons.Nodes.Module : AllIcons.Nodes.Folder;
                icon.paintIcon(this, g, x + JBUI.scale(18), iconY);
            } else {
                if (host.seen(file)) AllIcons.General.GreenCheckmark.paintIcon(this, g, x, iconY);
                else if (index == hovered) {
                    Composite was = g.getComposite();
                    g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.45f));
                    AllIcons.Actions.Checked.paintIcon(this, g, x, iconY);
                    g.setComposite(was);
                }
                icons.apply(row.leaf().name(), file.kind()).paintIcon(this, g, x + JBUI.scale(18), iconY);
            }
            x += JBUI.scale(18 + 16 + 6);
            Font font = JBUI.Fonts.label();
            if (row.dir() != null && row.dir().module()) font = font.deriveFont(Font.BOLD);
            g.setFont(font);
            FontMetrics fm = g.getFontMetrics();
            int base = (h - fm.getHeight()) / 2 + fm.getAscent();
            Font small = JBUI.Fonts.label().deriveFont((float) JBUI.Fonts.label().getSize() - 1f);
            FontMetrics sm = g.getFontMetrics(small);
            int countsWidth = row.dir() != null ? sm.stringWidth(String.valueOf(row.dir().count())) + JBUI.scale(12) : JBUI.scale(44 * 2 + 12);
            int room = w - x - countsWidth - JBUI.scale(16);
            Color nameColour;
            if (row.dir() != null) {
                boolean allSeen = FileGroups.inOrder(List.of(row.dir())).stream().allMatch(host::seen);
                nameColour = allSeen ? p.dim() : p.ink();
            } else {
                nameColour = IdePaletteColours.status(file.status(), p);
            }
            nameColour = Palette.readable(nameColour, ground, p.dark());
            String name = Fit.end(row.name(), fm, room);
            paintMatch(g, name, x, h, fm, p);
            g.setColor(nameColour);
            g.drawString(name, x, base);
            int nameEnd = x + fm.stringWidth(name);
            if (file != null && "D".equals(file.status())) g.fillRect(x, base - fm.getAscent() / 3, nameEnd - x, Math.max(1, JBUI.scale(1)));
            if (file != null && host.talked(file)) {
                int r = JBUI.scale(7);
                g.setColor(p.accent());
                g.fillOval(nameEnd + JBUI.scale(6), (h - r) / 2, r, r);
            }
            g.setFont(small);
            int sbase = (h - sm.getHeight()) / 2 + sm.getAscent();
            int right = w - JBUI.scale(12);
            if (row.dir() != null) {
                String count = String.valueOf(row.dir().count());
                g.setColor(Palette.readable(p.dim(), ground, p.dark()));
                g.drawString(count, right - sm.stringWidth(count), sbase);
            } else {
                String minus = file.removed() > 0 ? "−" + file.removed() : "";
                String plus = file.added() > 0 ? "+" + file.added() : "";
                g.setColor(Palette.readable(p.minus(), ground, p.dark()));
                g.drawString(minus, right - sm.stringWidth(minus), sbase);
                g.setColor(Palette.readable(p.plus(), ground, p.dark()));
                g.drawString(plus, right - JBUI.scale(44) - sm.stringWidth(plus), sbase);
            }
        }

        /** The letters the filter matched stand on the IDE's search colour. */
        private void paintMatch(Graphics2D g, String name, int x, int h, FontMetrics fm, Palette p) {
            if (matcher == null || row.leaf() == null) return;
            var fragments = matcher.matchingFragments(name);
            if (fragments == null) return;
            g.setColor(UIUtil.getSearchMatchGradientStartColor());
            for (var r : fragments) {
                int from = x + fm.stringWidth(name.substring(0, r.getStartOffset()));
                int to = x + fm.stringWidth(name.substring(0, r.getEndOffset()));
                g.fillRoundRect(from - 1, (h - fm.getHeight()) / 2, to - from + 2, fm.getHeight(), JBUI.scale(4), JBUI.scale(4));
            }
        }
    }
}
