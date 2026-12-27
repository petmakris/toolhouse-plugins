package com.petros.ireview.viewer;

import org.commonmark.Extension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.Code;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.Heading;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.Image;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Link;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.NodeRenderer;
import org.commonmark.renderer.html.HtmlNodeRendererContext;
import org.commonmark.renderer.html.HtmlRenderer;
import org.commonmark.renderer.html.HtmlWriter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A message of a conversation, from Markdown to parts: prose as HTML, code blocks, and the choices that answer it. The
 * same rules as the web page's {@code static/prose.js}; {@link #fileOf} and {@link #fence} run
 * {@code skills/web_diff/tests/prose_cases.json} there and here. HTML in a message shows as its own text and never runs.
 * No IntelliJ imports.
 */
public final class MessageParts {

    /** The address of a file button in the HTML: {@code file:<index>:<line>}. */
    public static final String FILE_LINK = "file:";

    private static final List<Extension> EXTENSIONS = List.of(TablesExtension.create());
    private static final Parser PARSER = Parser.builder().extensions(EXTENSIONS).build();
    private static final Pattern FILE = Pattern.compile("^([A-Za-z0-9_@./-]{3,}?)(?::(\\d+)(?:-\\d+)?)?$");
    private static final Pattern SAFE_LINK = Pattern.compile("^(https?|mailto):.*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private MessageParts() {}

    public sealed interface Part permits Prose, CodeBlock, Choices {}

    /** Paragraphs, lists, tables, headings and quotes, as HTML for the IDE's HTML pane. */
    public record Prose(String html) implements Part {}

    /** A fenced block: its language, its text without diff marks, and a mark ("add", "del" or "") for each line when it was a diff. */
    public record CodeBlock(String lang, String text, List<String> marks) implements Part {}

    /** The short answers of a {@code choices} fence, each a button that sends itself. */
    public record Choices(List<String> options) implements Part {}

    /** A file of the diff named in an answer, and its line, 0 when none was given. */
    public record FileRef(int file, int line) {}

    /** {@code Name}, {@code Name.java}, {@code dir/Name.java} or any of them with {@code :line} is a file of this diff when exactly one matches. */
    public static FileRef fileOf(String text, List<String> paths) {
        Matcher m = FILE.matcher(text);
        if (!m.matches()) return null;
        String name = m.group(1);
        int hit = -1;
        for (int i = 0; i < paths.size(); i++) {
            String p = paths.get(i);
            String base = p.substring(p.lastIndexOf('/') + 1);
            if (p.equals(name) || p.endsWith("/" + name) || base.replaceFirst("\\.[A-Za-z0-9_]+$", "").equals(name)) {
                if (hit >= 0) return null;
                hit = i;
            }
        }
        return hit < 0 ? null : new FileRef(hit, m.group(2) == null ? 0 : Integer.parseInt(m.group(2)));
    }

    /** {@code ```diff java}: the marks leave the text, so the rest keeps its language's colours. */
    public static CodeBlock fence(String info, String text) {
        String[] words = (info == null ? "" : info.trim()).split("\\s+");
        String first = words.length > 0 ? words[0] : "", second = words.length > 1 ? words[1] : "";
        if (!first.equals("diff")) return new CodeBlock(first, text, List.of());
        List<String> lines = new ArrayList<>(), marks = new ArrayList<>();
        for (String l : text.split("\n", -1)) {
            if (l.startsWith("@@") || l.startsWith("---") || l.startsWith("+++")) continue;
            char c = l.isEmpty() ? 0 : l.charAt(0);
            marks.add(c == '+' ? "add" : c == '-' ? "del" : "");
            lines.add(c == '+' || c == '-' || c == ' ' ? l.substring(1) : l);
        }
        return new CodeBlock(second, String.join("\n", lines), List.copyOf(marks));
    }

    /**
     * The parts of one message. {@code paths} are the diff's files, so a name in backticks becomes a button;
     * {@code awaited} is false when the message is not the last answer, and then its choices are left out.
     */
    public static List<Part> parts(String markdown, List<String> paths, boolean awaited) {
        Node doc = PARSER.parse(markdown == null ? "" : markdown);
        HtmlRenderer html = renderer(paths);
        List<Part> out = new ArrayList<>();
        StringBuilder prose = new StringBuilder();
        for (Node n = doc.getFirstChild(); n != null; n = n.getNext()) {
            String info = null, literal = null;
            if (n instanceof FencedCodeBlock f) {
                info = f.getInfo();
                literal = f.getLiteral();
            } else if (n instanceof IndentedCodeBlock ic) {
                info = "";
                literal = ic.getLiteral();
            }
            if (literal == null) {
                prose.append(html.render(n));
                continue;
            }
            if (!prose.isEmpty()) out.add(new Prose(prose.toString().strip()));
            prose.setLength(0);
            literal = literal.endsWith("\n") ? literal.substring(0, literal.length() - 1) : literal;
            if ("choices".equals(info == null ? null : info.trim())) {
                List<String> options = Arrays.stream(literal.split("\n")).map(String::trim).filter(s -> !s.isEmpty()).toList();
                if (awaited && !options.isEmpty()) out.add(new Choices(options));
            } else {
                out.add(fence(info, literal));
            }
        }
        if (!prose.isEmpty()) out.add(new Prose(prose.toString().strip()));
        return out;
    }

    /** A message of the reader: its own words, as they were typed. */
    public static String plainHtml(String text) {
        return "<p>" + escape(text == null ? "" : text.strip()).replace("\n", "<br>") + "</p>";
    }

    static String escape(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            switch (c) {
                case '<' -> b.append("&lt;");
                case '>' -> b.append("&gt;");
                case '&' -> b.append("&amp;");
                case '"' -> b.append("&quot;");
                default -> b.append(c);
            }
        }
        return b.toString();
    }

