package com.petros.ireview.harness;

import com.intellij.codeInsight.lookup.LookupManager;
import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.LogicalPosition;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.keymap.Keymap;
import com.intellij.openapi.keymap.KeymapManager;
import com.intellij.openapi.keymap.ex.KeymapManagerEx;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.openapi.wm.WindowManager;
import com.petros.ireview.viewer.DiffViewer;
import com.petros.ireview.viewer.Side;
import com.petros.ireview.viewer.ViewerService;
import com.petros.ireview.viewer.ViewerStore;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The harness commands of the viewer's editor tab; ide-plugin/CLAUDE.md, "The viewer harness", lists them. */
final class ViewerHarness {
    private final Harness h;
    int editorsBefore = -1;
    private DiffViewer viewer;

    ViewerHarness(Harness h) {
        this.h = h;
    }

    boolean command(String[] a, String line) throws Exception {
        String rest = a.length > 1 ? line.substring(line.indexOf(a[0]) + a[0].length()).trim() : "";
        switch (a[0]) {
            case "ideframe" -> h.onEdt(() -> {
                JFrame f = WindowManager.getInstance().getFrame(h.project());
                f.setExtendedState(JFrame.NORMAL);
                f.setBounds(0, 0, Integer.parseInt(a[1]), Integer.parseInt(a[2]));
                f.validate();
            });
            case "keymap" -> h.onEdt(() -> {
                Keymap k = KeymapManager.getInstance().getKeymap(rest);
                if (k != null) KeymapManagerEx.getInstanceEx().setActiveKeymap(k);
                h.say("keymap " + KeymapManager.getInstance().getActiveKeymap().getName());
            });
            case "bind" -> h.onEdt(() -> {
                // Linux has no Mac keymaps: a keymap of the harness's own, derived from the active one, gets the keys.
                Keymap active = KeymapManager.getInstance().getActiveKeymap();
                Keymap mine = active.getName().equals("harness") ? active : active.deriveKeymap("harness");
                if (mine != active) {
                    KeymapManagerEx.getInstanceEx().getSchemeManager().addScheme((com.intellij.openapi.keymap.impl.KeymapImpl) mine);
                    KeymapManagerEx.getInstanceEx().setActiveKeymap(mine);
                }
                String stroke = rest.substring(a[1].length()).trim();
                mine.addShortcut(a[1], new com.intellij.openapi.actionSystem.KeyboardShortcut(KeyStroke.getKeyStroke(stroke), null));
                h.say("bound " + a[1] + " to " + stroke + ": " + List.of(mine.getActionIds(KeyStroke.getKeyStroke(stroke))));
            });
            case "keycheck" -> h.onEdt(() -> {
                KeyStroke ks = KeyStroke.getKeyStroke(rest);
                Map<String, Object> m = new LinkedHashMap<>();
                for (String name : List.of("Mac OS X 10.5+", "Mac OS X", "$default")) {
                    Keymap k = KeymapManager.getInstance().getKeymap(name);
                    if (k != null) m.put(name, List.of(k.getActionIds(ks)));
                }
                h.results().put("keycheck " + rest, m);
            });
            case "viewer" -> {
                h.onEdt(() -> {
                    editorsBefore = EditorFactory.getInstance().getAllEditors().length;
                    viewer = null;
                });
                long t0 = System.nanoTime();
                h.onEdt(() -> {
                    viewer = ViewerService.get(h.project()).open();
                    h.useViewer(viewer);
                });
                long opened = System.nanoTime();
                waitShown(null, 60_000);
                h.results().put("viewer open ms", (opened - t0) / 1_000_000);
                h.results().put("viewer first file ms", (System.nanoTime() - t0) / 1_000_000);
            }
            case "attach" -> {
                h.onEdt(() -> {
                    viewer = ViewerService.get(h.project()).viewer();
                    h.useViewer(viewer);
                });
                waitShown(null, 60_000);
            }
            case "editors" -> h.onEdt(() -> editorsBefore = EditorFactory.getInstance().getAllEditors().length);
            case "vsource" -> {
                h.onEdt(() -> viewer.pickSource(rest));
                Thread.sleep(300);
                waitShown(null, 60_000);
            }
            case "vfile" -> {
                long t0 = System.nanoTime();
                h.onEdt(() -> {
                    if (!viewer.open(rest)) h.say("! not in the diff: " + rest);
                });
                waitShown(rest, 30_000);
                timing("vfile ms", rest, (System.nanoTime() - t0) / 1_000_000);
            }
            case "vnext" -> {
                long t0 = System.nanoTime();
                String[] before = {null};
                h.onEdt(() -> before[0] = viewer.filePath());
                h.onEdt(() -> viewer.bar());
                h.onEdt(() -> runViewer("next file"));
                waitChanged(before[0], 30_000);
                timing("vnext ms", before[0], (System.nanoTime() - t0) / 1_000_000);
            }
            case "vbar" -> h.onEdt(() -> viewer.press(com.petros.ireview.viewer.ViewerBar.Control.valueOf(a[1].toUpperCase())));
            case "vnumbers" -> h.onEdt(() -> viewer.numbers(a[1].equals("on")));
            case "choose" -> h.onEdt(() -> {
                // The n-th answer button of every open card, pressed as a mouse does.
                List<Component> found = new ArrayList<>();
                for (String an : viewer.conversationAnchors()) collect(viewer.conversation(an), "ChoiceButton", found);
                int n = Integer.parseInt(a[1]);
                if (n >= found.size()) { h.say("! only " + found.size() + " answer buttons"); return; }
                Component b = found.get(n);
                for (int id : new int[]{java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.MOUSE_RELEASED}) {
                    b.dispatchEvent(new java.awt.event.MouseEvent(b, id, System.currentTimeMillis(), java.awt.event.InputEvent.BUTTON1_DOWN_MASK, 5, 5, 1, false, java.awt.event.MouseEvent.BUTTON1));
                }
            });
            case "filebutton" -> h.onEdt(() -> {
                List<Component> panes = new ArrayList<>();
                for (String an : viewer.conversationAnchors()) collect(viewer.conversation(an), "", panes);
                for (Component c : panes) {
                    if (!(c instanceof javax.swing.JEditorPane p)) continue;
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("href=\"(file:[^\"]+)\"").matcher(p.getText());
                    if (!m.find()) continue;
                    h.say("file button " + m.group(1));
                    for (javax.swing.event.HyperlinkListener l : p.getHyperlinkListeners()) {
                        l.hyperlinkUpdate(new javax.swing.event.HyperlinkEvent(p, javax.swing.event.HyperlinkEvent.EventType.ACTIVATED, null, m.group(1)));
                    }
                    return;
                }
                h.say("! no file button");
            });
            case "boxtext" -> h.onEdt(() -> {
                Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                h.results().put("boxtext " + a[1], owner instanceof javax.swing.text.JTextComponent t ? t.getText() : "(focus in " + (owner == null ? "nothing" : owner.getClass().getSimpleName()) + ")");
            });
            case "append" -> {
                // Another program saves the file: the line is written to the disk, not through the IDE.
                java.nio.file.Path f = java.nio.file.Path.of(h.project().getBasePath()).resolve(a[1]);
                java.nio.file.Files.writeString(f, rest.substring(a[1].length()).trim() + "\n", java.nio.file.StandardOpenOption.APPEND);
            }
            case "walk" -> {
                // Next change, n times, and the files it went through.
                List<String> seen = new ArrayList<>();
                for (int i = 0; i < Integer.parseInt(a[1]); i++) {
                    h.onEdt(() -> {
                        AnAction act = ActionManager.getInstance().getAction("com.petros.ireview.viewer.NextChange");
                        ActionManager.getInstance().tryToExecute(act, null, viewer.focusTarget(), "harness", true);
                    });
                    Thread.sleep(120);
                    waitShown(null, 10_000);
                    h.onEdt(() -> {
                        String f = viewer.filePath();
                        if (seen.isEmpty() || !seen.get(seen.size() - 1).equals(f)) seen.add(f);
                    });
                }
                h.results().put("walk", seen);
            }
            case "tooltips" -> h.onEdt(() -> {
                List<Component> all = new ArrayList<>();
                collect(viewer.bar(), "", all);
                List<String> tips = new ArrayList<>();
                for (Component c : all) if (c instanceof JComponent j && j.getToolTipText() != null && !tips.contains(j.getToolTipText())) tips.add(j.getToolTipText());
                h.results().put("tooltips", tips);
            });
            case "sh" -> {
                Process pr = new ProcessBuilder("bash", "-c", rest.substring(a[1].length()).trim()).redirectErrorStream(true).start();
                String said = new String(pr.getInputStream().readAllBytes()).trim();
                pr.waitFor();
                h.say("sh: " + said);
                h.results().put("sh " + a[1], said);
            }
            case "sources" -> h.onEdt(() -> h.results().put("sources " + a[1], viewer.sourceTitles()));
            case "doc" -> h.onEdt(() -> {
                var d = viewer.panes().editor(Side.RIGHT).getDocument();
                var fdm = com.intellij.openapi.fileEditor.FileDocumentManager.getInstance();
                h.results().put("doc " + a[1], Map.of("lines", d.getLineCount(), "unsaved", fdm.isDocumentUnsaved(d),
                    "line " + a[2], d.getText(new com.intellij.openapi.util.TextRange(d.getLineStartOffset(Integer.parseInt(a[2]) - 1), d.getLineEndOffset(Integer.parseInt(a[2]) - 1)))));
            });
            case "vclick" -> h.onEdt(() -> viewer.lineClicked(Side.valueOf(a[1].toUpperCase()), Integer.parseInt(a[2])));
            case "type" -> type(rest);
            case "key" -> key(rest);
            case "action" -> h.onEdt(() -> {
                AnAction act = ActionManager.getInstance().getAction(rest);
                Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                if (act == null) h.say("! no action " + rest);
                else ActionManager.getInstance().tryToExecute(act, null, owner, "harness", true);
            });
            case "caret" -> h.onEdt(() -> {
                EditorEx ed = viewer.panes().editor(Side.valueOf(a[1].toUpperCase()));
                ed.getContentComponent().requestFocusInWindow();
                ed.getCaretModel().moveToLogicalPosition(new LogicalPosition(Integer.parseInt(a[2]) - 1, Integer.parseInt(a[3])));
                ed.getScrollingModel().scrollToCaret(com.intellij.openapi.editor.ScrollType.CENTER);
            });
            case "focus" -> h.onEdt(() -> viewer.panes().editor(Side.valueOf(a[1].toUpperCase())).getContentComponent().requestFocusInWindow());
            case "toolwindow" -> h.onEdt(() -> {
                ToolWindow t = ToolWindowManager.getInstance(h.project()).getToolWindow(a[1]);
                if (t == null) h.say("! no tool window " + a[1]);
                else if (a[2].equals("show")) t.show();
                else t.hide();
            });
            case "vstate" -> h.onEdt(() -> h.results().put("vstate " + a[1], state()));
            case "vmeasure" -> h.onEdt(() -> h.results().put("vmeasure " + a[1], measure()));
            case "mouse" -> {
                Robot r = new Robot();
                r.mouseMove(Integer.parseInt(a[1]), Integer.parseInt(a[2]));
                Thread.sleep(200);
            }
            case "vclose" -> h.onEdt(() -> {
                FileEditorManager.getInstance(h.project()).closeFile(ViewerService.get(h.project()).file());
                h.useViewer(null);
                viewer = null;
            });
            case "dump" -> h.onEdt(() -> {
                // The viewer's components with their bounds, visibility and text, for a defect a picture cannot explain.
                List<String> out = new ArrayList<>();
                dump(viewer.body(), 0, out);
                h.results().put("dump " + a[1], out);
            });
            case "vview" -> {
                h.onEdt(() -> {
                    // The bar's view tab, clicked.
                    List<Component> chips = new ArrayList<>();
                    collect(viewer.bar(), "Chip", chips);
                    for (Component c : chips) {
                        if (c.isVisible() && chipText(c).startsWith(a[1].equals("unstaged") ? "Unstaged" : "All")) clickChip(c);
                    }
                });
                Thread.sleep(400);
                waitShown(null, 30_000);
            }
            case "vhide" -> h.onEdt(() -> {
                // The chip at the top of the file tree, clicked while the tree is open.
                List<Component> chips = new ArrayList<>();
                collect(viewer.tree(), "Chip", chips);
                for (Component c : chips) {
                    if (chipText(c).startsWith(a[1].equals("tests") ? "Hide tests" : "Hide viewed")) clickChip(c);
                }
            });
            case "vunmark" -> h.onEdt(() -> {
                // The settings' Unmark all viewed (Undo after it), pressed; the text it shows after.
                List<Component> all = new ArrayList<>();
                collect(viewer.settingsPanel(), "JButton", all);
                for (Component c : all) {
                    if (c instanceof javax.swing.JButton b && (b.getText().equals("Unmark all viewed") || b.getText().equals("Undo"))) {
                        b.doClick();
                        h.results().put("vunmark " + a[1], b.getText() + (b.isEnabled() ? "" : " (off)"));
                    }
                }
            });
            case "vfont" -> h.onEdt(() -> viewer.panes().setFontSize(Integer.parseInt(a[1])));
            case "vtick" -> h.onEdt(() -> {
                if (!viewer.tick(rest)) h.say("! not in the diff: " + rest);
            });
            case "vlisted" -> h.onEdt(() -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("listed", viewer.listed().size());
                m.put("first listed", viewer.listed().isEmpty() ? "" : viewer.listed().get(0));
                m.put("tests listed", viewer.listed().stream().filter(com.petros.ireview.viewer.TestPaths::isTest).count());
                m.put("views", viewer.views());
                m.put("unstaged", viewer.unstaged());
                m.put("file", viewer.filePath());
                m.put("framed", viewer.framed());
                m.put("settings open", viewer.settingsOpen());
                EditorEx any = viewer.panes().editor(Side.RIGHT) != null ? viewer.panes().editor(Side.RIGHT) : viewer.panes().editor(Side.LEFT);
                if (any != null) {
                    var vp = any.getScrollPane().getViewport();
                    // The advance of a character as the editor lays it out: the longest line's width over its length, so
                    // fractional glyph advances count as they are drawn.
                    var d = any.getDocument();
                    int longest = 0;
                    for (int ln = 1; ln < d.getLineCount(); ln++) if (d.getLineEndOffset(ln) - d.getLineStartOffset(ln) > d.getLineEndOffset(longest) - d.getLineStartOffset(longest)) longest = ln;
                    int s0 = d.getLineStartOffset(longest), s1 = d.getLineEndOffset(longest);
                    double cw = s1 > s0 ? (any.offsetToXY(s1).x - any.offsetToXY(s0).x) / (double) (s1 - s0) : 8;
                    m.put("char px", Math.round(cw * 100) / 100.0);
                    m.put("line px", any.getLineHeight());
                    m.put("rows visible", vp.getHeight() / any.getLineHeight());
                    m.put("columns visible per side", (int) (vp.getWidth() / cw));
                    m.put("gutter px", any.getScrollPane().getRowHeader() == null ? 0 : any.getScrollPane().getRowHeader().getWidth());
                }
                m.put("change", viewer.panes().change() + 1 + "/" + (viewer.panes().model() == null ? 0 : viewer.panes().model().changes.size()));
                EditorEx r = viewer.panes().editor(Side.RIGHT);
                if (r != null) m.put("right top line", r.xyToLogicalPosition(r.getScrollingModel().getVisibleArea().getLocation()).line + 1);
                h.results().put("vlisted " + a[1], m);
            });
            case "vclickcode" -> h.onEdt(() -> {
                // A press in the code of a side, as a mouse does.
                EditorEx ed = viewer.panes().editor(Side.valueOf(a[1].toUpperCase()));
                JComponent c = ed.getContentComponent();
                c.dispatchEvent(new java.awt.event.MouseEvent(c, java.awt.event.MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, 200, ed.getScrollingModel().getVisibleArea().y + 40, 1, false, java.awt.event.MouseEvent.BUTTON1));
                c.dispatchEvent(new java.awt.event.MouseEvent(c, java.awt.event.MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 200, ed.getScrollingModel().getVisibleArea().y + 40, 1, false, java.awt.event.MouseEvent.BUTTON1));
            });
            case "registry" -> h.onEdt(() -> {
                // A registry value, such as editor.text.fractional.metrics; the editors are laid out again.
                var v = com.intellij.openapi.util.registry.Registry.get(a[1]);
                if (v.isMultiValue()) v.setSelectedOption(a[2]);
                else v.setValue(a[2]);
                com.intellij.openapi.editor.ex.util.EditorUtil.reinitSettings();
                h.say("registry " + a[1] + " = " + v.asString());
            });
            case "memory" -> h.onEdt(() -> h.results().put("memory " + a[1], ViewerStore.get().memory().json()));
            default -> {
                return false;
            }
        }
        return true;
    }

    /** The gutter's areas, read by reflection from the platform's gutter (impl API: the harness only). */
    private static String gutterParts(EditorEx ed) {
        Object g = ed.getGutterComponentEx();
        StringBuilder b = new StringBuilder("[");
        for (String m : List.of("getLineNumberAreaOffset", "getLineNumberAreaWidth", "getAnnotationsAreaOffset", "getAnnotationsAreaWidth",
                "getLineMarkerAreaOffset", "getIconAreaOffset", "getLineMarkerFreePaintersAreaOffset", "getFoldingAreaOffset",
                "getFoldingAreaWidth", "getWhitespaceSeparatorOffset", "getWidth")) {
            try {
                var meth = g.getClass().getMethod(m);
                meth.setAccessible(true);
                b.append(m.replace("get", "").replace("Area", "")).append('=').append(meth.invoke(g)).append(' ');
            } catch (Exception e) {
                b.append(m).append("=? ");
            }
        }
        return b.append(']').toString();
    }

    /** Every timing of a kind in one list, so a repeated command keeps all its numbers. */
    @SuppressWarnings("unchecked")
    private void timing(String kind, String what, long ms) {
        ((List<String>) h.results().computeIfAbsent(kind, k -> new ArrayList<String>())).add(ms + " " + what);
    }

    private static void dump(Component c, int depth, List<String> out) {
        if (depth > 7 || out.size() > 400) return;
        String text = c instanceof javax.swing.JLabel l ? " '" + l.getText() + "'" : "";
        out.add("  ".repeat(depth) + c.getClass().getSimpleName() + " " + c.getBounds().x + "," + c.getBounds().y + " "
            + c.getWidth() + "x" + c.getHeight() + (c.isVisible() ? "" : " hidden") + text);
        if (c instanceof java.awt.Container k && !(c instanceof com.intellij.openapi.editor.ex.EditorEx)) {
            if (c.getClass().getName().contains("Editor")) return;
            for (Component x : k.getComponents()) dump(x, depth + 1, out);
        }
    }

    private static String chipText(Component c) {
        try {
            var m = c.getClass().getDeclaredMethod("text");
            m.setAccessible(true);
            return String.valueOf(m.invoke(c));
        } catch (Exception e) {
            return "";
        }
    }

    private static void clickChip(Component c) {
        for (int id : new int[]{java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.MOUSE_RELEASED}) {
            c.dispatchEvent(new java.awt.event.MouseEvent(c, id, System.currentTimeMillis(), java.awt.event.InputEvent.BUTTON1_DOWN_MASK, 5, 5, 1, false, java.awt.event.MouseEvent.BUTTON1));
        }
    }

    private static void collect(Component c, String simpleName, List<Component> out) {
        if (c == null) return;
        if (simpleName.isEmpty() || c.getClass().getSimpleName().equals(simpleName)) out.add(c);
        if (c instanceof java.awt.Container k) for (Component x : k.getComponents()) collect(x, simpleName, out);
    }

    private void runViewer(String what) {
        if (what.equals("next file")) {
            AnAction act = ActionManager.getInstance().getAction("com.petros.ireview.viewer.NextFile");
            ActionManager.getInstance().tryToExecute(act, null, viewer.focusTarget(), "harness", true);
        }
    }

    /** Waits until the viewer shows a file ({@code path}, or any) and its panes hold it. */
    private void waitShown(String path, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            boolean[] ok = {false};
            h.onEdt(() -> {
                if (viewer == null || viewer.panes().shownPath() == null) return;
                String shown = viewer.panes().shownPath();
                ok[0] = path == null ? shown.equals(viewer.filePath()) : shown.equals(path) && path.equals(viewer.filePath());
            });
            if (ok[0]) return;
            Thread.sleep(20);
        }
        h.say("! no file shown" + (path == null ? "" : ": " + path));
    }

    private void waitChanged(String from, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            boolean[] ok = {false};
            h.onEdt(() -> {
                String s = viewer.panes().shownPath();
                ok[0] = s != null && !s.equals(from) && s.equals(viewer.filePath());
            });
            if (ok[0]) return;
            Thread.sleep(5);
        }
        h.say("! the file did not change from " + from);
    }

    /** Real keystrokes to the focus owner: {@code |} is Enter, {@code ^} is Shift+Enter, {@code ~} is Esc. */
    private void type(String text) throws Exception {
        Robot robot = new Robot();
        robot.setAutoDelay(12);
        for (char ch : text.toCharArray()) {
            if (ch == '|' || ch == '^') {
                if (ch == '^') robot.keyPress(KeyEvent.VK_SHIFT);
                robot.keyPress(KeyEvent.VK_ENTER);
                robot.keyRelease(KeyEvent.VK_ENTER);
                if (ch == '^') robot.keyRelease(KeyEvent.VK_SHIFT);
                continue;
            }
            if (ch == '~') {
                robot.keyPress(KeyEvent.VK_ESCAPE);
                robot.keyRelease(KeyEvent.VK_ESCAPE);
                continue;
            }
            int code = KeyEvent.getExtendedKeyCodeForChar(ch);
            boolean shift = Character.isUpperCase(ch) || "?!:".indexOf(ch) >= 0;
            if (ch == '?') code = KeyEvent.VK_SLASH;
            if (ch == '!') code = KeyEvent.VK_1;
            if (ch == ':') code = KeyEvent.VK_SEMICOLON;
            if (shift) robot.keyPress(KeyEvent.VK_SHIFT);
            robot.keyPress(code);
            robot.keyRelease(code);
            if (shift) robot.keyRelease(KeyEvent.VK_SHIFT);
        }
        Thread.sleep(250);
    }

    /**
     * A key with modifiers, as {@link KeyStroke#getKeyStroke(String)} reads it ("meta 0", "shift meta F12"), posted to
     * the focus owner through the IDE's event queue: the keymap, the promoters and the actions run as for a real key.
     */
    private void key(String stroke) throws Exception {
        KeyStroke ks = KeyStroke.getKeyStroke(stroke);
        if (ks == null) {
            h.say("! no such key " + stroke);
            return;
        }
        h.onEdt(() -> {
            Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            if (owner == null) owner = WindowManager.getInstance().getFrame(h.project());
            long now = System.currentTimeMillis();
            var q = Toolkit.getDefaultToolkit().getSystemEventQueue();
            q.postEvent(new KeyEvent(owner, KeyEvent.KEY_PRESSED, now, ks.getModifiers(), ks.getKeyCode(), KeyEvent.CHAR_UNDEFINED));
            q.postEvent(new KeyEvent(owner, KeyEvent.KEY_RELEASED, now + 5, ks.getModifiers(), ks.getKeyCode(), KeyEvent.CHAR_UNDEFINED));
            h.say("key " + stroke + " to " + owner.getClass().getSimpleName());
        });
        Thread.sleep(400);
    }

    private Map<String, Object> state() {
        Map<String, Object> m = new LinkedHashMap<>();
        if (viewer == null) {
            m.put("viewer", "closed");
            m.put("editors left", EditorFactory.getInstance().getAllEditors().length - editorsBefore);
            return m;
        }
        m.put("file", viewer.filePath());
        m.put("place", (viewer.fileIndex() + 1) + "/" + viewer.fileCount());
        m.put("source", viewer.sourceKey());
        m.put("change", viewer.panes().change() + 1 + "/" + (viewer.panes().model() == null ? 0 : viewer.panes().model().changes.size()));
        m.put("tree open", viewer.tree().isVisible());
        m.put("full screen", viewer.fullScreen());
        m.put("font", viewer.panes().fontSize());
        m.put("numbers", viewer.panes().lineNumbers());
        m.put("imports open", viewer.panes().importsOpen());
        m.put("conversations", viewer.conversationAnchors());
        Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        m.put("focus", owner == null ? "none" : owner.getClass().getSimpleName() + (owner instanceof JComponent j && SwingUtilities.isDescendingFrom(j, viewer.body()) ? " in viewer" : ""));
        List<String> open = new ArrayList<>();
        ToolWindowManager twm = ToolWindowManager.getInstance(h.project());
        for (String id : twm.getToolWindowIds()) {
            ToolWindow t = twm.getToolWindow(id);
            if (t != null && t.isVisible()) open.add(id);
        }
        m.put("tool windows open", open);
        var sel = FileEditorManager.getInstance(h.project()).getSelectedFiles();
        m.put("selected tab", sel.length == 0 ? "" : sel[0].getName());
        EditorEx right = viewer.panes().editor(Side.RIGHT);
        if (right != null) {
            m.put("right caret", (right.getCaretModel().getLogicalPosition().line + 1) + ":" + right.getCaretModel().getLogicalPosition().column);
            m.put("lookup", LookupManager.getActiveLookup(right) != null);
            m.put("right scroll y", right.getScrollingModel().getVisibleArea().y);
            m.put("right top line", right.xyToLogicalPosition(right.getScrollingModel().getVisibleArea().getLocation()).line + 1);
            m.put("right writable", right.getDocument().isWritable() && !right.isViewer());
        }
        m.put("data key", DataManager.getInstance().getDataContext(owner).getData(DiffViewer.KEY) != null);
        m.put("last events", new ArrayList<>(h.events().subList(Math.max(0, h.events().size() - 4), h.events().size())));
        return m;
    }

    private Map<String, Object> measure() {
        Map<String, Object> m = new LinkedHashMap<>();
        JComponent body = viewer.body();
        m.put("viewer", body.getWidth() + "x" + body.getHeight());
        m.put("bar px", viewer.bar().isVisible() ? viewer.bar().getHeight() : 0);
        EditorEx l = viewer.panes().editor(Side.LEFT), r = viewer.panes().editor(Side.RIGHT);
        if (l != null && r != null) {
            Rectangle lb = SwingUtilities.convertRectangle(l.getComponent().getParent(), l.getComponent().getBounds(), body);
            Rectangle rb = SwingUtilities.convertRectangle(r.getComponent().getParent(), r.getComponent().getBounds(), body);
            m.put("gap px", rb.x - (lb.x + lb.width));
        }
        long code = 0;
        for (EditorEx ed : new EditorEx[]{l, r}) {
            if (ed == null) continue;
            Rectangle v = ed.getScrollPane().getViewport().getBounds();
            code += (long) v.width * v.height;
        }
        m.put("code share %", Math.round(1000.0 * code / ((long) body.getWidth() * body.getHeight())) / 10.0);
        for (Side side : Side.values()) {
            EditorEx ed = viewer.panes().editor(side);
            if (ed == null) continue;
            var sp = ed.getScrollPane();
            m.put("parts " + side, "pane " + sp.getWidth() + "x" + sp.getHeight() + ", viewport " + sp.getViewport().getBounds()
                + ", gutter " + (sp.getRowHeader() == null ? 0 : sp.getRowHeader().getWidth())
                + ", hbar " + (sp.getHorizontalScrollBar().isVisible() ? sp.getHorizontalScrollBar().getBounds() + (sp.getHorizontalScrollBar().isOpaque() ? " opaque" : " over") : "none")
                + ", gutter parts " + gutterParts(ed)
                + ", vbar " + (sp.getVerticalScrollBar().isVisible() ? sp.getVerticalScrollBar().getBounds() + (sp.getVerticalScrollBar().isOpaque() ? " opaque" : " over") : "none"));
        }
        JFrame f = WindowManager.getInstance().getFrame(h.project());
        Rectangle onScreen = new Rectangle(body.getLocationOnScreen(), body.getSize());
        Rectangle frameContent = new Rectangle(f.getRootPane().getLocationOnScreen(), f.getRootPane().getSize());
        m.put("viewer covers the window", onScreen.equals(frameContent));
        m.put("frame", f.getWidth() + "x" + f.getHeight());
        return m;
    }
}
