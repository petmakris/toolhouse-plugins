package com.petros.ireview.viewer;

import com.intellij.openapi.util.IconLoader;
import com.intellij.util.ui.JBUI;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/** A square icon button of the bar: the IDE's icon, its hover and pressed grounds, a tooltip, and a toggled state. */
final class BarButton extends JComponent {

    private Icon icon;
    private final Runnable run;
    private boolean hover;
    private boolean on;

    BarButton(Icon icon, String tooltip, Runnable run) {
        this.icon = icon;
        this.run = run;
        setToolTipText(tooltip);
        setFocusable(false);
        addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
            @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
            @Override public void mouseReleased(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) click();
            }
        });
    }

    @Override public javax.accessibility.AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleJComponent() {
                @Override public javax.accessibility.AccessibleRole getAccessibleRole() { return javax.accessibility.AccessibleRole.PUSH_BUTTON; }
            };
            accessibleContext.setAccessibleName(getToolTipText());
        }
        return accessibleContext;
    }

    void click() {
        if (isEnabled()) run.run();
    }

    void setIcon(Icon icon) {
        this.icon = icon;
        repaint();
    }

    Icon icon() {
        return icon;
    }

    void setOn(boolean on) {
        this.on = on;
        repaint();
    }

    boolean isOn() {
        return on;
    }

    @Override public Dimension getPreferredSize() {
        return new Dimension(JBUI.scale(30), JBUI.scale(ViewerBar.HEIGHT));
    }

    @Override public Dimension getMinimumSize() {
        return getPreferredSize();
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int size = JBUI.scale(24), x = (getWidth() - size) / 2, y = (getHeight() - size) / 2, arc = JBUI.scale(6);
            if (isEnabled() && (on || hover)) {
                g.setColor(on ? JBUI.CurrentTheme.ActionButton.pressedBackground() : JBUI.CurrentTheme.ActionButton.hoverBackground());
                g.fillRoundRect(x, y, size, size, arc, arc);
            }
            Icon shown = isEnabled() ? icon : IconLoader.getDisabledIcon(icon);
            shown.paintIcon(this, g, (getWidth() - shown.getIconWidth()) / 2, (getHeight() - shown.getIconHeight()) / 2);
        } finally {
            g.dispose();
        }
    }
}