    private static HtmlRenderer renderer(List<String> paths) {
        return HtmlRenderer.builder()
            .extensions(EXTENSIONS)
            .escapeHtml(true)
            .sanitizeUrls(true)
            .softbreak(" ")
            .nodeRendererFactory(c -> new Inline(c, paths))
            .build();
    }

    /** Names of the diff's files become buttons, a link goes only to the web or to mail, an image shows its words, headings start at h3. */
    private static final class Inline implements NodeRenderer {
        private final HtmlNodeRendererContext context;
        private final HtmlWriter out;
        private final List<String> paths;

        Inline(HtmlNodeRendererContext context, List<String> paths) {
            this.context = context;
            this.out = context.getWriter();
            this.paths = paths;
        }

        @Override public Set<Class<? extends Node>> getNodeTypes() {
            return Set.of(Code.class, Link.class, Image.class, Heading.class, HtmlInline.class, HtmlBlock.class);
        }

        @Override public void render(Node node) {
            switch (node) {
                case Code c -> {
                    FileRef to = fileOf(c.getLiteral(), paths);
                    if (to != null) {
                        Map<String, String> attrs = new LinkedHashMap<>();
                        attrs.put("href", FILE_LINK + to.file() + ":" + to.line());
                        attrs.put("title", paths.get(to.file()));
                        out.tag("a", attrs);
                    }
                    out.tag("code");
                    out.text(c.getLiteral());
                    out.tag("/code");
                    if (to != null) out.tag("/a");
                }
                case Link l -> {
                    boolean safe = SAFE_LINK.matcher(l.getDestination()).matches();
                    if (safe) out.tag("a", Map.of("href", context.encodeUrl(l.getDestination())));
                    children(l);
                    if (safe) out.tag("/a");
                }
                case Image i -> children(i);
                case Heading h -> {
                    String tag = "h" + Math.min(6, h.getLevel() + 2);
                    out.line();
                    out.tag(tag);
                    children(h);
                    out.tag("/" + tag);
                    out.line();
                }
                case HtmlInline h -> out.text(h.getLiteral());
                case HtmlBlock h -> {
                    out.line();
                    out.tag("p");
                    out.text(h.getLiteral().strip());
                    out.tag("/p");
                    out.line();
                }
                default -> context.render(node);
            }
        }

        private void children(Node parent) {
            for (Node n = parent.getFirstChild(); n != null; n = n.getNext()) context.render(n);
        }
    }
}
