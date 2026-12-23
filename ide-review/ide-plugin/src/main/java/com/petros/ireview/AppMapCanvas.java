package com.petros.ireview;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Paints one drawing of a map.json with Java2D: scaled to a rectangle, with one
 * part lit. AWT and Swing only, so a test paints it into a BufferedImage.
 *
 * What is lit: the part's box (accent fill, accent border, a soft glow), every
 * shape carrying an edge key that has the part at either end (in the accent), and
 * the zone that holds the box. Other shapes with a key are drawn dim, their team
 * pills too. Shapes with no key (title, column labels and their rules, legend)
 * keep their look.
 *
 * The look: warm neutrals and one accent. Zones are tinted surfaces with no
 * outline, boxes are lifted cards, arrows turn their corners in a curve and end
 * in a notched head, and a team pill is a tag tinted in its team's colour.
 */
public final class AppMapCanvas {

    private AppMapCanvas() {}

    /**
     * What a theme adds to the base colours: the zone surface, the fill of a box drawn inside another, the arrow
     * colour, the "No owner" chip, the shadow under a box, the user mark, and one colour per team. A team pill's fill
     * is its team colour mixed {@code pillTint} toward the box fill and its label the colour mixed {@code pillInk}
     * toward the ink. {@code shadowAlpha} is the two fills under a box, {@code glowAlpha} the three rings around a lit one.
     */
    public record Look(Color zoneFill, Color nestedFill, Color edge, Color pillFill, Color pillLine, Color shadow,
                       Color userLine, Color userFill, List<Color> teams, double pillTint, double pillInk,
                       float[] shadowAlpha, float[] glowAlpha) {}

    /** Colours of one theme. Plain values, so the overlay picks one by the IDE theme and a test uses the constants. */
    public record Palette(Color background, Color ink, Color muted, Color boxFill, Color line,
                          Color accent, Color accentFill, Map<String, Color> toneLine,
                          Map<String, Color> toneFill, String sansFamily, Look look) {

        public static Palette light() {
            return new Palette(new Color(0xF4F1EA), new Color(0x1B1917), new Color(0x57534E),
                new Color(0xFFFFFF), new Color(0xB9B1A2), new Color(0xD4380D), new Color(0xFFE9DE),
                Map.of("blue", new Color(0x2B5FA8), "red", new Color(0xB42318),
                    "green", new Color(0x2F7D3B), "amber", new Color(0x8F5E00)),
                Map.of("blue", new Color(0xE4ECF7), "red", new Color(0xFBE6E2),
                    "green", new Color(0xE3F1E2), "amber", new Color(0xF8ECCD)),
                "Dialog",
                new Look(new Color(0xE8E3D8), new Color(0xF6F3ED), new Color(0x3F3A35), new Color(0xF4F1EA),
                    new Color(0xCFC8BA), new Color(0x3C2D14), new Color(0x0F766E), new Color(0xD8EFEB),
                    // One lightness for all ten (OKLCH L 0.56, C 0.15), so no team's pill is louder than another's.
                    colours(0x2D74CA, 0xB95115, 0x0E8C41, 0x9A53AA, 0x9C6A00, 0x008B9E, 0xB94769, 0x618200, 0x6E64C8, 0xAF4A88),
                    0.86, 0.55, new float[]{0.07f, 0.04f}, new float[]{0.20f, 0.11f, 0.05f}));
        }

        public static Palette dark() {
            return new Palette(new Color(0x191715), new Color(0xF3EFE9), new Color(0xD0C9BF),
                new Color(0x383430), new Color(0x6E675E), new Color(0xFF7A50), new Color(0x54281A),
                Map.of("blue", new Color(0x7FAEEB), "red", new Color(0xF0857A),
                    "green", new Color(0x7CC98A), "amber", new Color(0xE0B252)),
                Map.of("blue", new Color(0x1C2C44), "red", new Color(0x45201C),
                    "green", new Color(0x1C3522), "amber", new Color(0x3D3013)),
                "Dialog",
                new Look(new Color(0x292521), new Color(0x46413C), new Color(0xB8B0A5), new Color(0x211F1C),
                    new Color(0x5A544C), new Color(0x000000), new Color(0x5EC4B6), new Color(0x143B37),
                    // The same ten hues at OKLCH L 0.76, C 0.13.
                    colours(0x76B4FF, 0xF59569, 0x6FC884, 0xD695E4, 0xD7AA42, 0x00C8D8, 0xF58CA6, 0x9EBF5F, 0xA9A5FF, 0xEB8EC4),
                    0.80, 0.45, new float[]{0.30f, 0.18f}, new float[]{0.26f, 0.14f, 0.07f}));
        }

        private static List<Color> colours(int... rgb) {
            java.util.List<Color> out = new java.util.ArrayList<>();
            for (int c : rgb) out.add(new Color(c));
            return List.copyOf(out);
        }

        public Palette withSans(String family) {
            return new Palette(background, ink, muted, boxFill, line, accent, accentFill, toneLine, toneFill, family, look);
        }

        /** The colour of a team slot in this theme, or null for no team. */
        public Color team(int slot) {
            return slot < 0 ? null : look.teams().get(slot % look.teams().size());
        }
    }

