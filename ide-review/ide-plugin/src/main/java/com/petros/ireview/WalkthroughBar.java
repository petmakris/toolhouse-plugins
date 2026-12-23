package com.petros.ireview;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.keymap.KeymapUtil;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.components.TextComponentEmptyText;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;

import javax.swing.*;
import java.awt.*;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The bottom bar of the Walkthrough panel: the ask field, under it the
 * session's state when there is one to report, and one row of previous,
 * position, next, copy and dismiss.
 *
 * <p>It knows nothing of the walkthrough's service: {@link WalkthroughPanel}
 * hands it what each control does and tells it the position and the state, so
 * it can be built and painted without a project.
 */
final class WalkthroughBar extends JPanel {

    /** What the bar's controls do. */
    interface Handler {
        void back();
        void next();
        /** Enter in the ask field, with its trimmed, non-empty text. */
        void ask(String text);
        /** Puts the current step's text on the clipboard. */
        void copy();
        void dismiss();
    }

    private static final JBColor PROBLEM = new JBColor(new Color(0xc0, 0x32, 0x21), new Color(0xf8, 0x73, 0x71));

    /** From an icon button's edge to its icon, less the field's focus ring: (26 - 16) / 2 - 2. */
    private static final int EDGE = 3;

    /** How long the copy button shows its tick. */
    static final int COPIED_MS = 1500;

