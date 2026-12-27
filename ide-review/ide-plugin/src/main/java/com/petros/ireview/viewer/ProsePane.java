package com.petros.ireview.viewer;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.ui.components.JBHtmlPane;
import com.intellij.ui.components.JBHtmlPaneConfiguration;
import com.intellij.ui.components.JBHtmlPaneStyleConfiguration;
import com.intellij.util.ui.JBUI;

import javax.swing.*;
import javax.swing.event.HyperlinkEvent;
import javax.swing.text.html.HTMLEditorKit;
import java.awt.*;
import java.util.function.Consumer;

/**
 * Prose of a message in the IDE's HTML pane: selectable, never editable, links that call back. Its HTML comes from
 * {@link MessageParts}, which has already turned any HTML of the message into text.
 */
final class ProsePane {

    private ProsePane() {}

    static JEditorPane create(String html, Palette p, Font text, Font code, Consumer<String> links) {
        String css = css(p, text, code);
        JEditorPane pane;
        if (ApplicationManager.getApplication() != null) {
            JBHtmlPaneStyleConfiguration style = JBHtmlPaneStyleConfiguration.builder().build();
            pane = new JBHtmlPane(style, JBHtmlPaneConfiguration.builder().customStyleSheet(css).build());
        } else {
            pane = new JEditorPane();
            HTMLEditorKit kit = new HTMLEditorKit();
            kit.getStyleSheet().addRule(css);
            pane.setEditorKit(kit);
        }
        pane.setEditable(false);
        pane.setOpaque(false);
        pane.setBorder(JBUI.Borders.empty());
        pane.setFont(text);
        pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
        // The IDE's pane draws <code> at its own size, over any style sheet, so inline code is a span of the same look. Its size is
        // in pt, the one unit the pane does not convert.
        String sized = html.replace("<code>", "<span class=\"code\">&#160;").replace("</code>", "&#160;</span>");
        pane.setText("<html><body>" + sized + "</body></html>");
        pane.setCaretPosition(0);
        pane.addHyperlinkListener(e -> {
            if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED && e.getDescription() != null) links.accept(e.getDescription());
        });
        return pane;
    }

    /** Sizes follow the web page's: 14 px text, headings a little larger, code in the editor's font. */
    static String css(Palette p, Font text, Font code) {
        String ink = ViewerBar.hex(p.ink()), dim = ViewerBar.hex(p.dim()), line = ViewerBar.hex(p.line()), accent = ViewerBar.hex(p.accent());
        String codeGround = ViewerBar.hex(Palette.mix(p.ink(), p.lift(), 0.09));
        int size = text.getSize();
        return "body { font-family: '" + text.getFamily() + "'; font-size: " + size + "px; color: " + ink + "; margin: 0; }"
            + " p { margin: 0 0 8px 0; }"
            + " h3 { font-size: " + (size + 2) + "px; font-weight: bold; margin: 12px 0 4px 0; }"
            + " h4, h5, h6 { font-size: " + size + "px; font-weight: bold; margin: 12px 0 4px 0; }"
            + " ul, ol { margin: 0 0 8px 22px; padding: 0; } ul li, ol li, li { margin: 0 0 3px 0; padding: 0; } li p { margin: 0 0 3px 0; }"
            + " li ul, li ol { margin-bottom: 0; }"
            + " blockquote { margin: 0 0 8px 0; padding-left: 12px; border-left: 3px solid " + line + "; color: " + dim + "; }"
            + " span.code { font-family: '" + code.getFamily() + "'; font-size: " + size + "pt; background-color: " + codeGround + "; }"
            + " a { color: " + accent + "; text-decoration: none; } a span.code { color: " + accent + "; }"
            + " table { border: 1px solid " + line + "; margin: 0 0 8px 0; }"
            + " th { text-align: left; font-weight: bold; color: " + dim + "; padding: 5px 12px; background-color: " + ViewerBar.hex(p.ground()) + "; }"
            + " td { padding: 5px 12px; border-top: 1px solid " + line + "; vertical-align: top; }"
            + " hr { border: 0; border-top: 1px solid " + line + "; }";
    }
}
