package id.hudforge.model;

/** A character in the generated HUD font plus how far it moves the text cursor. */
public record GlyphRef(char ch, int advance) {

    public static final GlyphRef EMPTY = new GlyphRef('\0', 0);

    public boolean isEmpty() {
        return ch == '\0';
    }
}
