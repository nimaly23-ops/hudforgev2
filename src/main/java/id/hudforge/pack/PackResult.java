package id.hudforge.pack;

import id.hudforge.model.GlyphRef;

import java.util.List;
import java.util.Map;

/** The output of one pack build: the zip, its hash and the glyph lookup used by the renderer. */
public final class PackResult {

    public final byte[] zip;
    public final String sha1;
    public final byte[] sha1Bytes;
    public final Map<String, GlyphRef> glyphs;
    public final List<String> warnings;

    PackResult(byte[] zip, String sha1, byte[] sha1Bytes, Map<String, GlyphRef> glyphs, List<String> warnings) {
        this.zip = zip;
        this.sha1 = sha1;
        this.sha1Bytes = sha1Bytes;
        this.glyphs = glyphs;
        this.warnings = warnings;
    }

    public static String key(String hudId, String elementId, int index) {
        return hudId + "/" + elementId + "#" + index;
    }

    public GlyphRef glyph(String hudId, String elementId, int index) {
        return glyphs.get(key(hudId, elementId, index));
    }
}
