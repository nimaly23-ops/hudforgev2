package id.hudforge.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** One drawable element of a HUD: a static/animated image, a progress bar or a text line. */
public final class ElementDef {

    public enum Type { IMAGE, BAR, TEXT }
    public enum Align { LEFT, CENTER, RIGHT }
    public enum Direction { LEFT_TO_RIGHT, RIGHT_TO_LEFT }

    public static final Pattern ID = Pattern.compile("[a-z0-9_\\-]{1,32}");
    public static final Pattern TEXTURE = Pattern.compile("[a-zA-Z0-9_\\-./]{1,128}\\.png");

    public final String id;
    public final Type type;
    public final int x;
    public final int y;
    public final int layer;
    public final String condition; // may be null

    // image
    public final List<String> frames;
    public final int frameTicks;
    // bar
    public final String texture;
    public final String background; // may be null
    public final int steps;
    public final String value;
    public final String max;
    public final Direction direction;
    // text
    public final String text;
    public final Align align;

    private ElementDef(Map<?, ?> m) {
        this.id = str(m, "id", "");
        if (!ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid element id '" + id + "' (use a-z 0-9 _ -, max 32)");
        }
        try {
            this.type = Type.valueOf(str(m, "type", "image").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Element '" + id + "': unknown type '" + m.get("type") + "'");
        }
        this.x = clamp(num(m, "x", 0), -3000, 3000);
        this.y = clamp(num(m, "y", 0), -3000, 3000);
        this.layer = clamp(num(m, "layer", 0), -1000, 1000);
        String cond = str(m, "condition", "").trim();
        this.condition = cond.isEmpty() ? null : cond;

        List<String> fr = new ArrayList<>();
        int ft = 5;
        String tex = null;
        String bg = null;
        int st = 20;
        String val = "0";
        String mx = "100";
        Direction dir = Direction.LEFT_TO_RIGHT;
        String tx = "";
        Align al = Align.LEFT;

        switch (type) {
            case IMAGE -> {
                Object f = m.get("frames");
                if (f instanceof List<?> l) {
                    for (Object o : l) fr.add(texture(String.valueOf(o)));
                }
                String single = str(m, "texture", "");
                if (fr.isEmpty() && !single.isEmpty()) fr.add(texture(single));
                if (fr.isEmpty()) throw new IllegalArgumentException("Element '" + id + "': image needs 'texture' or 'frames'");
                if (fr.size() > 64) throw new IllegalArgumentException("Element '" + id + "': max 64 frames");
                ft = clamp(num(m, "frame-ticks", 5), 1, 1200);
            }
            case BAR -> {
                tex = texture(str(m, "texture", ""));
                String b = str(m, "background", "");
                bg = b.isEmpty() ? null : texture(b);
                st = clamp(num(m, "steps", 20), 1, 200);
                val = str(m, "value", "0");
                mx = str(m, "max", "100");
                try {
                    dir = Direction.valueOf(str(m, "direction", "left_to_right").toUpperCase(Locale.ROOT).replace('-', '_'));
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("Element '" + id + "': direction must be left_to_right or right_to_left");
                }
            }
            case TEXT -> {
                tx = str(m, "text", "");
                if (tx.length() > 512) throw new IllegalArgumentException("Element '" + id + "': text too long");
                try {
                    al = Align.valueOf(str(m, "align", "left").toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("Element '" + id + "': align must be left, center or right");
                }
            }
        }
        this.frames = List.copyOf(fr);
        this.frameTicks = ft;
        this.texture = tex;
        this.background = bg;
        this.steps = st;
        this.value = val;
        this.max = mx;
        this.direction = dir;
        this.text = tx;
        this.align = al;
    }

    public static ElementDef parse(Map<?, ?> m) {
        return new ElementDef(m);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("id", id);
        o.put("type", type.name().toLowerCase(Locale.ROOT));
        o.put("x", x);
        o.put("y", y);
        o.put("layer", layer);
        if (condition != null) o.put("condition", condition);
        switch (type) {
            case IMAGE -> {
                if (frames.size() == 1) {
                    o.put("texture", frames.get(0));
                } else {
                    o.put("frames", new ArrayList<>(frames));
                    o.put("frame-ticks", frameTicks);
                }
            }
            case BAR -> {
                o.put("texture", texture);
                if (background != null) o.put("background", background);
                o.put("steps", steps);
                o.put("value", value);
                o.put("max", max);
                o.put("direction", direction.name().toLowerCase(Locale.ROOT));
            }
            case TEXT -> {
                o.put("text", text);
                o.put("align", align.name().toLowerCase(Locale.ROOT));
            }
        }
        return o;
    }

    private static String texture(String s) {
        s = s.trim();
        if (!TEXTURE.matcher(s).matches() || s.contains("..") || s.startsWith("/") || s.contains("//")) {
            throw new IllegalArgumentException("Invalid texture path '" + s + "' (must be a relative .png path)");
        }
        return s;
    }

    private static String str(Map<?, ?> m, String k, String def) {
        Object o = m.get(k);
        return o == null ? def : String.valueOf(o);
    }

    private static int num(Map<?, ?> m, String k, int def) {
        Object o = m.get(k);
        if (o instanceof Number n) return (int) Math.round(n.doubleValue());
        if (o instanceof String s) {
            try {
                return (int) Math.round(Double.parseDouble(s.trim()));
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return def;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
