package com.petros.ireview;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.IdeFocusManager;
import com.intellij.openapi.wm.WindowManager;
import com.intellij.ui.JBColor;
import com.intellij.ui.jcef.JBCefApp;
import com.intellij.ui.jcef.JBCefBrowser;
import com.intellij.ui.jcef.JBCefBrowserBase;
import com.intellij.ui.jcef.JBCefJSQuery;
import com.intellij.util.ui.JBUI;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.handler.CefLoadHandlerAdapter;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLayeredPane;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * The shortcuts page (env's ide-keymap service) over the whole IDE window, the way the app map
 * opens: a child of the window's layered pane that dims the IDE. The same key, Escape on an empty
 * search, or a click on the dimmed edge closes it. The page reads the keymap on every load, so each
 * opening shows the current list. The address is the JVM property {@code ireview.shortcuts.url}.
 */
final class ShortcutsOverlay extends JComponent implements Disposable {
    private static final String BASE = System.getProperty("ireview.shortcuts.url", "https://shortcuts.mac/");

    /** The page with IntelliJ's filter on and the IDE's theme, which can differ from the Mac's. */
    static String url(boolean bright) {
        return BASE + "?app=intellij&embed=1&theme=" + (bright ? "light" : "dark");
    }
    private static final String OPEN = "ireview.shortcuts.overlay";

    private final JRootPane root;
    private final JLayeredPane layers;
    private final JBCefBrowser browser;
    private final ComponentAdapter follow = new ComponentAdapter() {
        @Override public void componentResized(ComponentEvent e) { place(); }
    };

    /** Opens the page over the project's window, or closes it when it is open. */
    static void toggle(Project project) {
        JFrame frame = WindowManager.getInstance().getFrame(project);
        if (frame == null || !JBCefApp.isSupported()) return;
        JRootPane root = frame.getRootPane();
        if (root.getClientProperty(OPEN) instanceof ShortcutsOverlay open) {
            open.close();
            return;
        }
        new ShortcutsOverlay(root).open();
    }

    private ShortcutsOverlay(JRootPane root) {
        this.root = root;
        this.layers = root.getLayeredPane();
        setLayout(null);
        browser = JBCefBrowser.createBuilder().setUrl(url(JBColor.isBright())).build();
        Disposer.register(this, browser);

        // The page calls window.ideClose() on Escape with an empty search.
        JBCefJSQuery close = JBCefJSQuery.create((JBCefBrowserBase) browser);
        Disposer.register(this, close);
        close.addHandler(ignored -> {
            SwingUtilities.invokeLater(this::close);
            return null;
        });
        browser.getJBCefClient().addLoadHandler(new CefLoadHandlerAdapter() {
            @Override
            public void onLoadEnd(CefBrowser cef, CefFrame frame, int status) {
                if (frame.isMain()) cef.executeJavaScript("window.ideClose = () => { " + close.inject("'close'") + " };", cef.getURL(), 0);
            }
        }, browser.getCefBrowser());

        add(browser.getComponent());
        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (!browser.getComponent().getBounds().contains(e.getPoint())) close();
            }
        });
    }

    private void open() {
        root.putClientProperty(OPEN, this);
        layers.add(this, JLayeredPane.POPUP_LAYER);
        layers.addComponentListener(follow);
        place();
        IdeFocusManager.getGlobalInstance().requestFocus(browser.getComponent(), true);
    }

    private void place() {
        setBounds(0, 0, layers.getWidth(), layers.getHeight());
        int edge = JBUI.scale(28);
        browser.getComponent().setBounds(edge, edge, getWidth() - 2 * edge, getHeight() - 2 * edge);
        revalidate();
        repaint();
    }

    private void close() {
        if (root.getClientProperty(OPEN) != this) return;
        root.putClientProperty(OPEN, null);
        layers.removeComponentListener(follow);
        layers.remove(this);
        layers.repaint();
        Disposer.dispose(this);
    }

    /** The dimmed IDE, then a soft shadow and a hairline border around the page, like a macOS sheet. */
    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0, 0, 0, 110));
        g.fillRect(0, 0, getWidth(), getHeight());
        Rectangle page = browser.getComponent().getBounds();
        int arc = JBUI.scale(10);
        for (int i = JBUI.scale(18); i > 0; i -= 2) {
            g.setColor(new Color(0, 0, 0, Math.max(2, 22 - i)));
            g.fillRoundRect(page.x - i, page.y - i + JBUI.scale(6), page.width + 2 * i, page.height + 2 * i, arc + i, arc + i);
        }
        boolean bright = JBColor.isBright();
        g.setColor(bright ? new Color(0, 0, 0, 60) : new Color(255, 255, 255, 46));
        g.setStroke(new BasicStroke(JBUI.scale(1f)));
        g.drawRoundRect(page.x - 1, page.y - 1, page.width + 1, page.height + 1, arc, arc);
        g.dispose();
    }

    @Override public void dispose() {}
}