    private final JBTextField ask = new JBTextField();
    private final AskField askField = new AskField(ask);
    private final IconButton back;
    private final IconButton next;
    private final IconButton copy;
    private final IconButton dismiss;
    private final JBLabel position = new JBLabel("", SwingConstants.CENTER) {
        // Wide enough for two digits each side, so the arrows stay put from step 9 to 10.
        @Override public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            return new Dimension(Math.max(d.width, getFontMetrics(getFont()).stringWidth("00 / 00")), d.height);
        }
    };
    private final JBLabel status = new JBLabel();
    private final Timer copiedReset;

    WalkthroughBar(Handler handler) {
        super(new BorderLayout());

        ask.getEmptyText().setText("Ask about this step");
        // The placeholder stays while the field has the focus and is still empty.
        ask.putClientProperty(TextComponentEmptyText.STATUS_VISIBLE_FUNCTION,
            (Predicate<JBTextField>) f -> f.getText().isEmpty());
        ask.getAccessibleContext().setAccessibleName("Ask about this step");
        ask.addActionListener(e -> {
            String text = ask.getText().trim();
            if (!text.isEmpty()) handler.ask(text);
        });

        back = new IconButton(AllIcons.Actions.Back,
            () -> tip("Previous step", WalkthroughActions.PREV_ID), handler::back);
        next = new IconButton(AllIcons.Actions.Forward,
            () -> tip("Next step", WalkthroughActions.NEXT_ID), handler::next);
        dismiss = new IconButton(AllIcons.Actions.Close,
            () -> tip("Dismiss walkthrough", WalkthroughActions.DISMISS_ID), handler::dismiss);
        copy = new IconButton(AllIcons.Actions.Copy, () -> "Copy this step's title and text", null);
        copiedReset = new Timer(COPIED_MS, e -> copy.setIcon(AllIcons.Actions.Copy));
        copiedReset.setRepeats(false);
        copy.onClick = () -> {
            handler.copy();
            copy.setIcon(AllIcons.Actions.Checked);
            copiedReset.restart();
        };

        position.setForeground(UIUtil.getContextHelpForeground());
        status.setForeground(UIUtil.getContextHelpForeground());

        JPanel nav = new JPanel();
        nav.setOpaque(false);
        nav.setLayout(new BoxLayout(nav, BoxLayout.X_AXIS));
        nav.add(back);
        nav.add(position);
        nav.add(next);
        nav.add(Box.createHorizontalStrut(JBUI.scale(6)));
        nav.add(new Divider());
        nav.add(Box.createHorizontalStrut(JBUI.scale(6)));
        nav.add(copy);

        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        row.add(nav, BorderLayout.WEST);
        row.add(dismiss, BorderLayout.EAST);

        // The state line sits under the field, in line with its text, and
        // takes no room while there is nothing to say.
        status.setBorder(JBUI.Borders.empty(4, EDGE + 11, 0, EDGE + 11));
        status.setVisible(false);

        JPanel content = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        content.setOpaque(false);
        // The icon buttons carry their own margin around a 16px icon; the field
        // is set in by the same amount, so its frame and the outer icons share
        // one left and one right edge.
        JPanel fieldRow = new JPanel(new BorderLayout());
        fieldRow.setOpaque(false);
        fieldRow.setBorder(JBUI.Borders.empty(0, EDGE));
        fieldRow.add(askField, BorderLayout.CENTER);
        content.add(fieldRow, BorderLayout.NORTH);
        content.add(status, BorderLayout.CENTER);
        content.add(row, BorderLayout.SOUTH);
        add(content, BorderLayout.NORTH);

        setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLineTop(JBColor.border()),
            JBUI.Borders.empty(8, 7, 5, 7)));
    }

    /** The ask field itself, for its text and a draft put back after a failed send. */
    JBTextField askField() { return ask; }

    /** The type of the field, the position and the state line. */
    void setFonts(Font field, Font positionFont, Font statusFont) {
        ask.setFont(field);
        position.setFont(positionFont);
        status.setFont(statusFont);
        revalidate();
    }

    /**
     * Where the walk stands. Without a tour ({@code total} 0) the row is
     * disabled; at the first and last step the arrow that leads nowhere is.
     */
    void setPosition(int index, int total) {
        boolean tour = total > 0;
        position.setText(positionText(index, total));
        back.setEnabled(tour && index > 0);
        next.setEnabled(tour && index < total - 1);
        copy.setEnabled(tour);
        dismiss.setEnabled(tour);
    }

    /** Whether a question can be typed: false without a tour and once its session has ended. */
    void setAskEnabled(boolean enabled) {
        ask.setEnabled(enabled);
        askField.repaint();
    }

    /** The session's state, or a problem (drawn in the error colour). Empty hides it. */
    void setStatus(String text, boolean problem) {
        String t = text == null ? "" : text;
        status.setText(t);
        status.setToolTipText(t.isEmpty() ? null : t);
        status.setVisible(!t.isEmpty());
        status.setForeground(problem ? PROBLEM : UIUtil.getContextHelpForeground());
    }

    /** "2 / 6", or nothing when there is no tour. */
    static String positionText(int index, int total) {
        return total <= 0 ? "" : (index + 1) + " / " + total;
    }

    /** The button's action, with its key from the keymap when it has one. */
    private static String tip(String text, String actionId) {
        if (ApplicationManager.getApplication() == null) return text;
        String keys = KeymapUtil.getFirstKeyboardShortcutText(actionId);
        return keys.isEmpty() ? text : text + " (" + keys + ")";
    }

    // For tests: the controls as a user reaches them.
    IconButton backButton() { return back; }
    IconButton nextButton() { return next; }
    IconButton copyButton() { return copy; }
    IconButton dismissButton() { return dismiss; }
    String statusText() { return status.getText(); }
    String positionText() { return position.getText(); }

    /**
     * The ask field's frame: a rounded box in the text-field colours with the
     * IDE's focus ring, around a borderless {@link JBTextField}. Painted here
     * so the corner, the ring and the padding are the same in every theme.
     */
    private static final class AskField extends JPanel {
        private final JBTextField field;

        AskField(JBTextField field) {
            super(new BorderLayout());
            this.field = field;
            setOpaque(false);
            field.setOpaque(false);
            field.setBorder(JBUI.Borders.empty());
            setBorder(JBUI.Borders.empty(7, 10));
            add(field, BorderLayout.CENTER);
            field.addFocusListener(new FocusListener() {
                @Override public void focusGained(FocusEvent e) { repaint(); }
                @Override public void focusLost(FocusEvent e) { repaint(); }
            });
            // A click on the padding lands in the field too.
            addMouseListener(new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    if (field.isEnabled()) field.requestFocusInWindow();
                }
            });
            setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                boolean enabled = field.isEnabled();
                boolean focused = enabled && field.isFocusOwner();
                float ring = JBUI.scale(2);
                float line = JBUI.scale(1);
                float arc = JBUI.scale(10);
                // The box sits one ring's width inside the bounds, so the focus
                // ring grows outwards and the text never moves.
                float x = ring, y = ring, w = getWidth() - 2 * ring, h = getHeight() - 2 * ring;
                if (focused) {
                    g.setColor(JBUI.CurrentTheme.Focus.focusColor());
                    g.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), arc + 2 * ring, arc + 2 * ring));
                } else {
                    g.setColor(enabled
                        ? JBColor.namedColor("Component.borderColor", JBColor.border())
                        : JBColor.namedColor("Component.disabledBorderColor", JBColor.border()));
                    g.fill(new RoundRectangle2D.Float(x - line, y - line, w + 2 * line, h + 2 * line,
                        arc + 2 * line, arc + 2 * line));
                }
                g.setColor(enabled ? UIUtil.getTextFieldBackground() : UIUtil.getPanelBackground());
                g.fill(new RoundRectangle2D.Float(x, y, w, h, arc, arc));
            } finally {
                g.dispose();
            }
        }
    }

    /** A hairline between the stepping controls and copy. */
    private static final class Divider extends JComponent {
        @Override public Dimension getPreferredSize() { return new Dimension(JBUI.scale(1), JBUI.scale(16)); }
        @Override public Dimension getMaximumSize() { return getPreferredSize(); }
        @Override protected void paintComponent(Graphics g) {
            g.setColor(JBColor.border());
            g.fillRect(0, 0, getWidth(), getHeight());
        }
    }

    /**
     * A toolbar-style icon button: no frame at rest, the IDE's action-button
     * tint under the pointer and while pressed, the faded icon when disabled.
     * It never takes the focus, so a click leaves the caret where it was.
     */
    static final class IconButton extends JComponent {
        private Icon icon;
        private final Supplier<String> tooltip;
        private Runnable onClick;
        private boolean hover;
        private boolean pressed;

        IconButton(Icon icon, Supplier<String> tooltip, Runnable onClick) {
            this.icon = icon;
            this.tooltip = tooltip;
            this.onClick = onClick;
            setFocusable(false);
            setToolTipText(tooltip.get());
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; pressed = false; repaint(); }
                @Override public void mousePressed(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) { pressed = true; repaint(); }
                }
                @Override public void mouseReleased(MouseEvent e) {
                    boolean fire = pressed && hover && SwingUtilities.isLeftMouseButton(e);
                    pressed = false;
                    repaint();
                    if (fire) click();
                }
            });
        }

        @Override public javax.accessibility.AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) {
                accessibleContext = new AccessibleJComponent() {
                    @Override public javax.accessibility.AccessibleRole getAccessibleRole() {
                        return javax.accessibility.AccessibleRole.PUSH_BUTTON;
                    }
                    @Override public String getAccessibleName() { return tooltip.get(); }
                };
            }
            return accessibleContext;
        }

        /** What a click does; nothing while disabled. */
        void click() {
            if (isEnabled() && onClick != null) onClick.run();
        }

        void setIcon(Icon icon) {
            this.icon = icon;
            repaint();
        }

        Icon icon() { return icon; }

        // Read on every hover, so a key changed in the keymap shows without a restart.
        @Override public String getToolTipText(MouseEvent e) { return tooltip.get(); }

        @Override public Dimension getPreferredSize() {
            int s = JBUI.scale(26);
            return new Dimension(s, s);
        }
        @Override public Dimension getMinimumSize() { return getPreferredSize(); }
        @Override public Dimension getMaximumSize() { return getPreferredSize(); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                if (isEnabled() && (hover || pressed)) {
                    g.setColor(pressed ? JBUI.CurrentTheme.ActionButton.pressedBackground()
                                       : JBUI.CurrentTheme.ActionButton.hoverBackground());
                    int arc = JBUI.scale(8);
                    g.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
                }
                // Disabled is the same icon faded, which reads the same on a light and a dark panel.
                if (!isEnabled()) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.35f));
                icon.paintIcon(this, g, (getWidth() - icon.getIconWidth()) / 2, (getHeight() - icon.getIconHeight()) / 2);
            } finally {
                g.dispose();
            }
        }
    }
}
