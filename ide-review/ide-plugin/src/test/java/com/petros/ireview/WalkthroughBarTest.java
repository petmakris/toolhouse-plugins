package com.petros.ireview;

import com.intellij.icons.AllIcons;
import com.intellij.ui.JBColor;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The Walkthrough panel's bottom bar, built and painted without an IDE. */
class WalkthroughBarTest {

    // Without an icon manager every AllIcons field is an empty stand-in. It has
    // to be there before AllIcons loads, so the PNGs show the icons only when
    // this class runs first (./gradlew test --tests '*WalkthroughBarTest').
    static {
        try {
            com.intellij.ui.IconManager.Companion.activate(new com.intellij.ui.icons.CoreIconManager());
            com.intellij.openapi.util.IconLoader.activate();
        } catch (Throwable ignored) {
            // The bar is still built and painted, with empty icons.
        }
    }

    private static final class Recorder implements WalkthroughBar.Handler {
        final List<String> calls = new ArrayList<>();
        @Override public void back() { calls.add("back"); }
        @Override public void next() { calls.add("next"); }
        @Override public void ask(String text) { calls.add("ask:" + text); }
        @Override public void copy() { calls.add("copy"); }
        @Override public void dismiss() { calls.add("dismiss"); }
    }

    @Test void thePositionReadsStepOfTotal() {
        assertEquals("2 / 6", WalkthroughBar.positionText(1, 6));
        assertEquals("", WalkthroughBar.positionText(0, 0));
    }

    @Test void theArrowThatLeadsNowhereIsDisabled() {
        WalkthroughBar bar = new WalkthroughBar(new Recorder());
        bar.setPosition(0, 3);
        assertFalse(bar.backButton().isEnabled());
        assertTrue(bar.nextButton().isEnabled());
        bar.setPosition(2, 3);
        assertTrue(bar.backButton().isEnabled());
        assertFalse(bar.nextButton().isEnabled());
        bar.setPosition(0, 1);
        assertFalse(bar.backButton().isEnabled());
        assertFalse(bar.nextButton().isEnabled());
        assertTrue(bar.copyButton().isEnabled());
    }

    @Test void withoutATourNothingInTheRowCanBePressed() {
        Recorder r = new Recorder();
        WalkthroughBar bar = new WalkthroughBar(r);
        bar.setPosition(0, 0);
        for (WalkthroughBar.IconButton b : List.of(bar.backButton(), bar.nextButton(), bar.copyButton(), bar.dismissButton())) {
            assertFalse(b.isEnabled());
            b.click();
        }
        assertTrue(r.calls.isEmpty());
        assertEquals("", bar.positionText());
    }

    @Test void eachButtonDoesItsOwnThing() {
        Recorder r = new Recorder();
        WalkthroughBar bar = new WalkthroughBar(r);
        bar.setPosition(1, 3);
        bar.backButton().click();
        bar.nextButton().click();
        bar.dismissButton().click();
        assertEquals(List.of("back", "next", "dismiss"), r.calls);
    }

    @Test void copyShowsATickAfterCopying() {
        Recorder r = new Recorder();
        WalkthroughBar bar = new WalkthroughBar(r);
        bar.setPosition(0, 2);
        assertSame(AllIcons.Actions.Copy, bar.copyButton().icon());
        bar.copyButton().click();
        assertEquals(List.of("copy"), r.calls);
        assertSame(AllIcons.Actions.Checked, bar.copyButton().icon());
    }

    @Test void enterSendsTheTrimmedQuestionAndNeverAnEmptyOne() {
        Recorder r = new Recorder();
        WalkthroughBar bar = new WalkthroughBar(r);
        bar.askField().setText("   ");
        bar.askField().postActionEvent();
        bar.askField().setText("  why here?  ");
        bar.askField().postActionEvent();
        assertEquals(List.of("ask:why here?"), r.calls);
    }

    @Test void theFieldSaysWhatItIsFor() {
        assertEquals("Ask about this step", new WalkthroughBar(new Recorder()).askField().getEmptyText().getText());
    }

    @Test void copiedTextIsTheTitleThenEachBlockShown() {
        assertEquals("Charge once\n\nThe key is checked first.\n\nYou · Why?\n\nBecause.",
            WalkthroughPanel.stepText(" Charge once ", List.of("The key is checked first.\n", "You · Why?", "", "Because.")));
        assertEquals("Charge once", WalkthroughPanel.stepText("Charge once", List.of(" ")));
    }

    @Test void theStepTextIsSelectableAndCopiedByTheIdesCopyKey() throws Exception {
        String src = Files.readString(Path.of("src/main/java/com/petros/ireview/WalkthroughPanel.java"));
        assertTrue(src.contains("JEditorPane pane = new CopyablePane()"));
        assertTrue(src.contains("if (c instanceof JEditorPane) return;"), "a row's click handler must stay off the text");
    }

    @Test void noStepControlLivesInTheEditorAnyMore() {
        for (String gone : List.of("WalkthroughHud", "WalkthroughInlay")) {
            assertFalse(Files.exists(Path.of("src/main/java/com/petros/ireview/" + gone + ".java")), gone);
        }
    }

