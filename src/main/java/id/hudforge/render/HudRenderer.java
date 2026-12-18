package id.hudforge.render;

import id.hudforge.HudRegistry;
import id.hudforge.PlayerPrefs;
import id.hudforge.model.ElementDef;
import id.hudforge.model.GlyphRef;
import id.hudforge.model.HudDef;
import id.hudforge.pack.PackBuilder;
import id.hudforge.pack.PackResult;
import id.hudforge.placeholder.Placeholders;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Draws the HUD on the actionbar. Elements are laid out on one line using the HUD font: the cursor is moved
 * with space glyphs, and the line always ends at net width 0 so x=0 is the exact centre of the screen.
 */
public final class HudRenderer {

    public static final Key FONT = Key.key("hudforge", "hud");

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final Plugin plugin;
    private final HudRegistry registry;
    private final Placeholders placeholders;
    private final PlayerPrefs prefs;
    private final int interval;
    private final int resend;

    private final Map<UUID, Component> last = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastSent = new ConcurrentHashMap<>();
    private BukkitTask task;
    private long tick;

    public HudRenderer(Plugin plugin, HudRegistry registry, Placeholders placeholders, PlayerPrefs prefs,
                       int intervalTicks, int resendTicks) {
        this.plugin = plugin;
        this.registry = registry;
        this.placeholders = placeholders;
        this.prefs = prefs;
        this.interval = Math.max(1, intervalTicks);
        this.resend = Math.max(this.interval, resendTicks);
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::run, 20L, interval);
    }

    public void stop() {
        if (task != null) task.cancel();
        last.clear();
        lastSent.clear();
    }

    public void forget(UUID id) {
        last.remove(id);
        lastSent.remove(id);
    }

    /** Clears the HUD from a player's actionbar right now (used when they toggle it off). */
    public void clear(Player p) {
        if (last.remove(p.getUniqueId()) != null) p.sendActionBar(Component.empty());
        lastSent.remove(p.getUniqueId());
    }

    private void run() {
        tick += interval;
        PackResult pack = registry.pack();
        if (pack == null) return;
        List<HudDef> huds = registry.sorted();
        if (huds.isEmpty()) return;

        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            if (prefs.isHidden(id)) continue;
            try {
                Component c = compose(p, huds, pack);
                if (c == null) {
                    if (last.remove(id) != null) p.sendActionBar(Component.empty());
                    continue;
                }
                Component prev = last.get(id);
                long sentAt = lastSent.getOrDefault(id, -1_000_000L);
                if (!c.equals(prev) || tick - sentAt >= resend) {
                    p.sendActionBar(c);
                    last.put(id, c);
                    lastSent.put(id, tick);
                }
            } catch (RuntimeException e) {
                plugin.getLogger().warning("HUD render failed for " + p.getName() + ": " + e);
            }
        }
    }

    private record Item(HudDef hud, ElementDef el) {}

    /** @return the actionbar component, or null if nothing is visible for this player */
    Component compose(Player p, List<HudDef> huds, PackResult pack) {
        List<Item> items = new ArrayList<>();
        for (HudDef h : huds) {
            if (!h.enabled) continue;
            if (!h.permission.isEmpty() && !p.hasPermission(h.permission)) continue;
            for (ElementDef e : h.elements) items.add(new Item(h, e));
        }
        if (items.isEmpty()) return null;
        items.sort(Comparator.comparingInt(i -> i.el().layer)); // stable: keeps file order inside a layer

        StringBuilder run = new StringBuilder(); // pending characters in the HUD font
        TextComponent.Builder out = Component.text();
        int cursor = 0;
        boolean any = false;

        for (Item it : items) {
            ElementDef el = it.el();
            if (el.condition != null && !placeholders.test(p, el.condition)) continue;

            switch (el.type) {
                case IMAGE -> {
                    int idx = el.frames.size() == 1 ? 0 : (int) ((tick / el.frameTicks) % el.frames.size());
                    GlyphRef g = pack.glyph(it.hud().id, el.id, idx);
                    if (g == null || g.isEmpty()) continue;
                    cursor = move(run, cursor, el.x);
                    run.append(g.ch());
                    cursor += g.advance();
                    any = true;
                }
                case BAR -> {
                    double max = placeholders.number(p, el.max);
                    double val = placeholders.number(p, el.value);
                    double frac = max <= 0 ? 0 : Math.max(0, Math.min(1, val / max));
                    int step = (int) Math.round(frac * el.steps);
                    GlyphRef g = pack.glyph(it.hud().id, el.id, step);
                    if (g == null || g.isEmpty()) continue;
                    cursor = move(run, cursor, el.x);
                    run.append(g.ch());
                    cursor += g.advance();
                    any = true;
                }
                case TEXT -> {
                    String raw = placeholders.parse(p, el.text, MiniMessage.miniMessage()::escapeTags);
                    Component comp = MM.deserialize(raw);
                    String plain = PlainTextComponentSerializer.plainText().serialize(comp);
                    if (plain.isEmpty()) continue;
                    String lower = el.text.toLowerCase();
                    boolean bold = lower.contains("<b>") || lower.contains("<bold>");
                    int w = TextWidth.width(plain, bold);
                    int left = switch (el.align) {
                        case LEFT -> el.x;
                        case CENTER -> el.x - w / 2;
                        case RIGHT -> el.x - w;
                    };
                    cursor = move(run, cursor, left);
                    flush(run, out);
                    out.append(comp);
                    cursor += w;
                    any = true;
                }
            }
        }
        if (!any) return null;
        move(run, cursor, 0); // end at net width 0 => x=0 stays the screen centre
        flush(run, out);
        return out.build();
    }

    private static void flush(StringBuilder run, TextComponent.Builder out) {
        if (run.length() == 0) return;
        out.append(Component.text(run.toString()).font(FONT).color(NamedTextColor.WHITE));
        run.setLength(0);
    }

    /** Appends space glyphs that move the cursor from one x to another. */
    static int move(StringBuilder sb, int from, int to) {
        int delta = to - from;
        if (delta == 0) return to;
        char base = delta > 0 ? PackBuilder.SPACE_POS_BASE : PackBuilder.SPACE_NEG_BASE;
        int n = Math.abs(delta);
        int top = PackBuilder.SPACE_BITS - 1;
        while (n >= (1 << top)) {
            sb.append((char) (base + top));
            n -= 1 << top;
        }
        for (int k = top - 1; k >= 0; k--) {
            if ((n & (1 << k)) != 0) sb.append((char) (base + k));
        }
        return to;
    }
}
