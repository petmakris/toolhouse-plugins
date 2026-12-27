package com.petros.ireview.viewer;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.IdeFrame;
import com.intellij.openapi.wm.WindowManager;
import com.intellij.openapi.wm.ex.IdeFrameEx;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLayeredPane;
import javax.swing.SwingUtilities;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseEvent;
import java.util.function.Consumer;

/**
 * The viewer over the whole IDE window, the window in the platform's own full screen ({@link IdeFrameEx#toggleFullScreen},
 * the macOS native full screen on a Mac). The viewer's body moves into the window's layered pane, above the tabs, tool
 * windows, status bar and toolbar, and below every popup; nothing of the IDE is closed or hidden, so leaving shows
 * exactly what was open. While it is on, the bar shows only when the mouse reaches the top edge.
 */
final class FullScreen implements Disposable {
    /** Above the window's content, below the popups ({@link JLayeredPane#POPUP_LAYER}) and the modal layer. */
    static final Integer LAYER = JLayeredPane.PALETTE_LAYER + 50;
    /** How close to the top edge the mouse brings the bar back, in pixels. */
    private static final int EDGE = 3;

    private final Project project;
    private final JComponent body;
    private final Runnable home;
    private final Consumer<Boolean> barShown;
    private final int barHeight;
    private JLayeredPane layer;
    private boolean on;
    private boolean entered;
    private boolean bar;
    private final ComponentAdapter follow = new ComponentAdapter() {
        @Override public void componentResized(ComponentEvent e) { fit(); }
    };
    private final AWTEventListener mouse = this::mouse;

    /**
     * @param body     what moves over the window
     * @param home     puts {@code body} back where it was
     * @param barShown hears whether the bar is to be shown, while full screen is on
     */
    FullScreen(Project project, JComponent body, Runnable home, Consumer<Boolean> barShown, int barHeight) {
        this.project = project;
        this.body = body;
        this.home = home;
        this.barShown = barShown;
        this.barHeight = barHeight;
    }

    boolean on() {
        return on;
    }

    void toggle() {
        if (on) leave();
        else enter();
    }

    void enter() {
        if (on) return;
        JFrame frame = WindowManager.getInstance().getFrame(project);
        if (frame == null) return;
        layer = frame.getRootPane().getLayeredPane();
        on = true;
        bar = false;
        barShown.accept(false);
        if (body.getParent() != null) body.getParent().remove(body);
        layer.add(body, LAYER);
        fit();
        layer.addComponentListener(follow);
        Toolkit.getDefaultToolkit().addAWTEventListener(mouse, AWTEvent.MOUSE_MOTION_EVENT_MASK);
        IdeFrame ide = WindowManager.getInstance().getIdeFrame(project);
        if (ide instanceof IdeFrameEx ex && !ex.isInFullScreen()) {
            entered = true;
            ex.toggleFullScreen(true);
        }
        layer.revalidate();
        layer.repaint();
    }

    void leave() {
        if (!on) return;
        on = false;
        Toolkit.getDefaultToolkit().removeAWTEventListener(mouse);
        layer.removeComponentListener(follow);
        layer.remove(body);
        layer.revalidate();
        layer.repaint();
        layer = null;
        barShown.accept(true);
        home.run();
        IdeFrame ide = WindowManager.getInstance().getIdeFrame(project);
        if (entered && ide instanceof IdeFrameEx ex && ex.isInFullScreen()) ex.toggleFullScreen(false);
        entered = false;
    }

    private void fit() {
        if (layer != null) {
            body.setBounds(0, 0, layer.getWidth(), layer.getHeight());
            body.revalidate();
        }
    }

    private void mouse(AWTEvent e) {
        if (!on || !(e instanceof MouseEvent m) || !(m.getSource() instanceof Component c) || !SwingUtilities.isDescendingFrom(c, body)) return;
        Point p = SwingUtilities.convertPoint(c, m.getPoint(), body);
        boolean want = bar ? p.y <= barHeight + EDGE * 4 : p.y <= EDGE;
        if (want != bar) {
            bar = want;
            barShown.accept(want);
        }
    }

    @Override public void dispose() {
        leave();
    }
}
