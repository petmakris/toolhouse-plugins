package com.petros.ireview;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.JBColor;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * The Adopt tool window: the adoption's steps with their state and the current one, the
 * current step's reason and files, and the buttons Back, Next and Resolve. Buttons run the
 * command through {@link AdoptService}; the panel only reads.
 */
final class AdoptPanel implements Disposable {

    private final AdoptService service;
    private final JPanel root = new JPanel(new BorderLayout());
    private final JLabel heading = new JLabel();
    private final JLabel stepTitle = new JLabel();
    private final JTextArea why = area();
    private final DefaultListModel<AdoptState.Step> steps = new DefaultListModel<>();
    private final JBList<AdoptState.Step> stepList = new JBList<>(steps);
    private final DefaultListModel<AdoptState.FileChange> files = new DefaultListModel<>();
    private final JBList<AdoptState.FileChange> fileList = new JBList<>(files);
    private final JTextArea said = area();
    private final JButton back = new JButton("Back");
    private final JButton next = new JButton("Next");
    private final JButton resolve = new JButton("Resolve");
    private final AdoptService.Listener listener = s -> refresh();

    AdoptPanel(Project project) {
        this.service = AdoptService.get(project);

        heading.setFont(JBUI.Fonts.label().asBold());
        stepTitle.setFont(JBUI.Fonts.label(14f).asBold());
        said.setFont(JBUI.Fonts.smallFont());
        said.setForeground(JBColor.GRAY);

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setBorder(JBUI.Borders.empty(8));
        for (JComponent c : new JComponent[]{heading, stepTitle, why}) {
            c.setAlignmentX(0f);
            top.add(c);
        }

        stepList.setCellRenderer(new StepRenderer());
        fileList.setCellRenderer(new FileRenderer());
        fileList.addListSelectionListener(e -> updateButtons());
        fileList.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() != 2) return;
                AdoptState.FileChange f = fileList.getSelectedValue();
                if (f == null) return;
                if (f.needsMerge()) service.resolve(f); else service.open(f);
            }
        });

        JPanel filesBox = new JPanel(new BorderLayout());
        filesBox.add(caption("Files of this step (double-click to open or resolve)"), BorderLayout.NORTH);
        filesBox.add(new JBScrollPane(fileList), BorderLayout.CENTER);
        JPanel stepsBox = new JPanel(new BorderLayout());
        stepsBox.add(caption("Steps"), BorderLayout.NORTH);
        stepsBox.add(new JBScrollPane(stepList), BorderLayout.CENTER);
        // Swing's own split pane draws a white dotted bar on a dark theme.
        OnePixelSplitter split = new OnePixelSplitter(true, 0.35f);
        split.setFirstComponent(filesBox);
        split.setSecondComponent(stepsBox);

        back.setToolTipText("webcompanion adopt undo: takes the last step back when its files are untouched");
        next.setToolTipText("webcompanion adopt next: brings the next step in as unstaged changes");
        resolve.setToolTipText("Open the three-way merge for the selected conflicted file");
        back.addActionListener(e -> service.back());
        next.addActionListener(e -> service.next());
        resolve.addActionListener(e -> {
            // The selected file, or the step's first open conflict when none is selected.
            AdoptState.FileChange f = fileList.getSelectedValue();
            AdoptState st = service.state();
            if (f == null && st != null && !st.openConflicts().isEmpty()) f = st.openConflicts().get(0);
            if (f != null && f.needsMerge()) service.resolve(f);
        });
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        buttons.add(back);
        buttons.add(next);
        buttons.add(resolve);
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(buttons, BorderLayout.NORTH);
        said.setBorder(JBUI.Borders.empty(0, 8, 8, 8));
        bottom.add(said, BorderLayout.CENTER);

        root.add(top, BorderLayout.NORTH);
        root.add(split, BorderLayout.CENTER);
        root.add(bottom, BorderLayout.SOUTH);

        service.addListener(listener);
        refresh();
    }

    JComponent getComponent() { return root; }

    private static JTextArea area() {
        JTextArea a = new JTextArea();
        a.setEditable(false);
        a.setOpaque(false);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setBorder(BorderFactory.createEmptyBorder());
        return a;
    }

    private static JLabel caption(String text) {
        JLabel l = new JLabel(text);
        l.setFont(JBUI.Fonts.smallFont());
        l.setForeground(JBColor.GRAY);
        l.setBorder(JBUI.Borders.empty(6, 8, 2, 8));
        return l;
    }

    private void refresh() {
        AdoptState s = service.state();
        steps.clear();
        files.clear();
        said.setText(service.message());
        if (s == null) {
            heading.setText(service.repo() == null ? "Not a git repository" : "No adoption on this branch");
            stepTitle.setText("");
            why.setText("Start one in a terminal: webcompanion adopt start SOURCE. "
                + "This window follows it as soon as it starts.");
            updateButtons();
            return;
        }
        heading.setText("Adopting " + s.source() + " on " + s.branch());
        AdoptState.Step cur = s.currentStep();
        if (cur == null) {
            stepTitle.setText("No step is in yet");
            why.setText(s.next() != null ? "Next brings step " + s.next() + ": " + s.steps().get(s.next() - 1).name() : "");
        } else {
            AdoptState.Current c = s.current();
            String n = c.from() == c.step() ? "Step " + c.step() : "Steps " + c.from() + "-" + c.step();
            stepTitle.setText(n + " of " + s.count() + ": " + c.name());
            why.setText(c.why().equals(c.name()) ? "" : c.why());
        }
        for (AdoptState.Step st : s.steps()) steps.addElement(st);
        for (AdoptState.FileChange f : s.current().files()) files.addElement(f);
        if (cur != null) stepList.ensureIndexIsVisible(cur.n() - 1);
        updateButtons();
    }

    private void updateButtons() {
        AdoptState s = service.state();
        boolean idle = !service.busy() && s != null;
        boolean blocked = s != null && !s.openConflicts().isEmpty();
        next.setEnabled(idle && s.next() != null && !blocked);
        next.setText(s != null && s.next() != null ? "Next: step " + s.next() : "Next");
        back.setEnabled(idle && s.current().step() > 0);
        AdoptState.FileChange f = fileList.getSelectedValue();
        resolve.setEnabled(idle && (f != null ? f.needsMerge() : blocked));
    }

    /** One step: a mark for its state, its number and name; the current step in bold. */
    private final class StepRenderer extends ColoredListCellRenderer<AdoptState.Step> {
        @Override protected void customizeCellRenderer(@NotNull JList<? extends AdoptState.Step> list,
                                                        AdoptState.Step step, int index, boolean selected,
                                                        boolean focused) {
            AdoptState s = service.state();
            boolean current = s != null && step.n() >= s.current().from() && step.n() <= s.current().step();
            SimpleTextAttributes mark = switch (step.state()) {
                case APPLIED -> new SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, new JBColor(0x1F9C5B, 0x2EB86E));
                case CONFLICT -> new SimpleTextAttributes(SimpleTextAttributes.STYLE_BOLD, new JBColor(0xC77700, 0xE0A040));
                case DECLINED -> SimpleTextAttributes.GRAYED_ATTRIBUTES;
                case PENDING -> SimpleTextAttributes.GRAYED_ATTRIBUTES;
            };
            append(switch (step.state()) {
                case APPLIED -> "✓ ";
                case CONFLICT -> "! ";
                case DECLINED -> "– ";
                case PENDING -> "○ ";
            }, mark);
            append(step.n() + "  ", SimpleTextAttributes.GRAYED_ATTRIBUTES);
            String name = step.name().isBlank() ? step.why() : step.name();
            append(name, current ? SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES
                : step.state() == AdoptState.StepState.DECLINED ? SimpleTextAttributes.GRAYED_ATTRIBUTES
                : SimpleTextAttributes.REGULAR_ATTRIBUTES);
            append("  " + step.state().name().toLowerCase(), SimpleTextAttributes.GRAYED_SMALL_ATTRIBUTES);
            if (!step.declinedPaths().isEmpty()) {
                append(", without " + String.join(", ", step.declinedPaths()), SimpleTextAttributes.GRAYED_SMALL_ATTRIBUTES);
            }
            if (s != null && s.next() != null && s.next() == step.n()) {
                append("  next", SimpleTextAttributes.GRAY_ITALIC_ATTRIBUTES);
            }
            if (!step.why().isBlank() && !step.why().equals(step.name())) setToolTipText(step.why());
        }
    }

    /** One file of the current step: its path, what the merge did, and an open conflict. */
    private static final class FileRenderer extends ColoredListCellRenderer<AdoptState.FileChange> {
        @Override protected void customizeCellRenderer(@NotNull JList<? extends AdoptState.FileChange> list,
                                                        AdoptState.FileChange f, int index, boolean selected,
                                                        boolean focused) {
            append(f.path(), SimpleTextAttributes.REGULAR_ATTRIBUTES);
            boolean open = f.conflict() != null && f.open();
            append("  " + f.result() + (open ? ", open" : ""), open
                ? new SimpleTextAttributes(SimpleTextAttributes.STYLE_BOLD, new JBColor(0xC77700, 0xE0A040))
                : SimpleTextAttributes.GRAYED_SMALL_ATTRIBUTES);
        }
    }

    @Override public void dispose() {
        service.removeListener(listener);
    }
}
