package id.hudforge;

import id.hudforge.pack.TextureStore;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Generates a tiny starter HUD (two bars + a text line) so a fresh install shows something immediately. */
final class ExampleContent {

    private ExampleContent() {}

    static void install(HudRegistry registry, TextureStore textures) throws IOException {
        textures.write("example/bar_empty.png", bar(new Color(0x30, 0x30, 0x30, 0xE0), null));
        textures.write("example/health_fill.png", bar(new Color(0xD0, 0x2B, 0x2B), new Color(0xFF, 0x6A, 0x6A)));
        textures.write("example/food_fill.png", bar(new Color(0xC2, 0x7A, 0x1B), new Color(0xF0, 0xB0, 0x4A)));

        List<Map<String, Object>> els = new ArrayList<>();
        els.add(el("health", "bar", 0, -91, -14, "texture", "example/health_fill.png", "background", "example/bar_empty.png",
                "steps", 40, "value", "%player_health%", "max", "%player_max_health%", "direction", "left_to_right"));
        els.add(el("food", "bar", 0, 10, -14, "texture", "example/food_fill.png", "background", "example/bar_empty.png",
                "steps", 40, "value", "%player_food_level%", "max", "20", "direction", "right_to_left"));
        els.add(el("label", "text", 1, 0, 0, "text", "<gray>%player_name%", "align", "center"));

        Map<String, Object> hud = new LinkedHashMap<>();
        hud.put("id", "example");
        hud.put("enabled", true);
        hud.put("permission", "");
        hud.put("elements", els);
        registry.put("example", hud);
    }

    private static Map<String, Object> el(String id, String type, int layer, int x, int y, Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("type", type);
        m.put("x", x);
        m.put("y", y);
        m.put("layer", layer);
        for (int i = 0; i < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }

    private static byte[] bar(Color base, Color highlight) throws IOException {
        BufferedImage img = new BufferedImage(81, 9, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setColor(base);
        g.fillRect(0, 0, 81, 9);
        if (highlight != null) {
            g.setColor(highlight);
            g.fillRect(0, 0, 81, 2);
        }
        g.setColor(new Color(0, 0, 0, 255));
        g.drawRect(0, 0, 80, 8);
        g.dispose();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ImageIO.write(img, "png", bo);
        return bo.toByteArray();
    }
}
