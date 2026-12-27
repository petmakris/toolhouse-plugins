package com.petros.ireview.viewer;

import com.intellij.util.ui.JBUI;

import javax.swing.*;
import java.awt.*;

/** Three dots that beat while the answer is awaited. The timer runs only while the dots are on screen. */
final class WaitingDots extends JComponent {

    private final Color colour;
    private final Timer timer = new Timer(60, e -> repaint());
    private final long born = System.currentTimeMillis();

    WaitingDots(Color colour) {
        this.colour = colour;
        getAccessibleContext();
        setToolTipText("Waiting for the answer");
    }

    @Override public javax.accessibility.AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleJComponent() {
                @Override public javax.accessibility.AccessibleRole getAccessibleRole() { return javax.accessibility.AccessibleRole.LABEL; }
            };
            accessibleContext.setAccessibleName("Waiting for the answer");
        }
        return accessibleContext;
    }

    boolean running() {
        return timer.isRunning();
    }

    @Override public void addNotify() {
        super.addNotify();
        timer.start();
    }

    @Override public void removeNotify() {
        timer.stop();
        super.removeNotify();
    }

    @Override public Dimension getPreferredSize() {
        return new Dimension(JBUI.scale(3 * 7 + 2 * 5 + 4), JBUI.scale(7 + 12));
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int r = JBUI.scale(7), gap = JBUI.scale(5), y = (getHeight() - r) / 2;
            double t = (System.currentTimeMillis() - born) / 1200.0;
            for (int i = 0; i < 3; i++) {
                double phase = (t - i * 0.125) % 1.0;
                float alpha = (float) (0.2 + 0.8 * Math.abs(Math.cos(Math.PI * phase)));
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
                g.setColor(colour);
                g.fillOval(JBUI.scale(2) + i * (r + gap), y, r, r);
            }
        } finally {
            g.dispose();
        }
    }
}
