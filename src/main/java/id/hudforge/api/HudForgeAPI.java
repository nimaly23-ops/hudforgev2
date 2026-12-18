package id.hudforge.api;

import id.hudforge.HudForgePlugin;
import id.hudforge.model.GlyphRef;
import id.hudforge.pack.PackResult;
import id.hudforge.render.HudRenderer;
import net.kyori.adventure.key.Key;
import org.bukkit.entity.Player;

import java.util.function.Function;

/**
 * Public API for your own plugins.
 *
 * <pre>{@code
 * HudForgeAPI api = HudForgeAPI.get();
 * api.registerPlaceholder("mana", p -> String.valueOf(myManaOf(p)));   // usable as %mana% in HUD files
 * api.setHudVisible(player, false);
 * }</pre>
 */
public final class HudForgeAPI {

    private static HudForgeAPI instance;

    private final HudForgePlugin plugin;

    public HudForgeAPI(HudForgePlugin plugin) {
        this.plugin = plugin;
        instance = this;
    }

    public static HudForgeAPI get() {
        if (instance == null) throw new IllegalStateException("HudForge is not enabled");
        return instance;
    }

    public static void shutdown() {
        instance = null;
    }

    /** Makes {@code %name%} resolvable inside HUD files (takes priority over PlaceholderAPI). */
    public void registerPlaceholder(String name, Function<Player, String> resolver) {
        plugin.placeholders().register(name, resolver);
    }

    public void unregisterPlaceholder(String name) {
        plugin.placeholders().unregister(name);
    }

    public void setHudVisible(Player player, boolean visible) {
        plugin.setHudVisible(player, visible);
    }

    public boolean isHudVisible(Player player) {
        return !plugin.prefs().isHidden(player.getUniqueId());
    }

    /** The font all HUD glyphs live in. Use it with Adventure: {@code Component.text(glyph).font(api.font())}. */
    public Key font() {
        return HudRenderer.FONT;
    }

    /**
     * The glyph character of an image element (first frame), so you can use HUD textures as "font images"
     * in chat, titles, bossbars or menus. Returns null if the element or its texture does not exist.
     */
    public String glyph(String hudId, String elementId) {
        PackResult pack = plugin.registry().pack();
        if (pack == null) return null;
        GlyphRef g = pack.glyph(hudId, elementId, 0);
        return g == null || g.isEmpty() ? null : String.valueOf(g.ch());
    }
}
