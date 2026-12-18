package id.hudforge.pack;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import id.hudforge.model.ElementDef;
import id.hudforge.model.GlyphRef;
import id.hudforge.model.HudDef;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Turns HUD definitions + the texture library into a resource pack.
 *
 * Every drawn image becomes one glyph in a custom font (hudforge:hud). Horizontal positioning uses
 * "space" glyphs with positive and negative advances (the same trick ItemsAdder/Oraxen use);
 * vertical positioning uses the bitmap provider's ascent value.
 */
public final class PackBuilder {

    public static final char SPACE_POS_BASE = '\uE000'; // +1, +2, +4 ... +1024
    public static final char SPACE_NEG_BASE = '\uE010'; // -1, -2, -4 ... -1024
    public static final int SPACE_BITS = 11;
    private static final int FIRST_GLYPH = 0xE100;
    private static final int LAST_GLYPH = 0xF8FF;

    public record Settings(int packFormat, int minFormat, int maxFormat, String description, int advanceExtra) {}

    private final TextureStore textures;
    private final Path extraDir;
    private final Settings settings;

    public PackBuilder(TextureStore textures, Path extraDir, Settings settings) {
        this.textures = textures;
        this.extraDir = extraDir;
        this.settings = settings;
    }

    public PackResult build(Collection<HudDef> huds) throws IOException {
        Map<String, GlyphRef> glyphs = new HashMap<>();
        List<String> warnings = new ArrayList<>();
        Allocator alloc = new Allocator(settings.advanceExtra());

        for (HudDef hud : huds) {
            for (ElementDef el : hud.elements) {
                switch (el.type) {
                    case IMAGE -> {
                        for (int i = 0; i < el.frames.size(); i++) {
                            BufferedImage img = textures.read(el.frames.get(i));
                            if (img == null) {
                                warnings.add(hud.id + "/" + el.id + ": texture not found: " + el.frames.get(i));
                                continue;
                            }
                            glyphs.put(PackResult.key(hud.id, el.id, i), alloc.add(img, el.y));
                        }
                    }
                    case BAR -> {
                        BufferedImage fg = textures.read(el.texture);
                        if (fg == null) {
                            warnings.add(hud.id + "/" + el.id + ": texture not found: " + el.texture);
                            continue;
                        }
                        BufferedImage bg = el.background == null ? null : textures.read(el.background);
                        if (el.background != null && bg == null) {
                            warnings.add(hud.id + "/" + el.id + ": background not found: " + el.background);
                        }
                        int w = Math.max(fg.getWidth(), bg == null ? 0 : bg.getWidth());
                        int h = Math.max(fg.getHeight(), bg == null ? 0 : bg.getHeight());
                        for (int s = 0; s <= el.steps; s++) {
                            BufferedImage c = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                            Graphics2D g = c.createGraphics();
                            if (bg != null) g.drawImage(bg, 0, 0, null);
                            int fw = Math.round(fg.getWidth() * s / (float) el.steps);
                            int fh = fg.getHeight();
                            if (fw > 0) {
                                if (el.direction == ElementDef.Direction.LEFT_TO_RIGHT) {
                                    g.drawImage(fg, 0, 0, fw, fh, 0, 0, fw, fh, null);
                                } else {
                                    int fx = fg.getWidth() - fw;
                                    g.drawImage(fg, fx, 0, fg.getWidth(), fh, fx, 0, fg.getWidth(), fh, null);
                                }
                            }
                            g.dispose();
                            glyphs.put(PackResult.key(hud.id, el.id, s), alloc.add(c, el.y));
                        }
                    }
                    case TEXT -> {
                        // text uses the vanilla font, nothing to generate
                    }
                }
            }
        }

        Gson gson = new Gson();
        TreeMap<String, byte[]> files = new TreeMap<>();

        JsonObject mcmeta = new JsonObject();
        JsonObject pack = new JsonObject();
        pack.addProperty("pack_format", settings.packFormat());
        if (settings.minFormat() > 0 && settings.maxFormat() >= settings.minFormat()) {
            pack.addProperty("min_format", settings.minFormat());
            pack.addProperty("max_format", settings.maxFormat());
        }
        pack.addProperty("description", settings.description());
        mcmeta.add("pack", pack);
        files.put("pack.mcmeta", gson.toJson(mcmeta).getBytes(StandardCharsets.UTF_8));

        JsonArray providers = new JsonArray();
        JsonObject space = new JsonObject();
        space.addProperty("type", "space");
        JsonObject adv = new JsonObject();
        for (int k = 0; k < SPACE_BITS; k++) {
            adv.addProperty(String.valueOf((char) (SPACE_POS_BASE + k)), 1 << k);
            adv.addProperty(String.valueOf((char) (SPACE_NEG_BASE + k)), -(1 << k));
        }
        space.add("advances", adv);
        providers.add(space);

        for (Allocator.Entry e : alloc.entries) {
            JsonObject bm = new JsonObject();
            bm.addProperty("type", "bitmap");
            bm.addProperty("file", "hudforge:hud/g_" + e.index + ".png");
            bm.addProperty("ascent", e.ascent);
            bm.addProperty("height", e.height);
            JsonArray chars = new JsonArray();
            chars.add(String.valueOf(e.ch));
            bm.add("chars", chars);
            providers.add(bm);
            files.put("assets/hudforge/textures/hud/g_" + e.index + ".png", e.png);
        }
        JsonObject font = new JsonObject();
        font.add("providers", providers);
        files.put("assets/hudforge/font/hud.json", gson.toJson(font).getBytes(StandardCharsets.UTF_8));

        addExtras(files);

        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (ZipOutputStream zo = new ZipOutputStream(bo)) {
            for (Map.Entry<String, byte[]> f : files.entrySet()) {
                ZipEntry ze = new ZipEntry(f.getKey());
                ze.setTimeLocal(LocalDateTime.of(2020, 1, 1, 0, 0)); // deterministic => stable sha1
                zo.putNextEntry(ze);
                zo.write(f.getValue());
                zo.closeEntry();
            }
        }
        byte[] zip = bo.toByteArray();
        byte[] sha = digest("SHA-1", zip);
        return new PackResult(zip, hex(sha), sha, glyphs, warnings);
    }

