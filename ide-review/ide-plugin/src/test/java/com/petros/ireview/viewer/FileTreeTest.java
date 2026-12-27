package com.petros.ireview.viewer;

import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The tree of changed files, driven by its keys with no IDE running. */
class FileTreeTest {

    private static final class Host implements FileTree.Host<StandIn.File> {
        final Set<String> seen = new HashSet<>();
        final List<String> calls = new ArrayList<>();
        @Override public boolean seen(StandIn.File f) { return seen.contains(f.path()); }
        @Override public boolean talked(StandIn.File f) { return f.path().endsWith("Cart.java"); }
        @Override public void open(StandIn.File f) { calls.add("open " + f.path()); }
        @Override public void dismiss() { calls.add("dismiss"); }
    }

    private final Host host = new Host();
    private final FileTree.Memory memory = FileTree.Memory.inMemory();

    private FileTree<StandIn.File> tree() {
        FileTree<StandIn.File> t = new FileTree<>("acme", host, memory, () -> StandIn.palette(false), (name, kind) -> new EmptyIcon());
        t.setFiles(StandIn.files());
        return t;
    }

    @Test void nextAndPreviousFileGoDownTheTree() {
        FileTree<StandIn.File> t = tree();
        List<String> order = t.order().stream().map(StandIn.File::path).toList();
        assertEquals(List.of("build.gradle.kts", "README.md"), order.subList(1, 3), "the root module comes first, its folders before its files");
        assertEquals("ui/src/components/basket.ts", order.get(0));
        assertEquals("shop/src/main/java/com/acme/shop/legacy/OldPay.java", order.get(3));
        StandIn.File first = t.order().get(0), second = t.order().get(1);
        assertSame(second, t.next(first));
        assertSame(first, t.previous(second));
        assertNull(t.previous(first));
        assertNull(t.next(t.order().get(t.order().size() - 1)));
    }

    @Test void theRowsAreModulesJoinedFoldersAndFiles() {
        List<String> rows = tree().rows().stream().map(r -> "  ".repeat(r.depth()) + r.name()).toList();
        assertEquals(List.of(
            "acme", "  ui/src/components", "    basket.ts", "  build.gradle.kts", "  README.md",
            "shop.main", "  java/com/acme/shop", "    legacy", "      OldPay.java", "    pay", "      Gateway.java", "      Status.java",
            "    Cart.java", "    Checkout.java", "    Price.java", "  resources", "    application.yaml",
            "shop.test", "  java/com/acme/shop", "    CartTest.java"), rows);
    }

    @Test void leftClosesAFolderRightOpensItAndBothAreKept() {
        FileTree<StandIn.File> t = tree();
        select(t, "pay");
        press(t, KeyEvent.VK_LEFT);
        assertFalse(names(t).contains("Gateway.java"));
        assertEquals("pay", t.listView().getSelectedValue().name(), "the folder stays selected");
        FileTree<StandIn.File> again = new FileTree<>("acme", host, memory, () -> StandIn.palette(false), (n, k) -> new EmptyIcon());
        again.setFiles(StandIn.files());
        assertFalse(names(again).contains("Gateway.java"), "a closed folder stays closed in the next tree");
        select(again, "pay");
        press(again, KeyEvent.VK_RIGHT);
        assertTrue(names(again).contains("Gateway.java"));
    }

    @Test void leftOnAFileGoesToItsFolder() {
        FileTree<StandIn.File> t = tree();
        select(t, "Gateway.java");
        press(t, KeyEvent.VK_LEFT);
        assertEquals("pay", t.listView().getSelectedValue().name());
    }

    @Test void enterOpensAFileAndClosesAFolderEscCloses() {
        FileTree<StandIn.File> t = tree();
        select(t, "Cart.java");
        press(t, KeyEvent.VK_ENTER);
        select(t, "legacy");
        press(t, KeyEvent.VK_ENTER);
        assertFalse(names(t).contains("OldPay.java"));
        press(t, KeyEvent.VK_ESCAPE);
        assertEquals(List.of("open shop/src/main/java/com/acme/shop/Cart.java", "dismiss"), host.calls);
    }

    @Test void typingFiltersAndEscClearsTheFilterFirst() {
        FileTree<StandIn.File> t = tree();
        type(t, "gat");
        assertEquals("gat", t.filter());
        assertEquals(List.of("shop.main", "java/com/acme/shop", "pay", "Gateway.java"), names(t));
        assertEquals("Gateway.java", t.listView().getSelectedValue().name(), "the first file found is selected, so Enter opens it");
        press(t, KeyEvent.VK_BACK_SPACE);
        assertEquals("ga", t.filter());
        press(t, KeyEvent.VK_ESCAPE);
        assertEquals("", t.filter());
        assertTrue(host.calls.isEmpty(), "the first Esc only clears the filter");
        assertEquals(20, t.rows().size());
    }

    @Test void revealingAFileOpensTheFoldersAroundIt() {
        FileTree<StandIn.File> t = tree();
        select(t, "shop.main");
        press(t, KeyEvent.VK_LEFT);
        assertFalse(names(t).contains("Gateway.java"));
        StandIn.File gateway = t.order().stream().filter(f -> f.path().endsWith("Gateway.java")).findFirst().orElseThrow();
        t.reveal(gateway);
        assertTrue(names(t).contains("Gateway.java"));
        assertSame(gateway, t.listView().getSelectedValue().leaf().file());
        assertFalse(memory.closed().contains("shop/src/main/"), "the opened folder is kept open");
    }

    @Test void theTreeNeverTakesTheWholeCode() {
        assertEquals(640, FileTree.widthFor(2000));
        assertEquals(570, FileTree.widthFor(600));
    }

    @Test void itPaintsEveryKindOfRow() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            FileTree<StandIn.File> t = tree();
            host.seen.add("README.md");
            t.refresh(t.order().get(4));
            t.setSize(640, 600);
            t.doLayout();
            java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(640, 600, java.awt.image.BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D g = image.createGraphics();
            t.listView().setSize(640, 600);
            t.listView().paint(g);
            g.dispose();
        });
    }

    private static List<String> names(FileTree<StandIn.File> t) {
        return t.rows().stream().map(FileTree.Row::name).toList();
    }

    private static void select(FileTree<StandIn.File> t, String name) {
        List<String> n = names(t);
        assertTrue(n.contains(name), name + " in " + n);
        t.listView().setSelectedIndex(n.indexOf(name));
    }

    private static void press(FileTree<StandIn.File> t, int key) {
        JComponent l = t.listView();
        for (var k : l.getKeyListeners()) k.keyPressed(new KeyEvent(l, KeyEvent.KEY_PRESSED, 0, 0, key, KeyEvent.CHAR_UNDEFINED));
    }

    private static void type(FileTree<StandIn.File> t, String text) {
        JComponent l = t.listView();
        for (char c : text.toCharArray()) for (var k : l.getKeyListeners()) k.keyTyped(new KeyEvent(l, KeyEvent.KEY_TYPED, 0, 0, KeyEvent.VK_UNDEFINED, c));
    }

    private static final class EmptyIcon implements Icon {
        @Override public void paintIcon(java.awt.Component c, java.awt.Graphics g, int x, int y) {}
        @Override public int getIconWidth() { return 16; }
        @Override public int getIconHeight() { return 16; }
    }
}