    /**
     * One slot per team, in order of team name, across the whole map, so a team keeps its colour on every map and on
     * the editor's pill, in the light theme and the dark one. {@link Palette#team} turns a slot into a colour.
     */
    public static Map<String, Integer> teamSlots(AppMapFile map) {
        java.util.TreeSet<String> teams = new java.util.TreeSet<>();
        for (String id : map.ownedIds()) {
            for (AppMapFile.Pill pill : map.pills(id)) if (pill.team() != null) teams.add(pill.team());
        }
        Map<String, Integer> out = new java.util.LinkedHashMap<>();
        int i = 0;
        for (String t : teams) out.put(t, i++);
        return out;
    }

    /** A team pill drawn inside a box: its label and its team's slot, or {@link #NO_TEAM} for the neutral "No owner" chip. */
    public record Tag(String text, int team) {}

    public static final int NO_TEAM = -1;

    /** A pill's fill: the team colour tinted toward the box fill; the neutral chip fill with no team. */
    public static Color pillFill(Palette p, Tag tag) {
        Color c = p.team(tag.team());
        return c == null ? p.look().pillFill() : mix(c, p.boxFill(), p.look().pillTint());
    }

    /** A pill's border: the team colour itself. */
    public static Color pillLine(Palette p, Tag tag) {
        Color c = p.team(tag.team());
        return c == null ? p.look().pillLine() : c;
    }

    /** A pill's label: the team colour pulled toward the ink, so it reads on the tint. */
    public static Color pillText(Palette p, Tag tag) {
        Color c = p.team(tag.team());
        return c == null ? p.muted() : mix(c, p.ink(), p.look().pillInk());
    }

    /** How a drawing sits in an area: scale and the top-left of the drawing in area coordinates. */
    public record Transform(double scale, double x, double y) {}

    private static final float DIM_SHAPE = 0.40f;
    private static final float DIM_TEXT = 0.55f;

    public static Transform layout(AppMapFile.Drawing d, Rectangle area, double maxScale) {
        double s = Math.min(Math.min(area.width / d.width, area.height / d.height), maxScale);
        if (!(s > 0)) s = 0.01;
        return new Transform(s, area.x + (area.width - d.width * s) / 2, area.y + (area.height - d.height * s) / 2);
    }

    public static void paint(Graphics2D g, AppMapFile.Drawing d, Rectangle area, double maxScale,
                             String litPart, Palette p) {
        paint(g, d, area, maxScale, litPart, p, Map.<String, java.util.List<Tag>>of());
    }

    /** {@code tags} maps a {@code box:<id>} key to the team pills drawn inside that box, biggest team first. */
    public static void paint(Graphics2D g0, AppMapFile.Drawing d, Rectangle area, double maxScale,
                             String litPart, Palette p, Map<String, java.util.List<Tag>> tags) {
        paint(g0, d, area, maxScale, litPart == null ? Map.of() : Map.of(litPart, new AppMapLights.Mark(AppMapLights.Kind.HERE, 1, null)),
            java.util.List.of(), p, tags);
    }