    /** Files from plugins/HudForge/extra-pack/ are merged in (they win over generated files except the font/glyphs). */
    private void addExtras(TreeMap<String, byte[]> files) throws IOException {
        if (extraDir == null || !Files.isDirectory(extraDir)) return;
        Path base = extraDir.toAbsolutePath().normalize();
        try (Stream<Path> s = Files.walk(base)) {
            for (Path f : (Iterable<Path>) s.filter(Files::isRegularFile)::iterator) {
                String rel = base.relativize(f).toString().replace('\\', '/');
                if (rel.startsWith(".") || rel.contains("/.")) continue;
                if (rel.equals("assets/hudforge/font/hud.json") || rel.startsWith("assets/hudforge/textures/hud/")) continue;
                files.put(rel, Files.readAllBytes(f));
            }
        }
    }

    private static final class Allocator {
        final List<Entry> entries = new ArrayList<>();
        private final Map<String, GlyphRef> byHash = new HashMap<>();
        private final int advanceExtra;
        private int next = FIRST_GLYPH;

        Allocator(int advanceExtra) {
            this.advanceExtra = advanceExtra;
        }

        GlyphRef add(BufferedImage src, int y) throws IOException {
            int w = src.getWidth();
            int h = src.getHeight();
            int right = rightmostOpaqueColumn(src);
            if (right < 0) return GlyphRef.EMPTY; // fully transparent: nothing to draw

            // Place the image so its bottom edge sits y pixels above the line's baseline.
            // ascent may not exceed height, so we pad transparent rows below when y > 0.
            int pad = Math.max(0, y);
            int height = h + pad;
            int ascent = h + y;

            String key = hashPixels(src) + ":" + ascent + ":" + height;
            GlyphRef existing = byHash.get(key);
            if (existing != null) return existing;
            if (next > LAST_GLYPH) throw new IOException("Too many HUD glyphs (limit " + (LAST_GLYPH - FIRST_GLYPH + 1) + ")");

            BufferedImage out = new BufferedImage(w, height, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = out.createGraphics();
            g.drawImage(src, 0, 0, null);
            g.dispose();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            ImageIO.write(out, "png", bo);

            char ch = (char) next++;
            Entry e = new Entry(entries.size(), ch, bo.toByteArray(), ascent, height);
            entries.add(e);
            GlyphRef ref = new GlyphRef(ch, right + 1 + advanceExtra);
            byHash.put(key, ref);
            return ref;
        }

        record Entry(int index, char ch, byte[] png, int ascent, int height) {}
    }

    private static int rightmostOpaqueColumn(BufferedImage img) {
        for (int x = img.getWidth() - 1; x >= 0; x--) {
            for (int y = 0; y < img.getHeight(); y++) {
                if ((img.getRGB(x, y) >>> 24) != 0) return x;
            }
        }
        return -1;
    }

    private static String hashPixels(BufferedImage img) {
        MessageDigest md = sha("SHA-256");
        md.update((byte) (img.getWidth() >> 8));
        md.update((byte) img.getWidth());
        md.update((byte) (img.getHeight() >> 8));
        md.update((byte) img.getHeight());
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int p = img.getRGB(x, y);
                md.update((byte) (p >>> 24));
                md.update((byte) (p >>> 16));
                md.update((byte) (p >>> 8));
                md.update((byte) p);
            }
        }
        return hex(md.digest());
    }

    private static MessageDigest sha(String alg) {
        try {
            return MessageDigest.getInstance(alg);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] digest(String alg, byte[] data) {
        return sha(alg).digest(data);
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
