package com.petros.ireview.viewer;

import com.intellij.openapi.diff.DiffColors;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.vcs.FileStatus;
import com.intellij.ui.JBColor;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.NamedColorUtil;
import com.intellij.util.ui.UIUtil;

import java.awt.Color;

/** The {@link Palette} of the IDE as it is now: its theme for the panels, its editor scheme for code and changed lines. */
public final class IdePalette {

    private IdePalette() {}

    public static Palette current() {
        EditorColorsScheme scheme = EditorColorsManager.getInstance().getGlobalScheme();
        Color ground = scheme.getDefaultBackground();
        Color ink = scheme.getDefaultForeground();
        boolean dark = Palette.isDark(ground);
        Color lift = UIUtil.getPanelBackground();
        Color line = JBColor.border();
        Color dim = NamedColorUtil.getInactiveTextColor();
        Color accent = JBUI.CurrentTheme.Link.Foreground.ENABLED;
        Color plus = orElse(FileStatus.ADDED.getColor(), new JBColor(0x067D17, 0x73BD79));
        Color minus = NamedColorUtil.getErrorForeground();
        Color add = background(scheme, DiffColors.DIFF_INSERTED, Palette.mix(plus, ground, 0.18));
        Color del = background(scheme, DiffColors.DIFF_DELETED, Palette.mix(minus, ground, 0.18));
        Color send = JBUI.CurrentTheme.Button.defaultButtonColorStart();
        return Palette.of(dark, ground, ink, lift, line, dim, accent, plus, minus, add, del, send);
    }

    /** The colour of a changed file's name, as the IDE's own lists show it: added green, changed blue, removed grey. */
    public static Color statusColour(String status, Palette p) {
        FileStatus s = switch (status == null ? "" : status) {
            case "A", "R" -> FileStatus.ADDED;
            case "M", "T" -> FileStatus.MODIFIED;
            case "D" -> FileStatus.DELETED;
            default -> null;
        };
        Color c = s == null ? null : s.getColor();
        return Palette.readable(c == null ? p.ink() : c, p.lift(), p.dark());
    }

    private static Color background(EditorColorsScheme scheme, com.intellij.openapi.editor.colors.TextAttributesKey key, Color fallback) {
        TextAttributes a = scheme.getAttributes(key);
        return a != null && a.getBackgroundColor() != null ? a.getBackgroundColor() : fallback;
    }

    private static Color orElse(Color c, Color fallback) {
        return c == null ? fallback : c;
    }
}