    /**
     * Paints a drawing with any number of parts lit, each by its {@link AppMapLights.Mark}: the open file's part and a
     * branch's parts in the accent, users in the user colour, tabs in the accent darker with more tabs, walkthrough steps grey with
     * their number. {@code trail} is the parts a walkthrough visits, joined in order by a dotted line under the boxes.
     * With no marks nothing is dimmed.
     */
    public static void paint(Graphics2D g0, AppMapFile.Drawing d, Rectangle area, double maxScale,
                             Map<String, AppMapLights.Mark> marks, java.util.List<String> trail,
                             Palette p, Map<String, java.util.List<Tag>> tags) {
        Graphics2D g = (Graphics2D) g0.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            Transform t = layout(d, area, maxScale);
            boolean any = !marks.isEmpty();
            // Each marked box, and the boxes holding it (a slice inside a bigger box): those stay undimmed as frames.
            java.util.Map<String, Rectangle2D> boxes = new java.util.HashMap<>();
            java.util.Set<String> holders = new java.util.HashSet<>();
            java.util.Map<String, AppMapLights.Mark> ends = new java.util.HashMap<>(marks);
            for (var e : marks.entrySet()) {
                Rectangle2D b = boxOf(d, "box:" + e.getKey());
                if (b == null) continue;
                boxes.put(e.getKey(), b);
                for (String h : holders(d, e.getKey(), b)) {
                    holders.add(h);
                    ends.putIfAbsent(h, e.getValue());
                }
            }
            paintTrail(g, d, t, p, trail);
            paintColumnRules(g, d, t, p);
            java.util.Set<String> nested = nested(d);
            java.util.Set<String> dimmed = new java.util.HashSet<>();
            Composite normal = g.getComposite();
            for (AppMapFile.Shape s : d.shapes) {
                boolean keyed = s.key != null;
                AppMapLights.Mark boxMark = keyed && s.key.startsWith("box:") ? marks.get(s.key.substring(4)) : null;
                Color edge = edgeColour(s, ends, p);
                boolean lit = boxMark != null || edge != null
                    || (keyed && s.key.startsWith("box:") && holders.contains(s.key.substring(4)))
                    || zoneHolds(s, boxes.values());
                boolean dim = any && keyed && !lit;
                boolean text = "text".equals(s.kind);
                if (dim) dimmed.add(s.key);
                g.setComposite(dim ? AlphaComposite.getInstance(AlphaComposite.SRC_OVER, text ? DIM_TEXT : DIM_SHAPE) : normal);
                switch (s.kind == null ? "" : s.kind) {
                    case "rect" -> paintRect(g, s, t, p, "box".equals(s.role) ? boxMark : null, nested.contains(s.key), dim);
                    case "path" -> paintPath(g, s, s.points, t, p, edge);
                    case "line" -> paintPath(g, s, new double[][]{{s.x1, s.y1}, {s.x2, s.y2}}, t, p, edge);
                    case "circle" -> paintCircle(g, s, t, p, lit);
                    case "text" -> paintText(g, s, t, p);
                    default -> { }
                }
            }
            g.setComposite(normal);
            for (AppMapFile.Shape s : d.shapes) {
                if (s.key == null || !"rect".equals(s.kind) || !"box".equals(s.role)) continue;
                java.util.List<Tag> list = tags.get(s.key);
                if (list != null && !list.isEmpty()) {
                    // A dimmed box's pills are dimmed with it, so only the lit parts' teams stand out.
                    g.setComposite(dimmed.contains(s.key) ? AlphaComposite.getInstance(AlphaComposite.SRC_OVER, DIM_TEXT) : normal);
                    paintTags(g, d, s, t, p, list);
                    g.setComposite(normal);
                }
                AppMapLights.Mark m = s.key.startsWith("box:") ? marks.get(s.key.substring(4)) : null;
                if (m != null && m.number() != null) paintNumber(g, s, t, p, m);
            }
        } finally {
            g.dispose();
        }
    }

    /** The colour an arrow is lit in: the user colour when it reaches a user, the accent when it touches a lit part, else null. */
    private static Color edgeColour(AppMapFile.Shape s, java.util.Map<String, AppMapLights.Mark> ends, Palette p) {
        if (s.key == null || !s.key.startsWith("edge:")) return null;
        String e = s.key.substring(5);
        int hash = e.lastIndexOf('#');
        if (hash >= 0) e = e.substring(0, hash);
        int arrow = e.indexOf("->");
        if (arrow < 0) return null;
        AppMapLights.Mark a = ends.get(e.substring(0, arrow)), b = ends.get(e.substring(arrow + 2));
        boolean aHere = a != null && a.kind() == AppMapLights.Kind.HERE, bHere = b != null && b.kind() == AppMapLights.Kind.HERE;
        // Who uses the file: the arrow between its part and a user is the one that matters.
        if ((aHere && b != null && b.kind() == AppMapLights.Kind.USER) || (bHere && a != null && a.kind() == AppMapLights.Kind.USER)) return p.look().userLine();
        if (lights(a) || lights(b)) return p.accent();
        return null;
    }

    /** Arrows light around the open file's part and a branch's parts; tabs, users and past steps light no arrows. */
    private static boolean lights(AppMapLights.Mark m) {
        return m != null && (m.kind() == AppMapLights.Kind.HERE || m.kind() == AppMapLights.Kind.CHANGED);
    }

    private static boolean zoneHolds(AppMapFile.Shape s, java.util.Collection<Rectangle2D> boxes) {
        if (s.key == null || !s.key.startsWith("zone:") || !"rect".equals(s.kind)) return false;
        Rectangle2D z = new Rectangle2D.Double(s.x, s.y, s.w, s.h);
        for (Rectangle2D b : boxes) if (z.contains(b)) return true;
        return false;
    }

    /** A dotted line from the centre of each visited box to the next, painted first so the boxes cover it. */
    private static void paintTrail(Graphics2D g, AppMapFile.Drawing d, Transform t, Palette p, java.util.List<String> trail) {
        if (trail.size() < 2) return;
        Path2D.Double path = new Path2D.Double();
        boolean first = true;
        for (String id : trail) {
            Rectangle2D b = boxOf(d, "box:" + id);
            if (b == null) continue;
            double x = t.x + b.getCenterX() * t.scale, y = t.y + b.getCenterY() * t.scale;
            if (first) path.moveTo(x, y); else path.lineTo(x, y);
            first = false;
        }
        float u = (float) (2.5 * t.scale);
        g.setColor(p.accent());
        g.setStroke(new BasicStroke(u, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, new float[]{0.1f, u * 2.6f}, 0f));
        g.draw(path);
    }

    /** A walkthrough step's number in a disc at the top right of its box: filled for the current step. */
    private static void paintNumber(Graphics2D g, AppMapFile.Shape box, Transform t, Palette p, AppMapLights.Mark m) {
        double sc = t.scale, r = 13 * sc;
        double cx = t.x + (box.x + box.w) * sc - 22 * sc, cy = t.y + box.y * sc + 22 * sc;
        boolean now = m.kind() == AppMapLights.Kind.HERE;
        java.awt.geom.Ellipse2D.Double disc = new java.awt.geom.Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r);
        g.setColor(now ? p.accent() : p.muted());
        g.fill(disc);
        Font f = new Font(p.sansFamily(), Font.BOLD, 1).deriveFont((float) (13 * sc));
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics(f);
        g.setColor(Color.WHITE);
        g.drawString(m.number(), (float) (cx - fm.stringWidth(m.number()) / 2.0), (float) (cy + (fm.getAscent() - fm.getDescent()) / 2.0));
    }

    /** The {@code box:} key under a point, topmost first, or null. */
    public static String keyAt(AppMapFile.Drawing d, Rectangle area, double maxScale, Point pt) {
        Transform t = layout(d, area, maxScale);
        double x = (pt.x - t.x) / t.scale, y = (pt.y - t.y) / t.scale;
        List<AppMapFile.Shape> shapes = d.shapes;
        for (int i = shapes.size() - 1; i >= 0; i--) {
            AppMapFile.Shape s = shapes.get(i);
            if ("rect".equals(s.kind) && "box".equals(s.role) && s.key != null && s.key.startsWith("box:")
                && x >= s.x && x <= s.x + s.w && y >= s.y && y <= s.y + s.h) {
                return s.key;
            }
        }
        return null;
    }

    /** The area the drawing covers once laid out in {@code area}. */
    public static Rectangle bounds(AppMapFile.Drawing d, Rectangle area, double maxScale) {
        Transform t = layout(d, area, maxScale);
        return new Rectangle((int) Math.floor(t.x), (int) Math.floor(t.y),
            (int) Math.ceil(d.width * t.scale), (int) Math.ceil(d.height * t.scale));
    }

    // ---- lighting ---------------------------------------------------------

    private static Rectangle2D boxOf(AppMapFile.Drawing d, String key) {
        for (AppMapFile.Shape s : d.shapes) {
            if ("rect".equals(s.kind) && key.equals(s.key)) return new Rectangle2D.Double(s.x, s.y, s.w, s.h);
        }
        return null;
    }

    /** The ids of the boxes that hold the lit box (a slice drawn inside a bigger box), outermost or not. */
    static java.util.Set<String> holders(AppMapFile.Drawing d, String part, Rectangle2D litBox) {
        java.util.Set<String> out = new java.util.HashSet<>();
        if (litBox == null) return out;
        for (AppMapFile.Shape s : d.shapes) {
            if (!"rect".equals(s.kind) || !"box".equals(s.role) || s.key == null || !s.key.startsWith("box:")) continue;
            String id = s.key.substring(4);
            if (!id.equals(part) && new Rectangle2D.Double(s.x, s.y, s.w, s.h).contains(litBox)) out.add(id);
        }
        return out;
    }

    /** The boxes holding a part's box, biggest (outermost) first. */
    public static java.util.List<String> holdersOutermostFirst(AppMapFile.Drawing d, String part) {
        Rectangle2D box = part == null ? null : boxOf(d, "box:" + part);
        java.util.List<String> ids = new java.util.ArrayList<>(holders(d, part, box));
        java.util.Map<String, Double> area = new java.util.HashMap<>();
        for (String id : ids) { Rectangle2D r = boxOf(d, "box:" + id); area.put(id, r == null ? 0 : r.getWidth() * r.getHeight()); }
        ids.sort((x, y) -> Double.compare(area.get(y), area.get(x)));
        return ids;
    }

    // ---- shapes -----------------------------------------------------------

    private static Color toneColor(Palette p, String tone, Color plain) {
        Color c = tone == null ? null : p.toneLine().get(tone);
        return c == null ? plain : c;
    }

    private static Color fillOf(Palette p, String tone) {
        return tone == null ? null : p.toneFill().get(tone);
    }

    private static Stroke stroke(double width, boolean dashed, double scale) {
        float w = (float) (width * scale);
        if (!dashed) return new BasicStroke(w, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND);
        float u = (float) (4 * scale);
        return new BasicStroke(w, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, new float[]{u, u * 0.75f}, 0f);
    }

    static final double RADIUS = 0.65, BOX_LINE = 1.25, NESTED_LINE = 1.0, LIT_LINE = 2.25;
    static final double EDGE_LINE = 1.75, LIT_EDGE_LINE = 2.5, CORNER = 8, HEAD_LEN = 11, HEAD_HALF = 4.6, HEAD_NOTCH = 2.6, LIT_HEAD = 1.15;
    static final double[] GLOW_WIDTHS = {6, 11, 16};

    private static Color alpha(Color c, float a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.round(a * 255));
    }

    /** The boxes drawn inside another box (the slices of a bigger part): they take their own fill and no shadow. */
    private static java.util.Set<String> nested(AppMapFile.Drawing d) {
        java.util.List<AppMapFile.Shape> boxes = new java.util.ArrayList<>();
        for (AppMapFile.Shape s : d.shapes) if ("rect".equals(s.kind) && "box".equals(s.role) && s.key != null) boxes.add(s);
        java.util.Set<String> out = new java.util.HashSet<>();
        for (AppMapFile.Shape in : boxes) {
            Rectangle2D inner = new Rectangle2D.Double(in.x, in.y, in.w, in.h);
            for (AppMapFile.Shape o : boxes) {
                if (o != in && new Rectangle2D.Double(o.x, o.y, o.w, o.h).contains(inner)) { out.add(in.key); break; }
            }
        }
        return out;
    }

    /**
     * A rule over each column label, from the label's left to the right edge of the column's boxes (the boxes that
     * start at or after this label and before the next one). Not in map.json: drawn from the labels and the boxes.
     */
    private static void paintColumnRules(Graphics2D g, AppMapFile.Drawing d, Transform t, Palette p) {
        java.util.List<AppMapFile.Shape> cols = new java.util.ArrayList<>();
        for (AppMapFile.Shape s : d.shapes) if ("text".equals(s.kind) && "column".equals(s.role) && !"middle".equals(s.anchor) && !"end".equals(s.anchor)) cols.add(s);
        cols.sort((a, b) -> Double.compare(a.x, b.x));
        double sc = t.scale;
        g.setColor(p.ink());
        g.setStroke(new BasicStroke((float) (2 * sc), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
        for (int i = 0; i < cols.size(); i++) {
            AppMapFile.Shape c = cols.get(i);
            double next = i + 1 < cols.size() ? cols.get(i + 1).x : Double.MAX_VALUE, right = -1;
            for (AppMapFile.Shape s : d.shapes) {
                if (!"rect".equals(s.kind) || !"box".equals(s.role)) continue;
                if (s.x >= c.x - 1 && s.x < next - 1) right = Math.max(right, s.x + s.w);
            }
            if (right <= c.x) continue;
            double y = t.y + (c.y - 18) * sc;
            g.draw(new java.awt.geom.Line2D.Double(t.x + c.x * sc, y, t.x + right * sc, y));
        }
    }

    private static void paintRect(Graphics2D g, AppMapFile.Shape s, Transform t, Palette p, AppMapLights.Mark mark,
                                  boolean nested, boolean dim) {
        double sc = t.scale, arc = 2 * s.r * RADIUS * sc;
        double x = t.x + s.x * sc, y = t.y + s.y * sc, w = s.w * sc, h = s.h * sc;
        RoundRectangle2D r = new RoundRectangle2D.Double(x, y, w, h, arc, arc);
        if ("zone".equals(s.role)) {
            // A zone is a tinted surface under its boxes, with no outline.
            g.setColor(p.look().zoneFill());
            g.fill(r);
            return;
        }
        if (mark != null) {
            Color fill, line;
            boolean dashed = false, glow = false;
            switch (mark.kind()) {
                case USER -> { fill = p.look().userFill(); line = p.look().userLine(); }
                case STEP -> { fill = p.boxFill(); line = p.muted(); dashed = true; }
                case HEAT -> { fill = mix(p.accentFill(), p.accent(), 0.5 * Math.max(0, mark.heat() - AppMapLights.MIN_HEAT) / (1 - AppMapLights.MIN_HEAT));
                               line = p.accent(); glow = true; }
                default -> { fill = p.accentFill(); line = p.accent(); glow = true; }
            }
            if (glow) {
                // Three rings in the accent, widest and faintest last; the fill then covers their inner half.
                float[] a = p.look().glowAlpha();
                for (int i = 0; i < GLOW_WIDTHS.length; i++) {
                    g.setColor(alpha(p.accent(), a[i]));
                    g.setStroke(new BasicStroke((float) (GLOW_WIDTHS[i] * sc), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.draw(r);
                }
            }
            g.setColor(fill);
            g.fill(r);
            g.setColor(line);
            g.setStroke(stroke(dashed ? 2.0 : LIT_LINE, dashed, sc));
            g.draw(r);
            return;
        }
        if (!nested && !dim) {
            // A soft shadow under a card: the box grown by 1 two below it, then the box itself one below.
            float[] a = p.look().shadowAlpha();
            g.setColor(alpha(p.look().shadow(), a[1]));
            g.fill(new RoundRectangle2D.Double(x - sc, y + 2 * sc, w + 2 * sc, h + 2 * sc, arc + 2 * sc, arc + 2 * sc));
            g.setColor(alpha(p.look().shadow(), a[0]));
            g.fill(new RoundRectangle2D.Double(x, y + sc, w, h + 0.5 * sc, arc, arc));
        }
        // A box's tone is ignored: on this map the lit part is the only colour, so a red box would read as "here".
        g.setColor(nested ? p.look().nestedFill() : p.boxFill());
        g.fill(r);
        g.setColor(p.line());
        g.setStroke(stroke(nested ? NESTED_LINE : BOX_LINE, s.dashed, sc));
        g.draw(r);
    }

    /** An arrow: its corners turned in a curve, its line ending inside a notched head. */
    private static void paintPath(Graphics2D g, AppMapFile.Shape s, double[][] pts, Transform t, Palette p, Color litColour) {
        boolean lit = litColour != null;
        if (pts == null || pts.length < 2) return;
        double sc = t.scale, k = lit ? LIT_HEAD : 1.0;
        Color base = "leader".equals(s.role) ? p.muted() : toneColor(p, s.tone, p.look().edge());
        Color c = lit ? litColour : base;
        int n = pts.length;
        double[][] q = new double[n][];
        for (int i = 0; i < n; i++) q[i] = new double[]{t.x + pts[i][0] * sc, t.y + pts[i][1] * sc};
        double bx = q[n - 1][0], by = q[n - 1][1];
        double len = Math.hypot(bx - q[n - 2][0], by - q[n - 2][1]);
        double ux = len > 0 ? (bx - q[n - 2][0]) / len : 0, uy = len > 0 ? (by - q[n - 2][1]) / len : 0;
        boolean head = s.arrow && len > 0;
        if (head) {
            // The line stops just inside the head's notch, so its square end never shows past the tip.
            double trim = Math.min(((HEAD_LEN - HEAD_NOTCH) * k - 0.5) * sc, len * 0.9);
            q[n - 1] = new double[]{bx - ux * trim, by - uy * trim};
        }
        Path2D.Double path = new Path2D.Double();
        path.moveTo(q[0][0], q[0][1]);
        for (int i = 1; i < n - 1; i++) {
            double l1 = Math.hypot(q[i][0] - q[i - 1][0], q[i][1] - q[i - 1][1]);
            double l2 = Math.hypot(q[i + 1][0] - q[i][0], q[i + 1][1] - q[i][1]);
            double r = Math.min(CORNER * sc, Math.min(l1, l2) / 2);
            if (!(l1 > 0) || !(l2 > 0)) { path.lineTo(q[i][0], q[i][1]); continue; }
            path.lineTo(q[i][0] - (q[i][0] - q[i - 1][0]) / l1 * r, q[i][1] - (q[i][1] - q[i - 1][1]) / l1 * r);
            path.quadTo(q[i][0], q[i][1], q[i][0] + (q[i + 1][0] - q[i][0]) / l2 * r, q[i][1] + (q[i + 1][1] - q[i][1]) / l2 * r);
        }
        path.lineTo(q[n - 1][0], q[n - 1][1]);
        g.setColor(c);
        g.setStroke(stroke(lit ? LIT_EDGE_LINE : EDGE_LINE, s.dashed, sc));
        g.draw(path);
        if (head) {
            double hl = HEAD_LEN * k * sc, half = HEAD_HALF * k * sc, notch = HEAD_NOTCH * k * sc;
            Path2D.Double tri = new Path2D.Double();
            tri.moveTo(bx, by);
            tri.lineTo(bx - ux * hl - uy * half, by - uy * hl + ux * half);
            tri.lineTo(bx - ux * (hl - notch), by - uy * (hl - notch));
            tri.lineTo(bx - ux * hl + uy * half, by - uy * hl - ux * half);
            tri.closePath();
            g.fill(tri);
        }
    }

    private static void paintCircle(Graphics2D g, AppMapFile.Shape s, Transform t, Palette p, boolean lit) {
        double sc = t.scale, r = s.r * sc;
        java.awt.geom.Ellipse2D.Double e = new java.awt.geom.Ellipse2D.Double(
            t.x + s.x * sc - r, t.y + s.y * sc - r, 2 * r, 2 * r);
        Color fill = fillOf(p, s.tone);
        g.setColor(lit ? p.accentFill() : fill != null ? fill : p.boxFill());
        g.fill(e);
        g.setColor(lit ? p.accent() : toneColor(p, s.tone, p.line()));
        g.setStroke(stroke(1.2, s.dashed, sc));
        g.draw(e);
    }

    static final double TAG_H = 18, TAG_PAD = 8, TAG_GAP = 5, TAG_FONT = 10.5;

    /** Team pills, right-aligned inside the box on its last line of text (or its first line when the box has one). */
    private static void paintTags(Graphics2D g, AppMapFile.Drawing d, AppMapFile.Shape box, Transform t, Palette p,
                                  java.util.List<Tag> tags) {
        double sc = t.scale;
        double baseline = -1;
        AppMapFile.Shape last = null;
        for (AppMapFile.Shape s : d.shapes) {
            if (!"text".equals(s.kind) || !box.key.equals(s.key)) continue;
            if (s.y < box.y || s.y > box.y + box.h) continue;
            if (s.y > baseline) { baseline = s.y; last = s; }
        }
        // The build ends each part's box with a blank line: then the pills have that row to themselves, from its left.
        boolean ownRow = last != null && isBlank(last);
        double h = TAG_H * sc;
        double cy = baseline < 0 ? box.y * sc + t.y + h : t.y + (baseline - 4.5) * sc;
        Font f = new Font(p.sansFamily(), Font.BOLD, 1).deriveFont((float) (TAG_FONT * sc));
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics(f);
        double x = ownRow ? t.x + last.x * sc : t.x + (box.x + box.w) * sc - 12 * sc;
        for (Tag tag : tags) {
            double w = fm.getStringBounds(tag.text(), g).getWidth() + 2 * TAG_PAD * sc;
            if (!ownRow) x -= w;
            RoundRectangle2D pill = new RoundRectangle2D.Double(x, cy - h / 2, w, h, h, h);
            g.setColor(pillFill(p, tag));
            g.fill(pill);
            g.setColor(pillLine(p, tag));
            g.setStroke(new BasicStroke((float) Math.max(1, sc)));
            g.draw(pill);
            g.setColor(pillText(p, tag));
            g.drawString(tag.text(), (float) (x + TAG_PAD * sc), (float) (cy + (fm.getAscent() - fm.getDescent()) / 2.0));
            x += ownRow ? w + TAG_GAP * sc : -TAG_GAP * sc;
        }
    }

    /** A text line with nothing to read: only spaces, including the no-break space the build uses. */
    static boolean isBlank(AppMapFile.Shape s) {
        if (s.runs == null) return true;
        for (AppMapFile.Run r : s.runs) if (r.text != null && !r.text.replace('\u00a0', ' ').isBlank()) return false;
        return true;
    }

    static Color mix(Color a, Color b, double towardB) {
        return new Color(
            (int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * towardB),
            (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * towardB),
            (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * towardB));
    }

    // ---- text -------------------------------------------------------------

    private static volatile Boolean monoAvailable;

    private static boolean monoAvailable() {
        Boolean b = monoAvailable;
        if (b == null) {
            b = java.util.Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getAvailableFontFamilyNames()).contains("JetBrains Mono");
            monoAvailable = b;
        }
        return b;
    }

    private static Font font(Palette p, AppMapFile.Shape s, boolean mono, double scale) {
        int style = s.weight >= 600 ? Font.BOLD : Font.PLAIN;
        Font base = mono
            ? new Font(monoAvailable() ? "JetBrains Mono" : Font.MONOSPACED, style, 1)
            : new Font(p.sansFamily(), style, 1);
        Font f = base.deriveFont((float) (s.size * scale * (mono ? 0.92 : 1.0)));
        // Column labels are spaced capitals; the title is set a touch tighter.
        float tracking = mono ? 0f : "column".equals(s.role) ? 0.10f : "title".equals(s.role) ? -0.01f : 0f;
        return tracking == 0f ? f : f.deriveFont(Map.of(java.awt.font.TextAttribute.TRACKING, tracking));
    }

    private static void paintText(Graphics2D g, AppMapFile.Shape s, Transform t, Palette p) {
        if (s.runs == null || s.runs.isEmpty()) return;
        double sc = t.scale;
        boolean upper = "column".equals(s.role);
        double width = 0;
        for (AppMapFile.Run r : s.runs) {
            width += g.getFontMetrics(font(p, s, r.mono, sc)).getStringBounds(text(r, upper), g).getWidth();
        }
        double x = t.x + s.x * sc, y = t.y + s.y * sc;
        if ("middle".equals(s.anchor)) x -= width / 2;
        else if ("end".equals(s.anchor)) x -= width;
        boolean strong = "title".equals(s.role) || "name".equals(s.role) || upper;
        boolean line = "line".equals(s.role);
        Color plain = toneColor(p, s.tone, strong ? p.ink() : p.muted());
        for (AppMapFile.Run r : s.runs) {
            Font f = font(p, s, r.mono, sc);
            g.setFont(f);
            // A box's module list is quiet (muted, still 7:1 on the box); a code name anywhere else is in the ink.
            g.setColor(r.mono && !line ? p.ink() : plain);
            String str = text(r, upper);
            g.drawString(str, (float) x, (float) y);
            x += g.getFontMetrics(f).getStringBounds(str, g).getWidth();
        }
    }

    private static String text(AppMapFile.Run r, boolean upper) {
        String s = r.text == null ? "" : r.text;
        return upper ? s.toUpperCase(Locale.ROOT) : s;
    }
}