    /**
     * Paints the bar in the light and the dark colours. With WALKTHROUGH_BAR_PNG
     * set to a folder it also writes walkthrough-bar-light.png and -dark.png
     * there. No IDE runs here, so the theme is a stand-in: the New UI's colours
     * put into UIManager by hand.
     */
    @Test void itPaintsInLightAndInDark() throws Exception {
        String out = System.getenv("WALKTHROUGH_BAR_PNG");
        for (boolean dark : new boolean[] {false, true}) {
            BufferedImage image = paint(dark);
            assertTrue(image.getWidth() > 0 && image.getHeight() > 0);
            if (out != null && !out.isBlank()) {
                ImageIO.write(image, "png", new File(out, "walkthrough-bar-" + (dark ? "dark" : "light") + ".png"));
            }
        }
    }

    private static BufferedImage paint(boolean dark) throws Exception {
        BufferedImage[] result = new BufferedImage[1];
        SwingUtilities.invokeAndWait(() -> {
            standInTheme(dark);
            Recorder r = new Recorder();
            WalkthroughBar midTour = new WalkthroughBar(r);
            midTour.setPosition(1, 6);
            midTour.setAskEnabled(true);
            midTour.setStatus("", false);

            WalkthroughBar firstStep = new WalkthroughBar(r);
            firstStep.setPosition(0, 6);
            firstStep.setAskEnabled(true);
            firstStep.askField().setText("Why is the key checked before the charge?");
            firstStep.copyButton().click();
            firstStep.setStatus(DaemonSessionClient.NOT_LISTENING, false);

            WalkthroughBar ended = new WalkthroughBar(r);
            ended.setPosition(5, 6);
            ended.setAskEnabled(false);
            ended.setStatus("Not sent: the daemon is not running", true);

            JPanel sheet = new JPanel();
            sheet.setLayout(new BoxLayout(sheet, BoxLayout.Y_AXIS));
            sheet.setBackground(UIManager.getColor("Panel.background"));
            for (WalkthroughBar bar : List.of(midTour, firstStep, ended)) {
                bar.setBackground(UIManager.getColor("Panel.background"));
                sheet.add(Box.createVerticalStrut(28));
                bar.setAlignmentX(Component.LEFT_ALIGNMENT);
                bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, bar.getPreferredSize().height));
                sheet.add(bar);
            }
            sheet.add(Box.createVerticalStrut(28));
            int width = 380;
            sheet.setSize(width, sheet.getPreferredSize().height);
            layoutAll(sheet);
            sheet.setSize(width, sheet.getPreferredSize().height);
            layoutAll(sheet);

            int scale = 2;
            BufferedImage image = new BufferedImage(width * scale, sheet.getHeight() * scale, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            g.scale(scale, scale);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            sheet.printAll(g);
            g.dispose();
            result[0] = image;
        });
        return result[0];
    }

    private static void layoutAll(Component c) {
        c.doLayout();
        if (c instanceof Container container) {
            for (Component child : container.getComponents()) layoutAll(child);
        }
    }

    private static void standInTheme(boolean dark) {
        JBColor.setDark(dark);
        UIManager.getDefaults().put("ui.theme.is.dark", dark);
        UIManager.getLookAndFeelDefaults().put("ui.theme.is.dark", dark);
        com.intellij.openapi.util.IconLoader.setUseDarkIcons(dark);
        com.intellij.openapi.util.IconLoader.clearCache();
        UIDefaults d = UIManager.getDefaults();
        put(d, dark, "Panel.background", 0xF7F8FA, 0x2B2D30);
        put(d, dark, "Label.foreground", 0x000000, 0xDFE1E5);
        put(d, dark, "Label.disabledForeground", 0xA8ADBD, 0x6F737A);
        put(d, dark, "Label.infoForeground", 0x6C707E, 0x868A91);
        put(d, dark, "TextField.background", 0xFFFFFF, 0x2B2D30);
        put(d, dark, "TextField.foreground", 0x000000, 0xDFE1E5);
        put(d, dark, "TextField.inactiveForeground", 0xA8ADBD, 0x6F737A);
        put(d, dark, "TextField.caretForeground", 0x000000, 0xDFE1E5);
        put(d, dark, "Component.borderColor", 0xC9CCD6, 0x4E5157);
        put(d, dark, "Component.disabledBorderColor", 0xEBECF0, 0x393B40);
        put(d, dark, "Component.infoForeground", 0x818594, 0x868A91);
        put(d, dark, "Component.focusColor", 0x3574F0, 0x3574F0);
        put(d, dark, "Borders.color", 0xEBECF0, 0x1E1F22);
        put(d, dark, "Separator.separatorColor", 0xEBECF0, 0x1E1F22);
        put(d, dark, "ActionButton.hoverBackground", 0xEBECF0, 0x393B40);
        put(d, dark, "ActionButton.pressedBackground", 0xDFE1E5, 0x43454A);
        d.put("Label.font", new Font("SansSerif", Font.PLAIN, 13));
        d.put("TextField.font", new Font("SansSerif", Font.PLAIN, 13));
    }

    private static void put(UIDefaults d, boolean dark, String key, int light, int darkRgb) {
        d.put(key, new Color(dark ? darkRgb : light));
    }
}
