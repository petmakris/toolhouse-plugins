package com.petros.ireview.viewer;

import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The viewer's bar, laid out and pressed with no IDE running. */
class ViewerBarTest {

    private static final String FOLDER = "shop-service/src/main/java/com/acme/shop/checkout/payment/providers/card/internal";

    private static final class Recorder implements ViewerBar.Handler {
        final List<String> calls = new ArrayList<>();
        @Override public void run(ViewerBar.Control c) { calls.add(c.name()); }
        @Override public void numbers(boolean on) { calls.add("numbers " + on); }
        @Override public String key(ViewerBar.Control c) { return c.key == null ? "" : c.key; }
        @Override public void view(boolean unstaged) { calls.add("view " + (unstaged ? "unstaged" : "all")); }
    }

    private final Recorder recorder = new Recorder();

    private ViewerBar bar(int width) {
        ViewerBar bar = new ViewerBar(recorder, () -> StandIn.palette(true));
        bar.setFile("CheckoutService.java", FOLDER, 6, 81, 40, 18);
        bar.setChange(0, 5);
        bar.setSource(ViewerBar.Source.live(true));
        bar.setSize(width, bar.getPreferredSize().height);
        bar.doLayout();
        return bar;
    }

    @Test void itIsOneRowOf28PixelsAtMost() {
        assertTrue(bar(1600).getPreferredSize().height <= 28);
    }

    @Test void aWideBarShowsTheWholeFolder() {
        assertEquals("CheckoutService.java  " + FOLDER, bar(1600).shownName());
    }

    @Test void at900PixelsTheFolderIsCutAtItsStartAndTheNameStaysWhole() {
        String shown = bar(900).shownName();
        assertTrue(shown.startsWith("CheckoutService.java  \u2026"), shown);
        assertTrue(shown.endsWith("card/internal"), shown);
    }

    @Test void narrowingCutsTheFolderThenDropsItThenCutsTheName() {
        int last = 0;
        List<Integer> seen = new ArrayList<>();
        for (int width = 1600; width >= 300; width -= 5) {
            ViewerBar bar = bar(width);
            String shown = bar.shownName();
            int state = shown.equals("CheckoutService.java  " + FOLDER) ? 0 : shown.startsWith("CheckoutService.java  \u2026") ? 1
                : shown.equals("CheckoutService.java") ? 2 : 3;
            assertTrue(state >= last, width + " px: " + shown);
            last = state;
            if (!seen.contains(state)) seen.add(state);
            for (Component c : bar.getComponents()) {
                if (bar.getMinimumSize().width <= width) assertTrue(c.getX() >= 0 && c.getX() + c.getWidth() <= width, width + " px: nothing leaves the bar: " + c);
            }
        }
        assertEquals(List.of(0, 1, 2, 3), seen);
    }

    @Test void thePlacesReadOneOfTotal() {
        ViewerBar bar = bar(1200);
        assertEquals("7/81", bar.placeText());
        assertEquals("1/5", bar.changeText());
        bar.setChange(-1, 5);
        assertEquals("0/5", bar.changeText());
    }

    @Test void theArrowThatLeadsNowhereIsOff() {
        ViewerBar bar = bar(1200);
        bar.setFile("A.java", "x", 0, 3, 1, 1);
        assertFalse(bar.button(ViewerBar.Control.PREVIOUS_FILE).isEnabled());
        assertTrue(bar.button(ViewerBar.Control.NEXT_FILE).isEnabled());
        bar.setFile("C.java", "x", 2, 3, 1, 1);
        assertFalse(bar.button(ViewerBar.Control.NEXT_FILE).isEnabled());
        bar.button(ViewerBar.Control.NEXT_FILE).click();
        bar.button(ViewerBar.Control.PREVIOUS_FILE).click();
        bar.button(ViewerBar.Control.SEEN).click();
        assertEquals(List.of("PREVIOUS_FILE", "SEEN"), recorder.calls);
    }

    @Test void everyButtonSaysWhatItDoesAndItsKey() {
        ViewerBar bar = bar(1200);
        assertEquals("Next change (meta alt DOWN)", bar.button(ViewerBar.Control.NEXT_CHANGE).getToolTipText());
        assertEquals("Files (meta 0)", bar.button(ViewerBar.Control.FILES).getToolTipText());
        assertEquals("Settings", bar.button(ViewerBar.Control.SETTINGS).getToolTipText());
        assertEquals("Viewed, next file", bar.button(ViewerBar.Control.SEEN).getToolTipText());
        for (ViewerBar.Control c : ViewerBar.Control.values()) {
            BarButton b = bar.button(c);
            if (b != null) assertTrue(b.getToolTipText().startsWith(c.title), c.name());
        }
    }

    @Test void seenAndFullScreenShowTheirState() {
        ViewerBar bar = bar(1200);
        bar.setSeen(true);
        bar.setFull(true);
        assertTrue(bar.button(ViewerBar.Control.SEEN).isOn());
        assertTrue(bar.button(ViewerBar.Control.FULL).isOn());
        bar.setFull(false);
        assertFalse(bar.button(ViewerBar.Control.FULL).isOn());
    }

    @Test void aHiddenFileHasNoPlaceAmongTheListedOnes() {
        ViewerBar bar = bar(1200);
        bar.setFile("ATest.java", "x", -1, 46, 1, 1);
        assertEquals("\u2013/46", bar.placeText());
        bar.setMoves(false, true);
        assertFalse(bar.button(ViewerBar.Control.PREVIOUS_FILE).isEnabled());
        assertTrue(bar.button(ViewerBar.Control.NEXT_FILE).isEnabled());
    }

    @Test void theViewsShowOnlyWhenTheSourceHasBothAndEachCountsItsFiles() {
        ViewerBar bar = bar(1600);
        assertFalse(bar.viewChip(false).isVisible());
        bar.setViews(true, 72, 27, false);
        assertTrue(bar.viewChip(true).isVisible());
        assertEquals("All 72", bar.viewChip(false).text());
        assertEquals("Unstaged 27", bar.viewChip(true).text());
        assertTrue(bar.viewChip(false).isOn());
        bar.viewChip(true).click();
        assertEquals(List.of("view unstaged"), recorder.calls);
        bar.doLayout();
        for (Component c : bar.getComponents()) assertTrue(c.getX() >= 0 && c.getX() + c.getWidth() <= 1600, "nothing leaves the bar: " + c);
    }
}
