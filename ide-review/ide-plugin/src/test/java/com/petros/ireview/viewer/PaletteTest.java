package com.petros.ireview.viewer;

import org.junit.jupiter.api.Test;

import java.awt.Color;

import static org.junit.jupiter.api.Assertions.*;

/** Every text colour reads at 4.5:1 on its ground, light and dark. */
class PaletteTest {

    @Test void theRatioIsWcags() {
        assertEquals(21, Palette.contrast(Color.BLACK, Color.WHITE), 0.01);
        assertEquals(1, Palette.contrast(Color.GRAY, Color.GRAY), 0.001);
    }

    @Test void aColourThatReadsIsKeptAndOneThatDoesNotMovesUntilItDoes() {
        assertEquals(Color.BLACK, Palette.readable(Color.BLACK, Color.WHITE, false));
        Color faint = new Color(0x9A9A9A);
        Color fixed = Palette.readable(faint, Color.WHITE, false);
        assertTrue(Palette.contrast(fixed, Color.WHITE) >= 4.5);
        assertTrue(fixed.getRed() < faint.getRed(), "darker on a light ground");
        Color onDark = Palette.readable(new Color(0x404040), new Color(0x1E1F22), true);
        assertTrue(onDark.getRed() > 0x40 && Palette.contrast(onDark, new Color(0x1E1F22)) >= 4.5);
    }

    @Test void everyTextColourReadsOnItsGround() {
        for (boolean dark : new boolean[] {false, true}) {
            Palette p = StandIn.palette(dark);
            assertTrue(Palette.contrast(p.ink(), p.ground()) >= 4.5, "ink");
            for (Color c : new Color[] {p.dim(), p.accent(), p.plus(), p.minus()}) assertTrue(Palette.contrast(c, p.lift()) >= 4.5, c.toString());
            assertTrue(Palette.contrast(p.sendInk(), p.send()) >= 4.5, "send");
            assertTrue(Palette.contrast(p.on(new Color(0x808080), p.add()), p.add()) >= 4.5, "code on an added line");
        }
    }
}
