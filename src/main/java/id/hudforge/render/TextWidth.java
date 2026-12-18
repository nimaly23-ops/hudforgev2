package id.hudforge.render;

/**
 * Advance widths (in GUI pixels, including the 1px letter spacing) of the vanilla default font.
 * Needed so text elements can be aligned and the cursor kept in sync. Non-ASCII characters are approximated.
 */
public final class TextWidth {

    private TextWidth() {}

    public static int charWidth(char c) {
        switch (c) {
            case ' ': return 4;
            case '!': case ',': case '.': case ':': case ';': case 'i': case '|': return 2;
            case '\'': case 'l': case '`': return 3;
            case '"': case '(': case ')': case '*': case '<': case '>': case 'f': case 'k': case '{': case '}': return 5;
            case 'I': case '[': case ']': case 't': return 4;
            case '@': case '~': return 7;
            default: return 6;
        }
    }

    public static int width(String s, boolean bold) {
        int w = 0;
        for (int i = 0; i < s.length(); i++) {
            w += charWidth(s.charAt(i)) + (bold ? 1 : 0);
        }
        return w;
    }
}
