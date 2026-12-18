package id.hudforge.placeholder;

import me.clip.placeholderapi.PlaceholderAPI;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves %placeholders% for a player. Order: placeholders registered through the HudForge API,
 * then (if installed) PlaceholderAPI, otherwise a small built-in set so the plugin works standalone.
 */
public final class Placeholders {

    private static final Pattern TOKEN = Pattern.compile("%([A-Za-z0-9_:.\\-]+)%");
    private static final Pattern COMPARE = Pattern.compile("^(.+?)\\s*(>=|<=|==|!=|>|<)\\s*(.+)$");

    private final Map<String, Function<Player, String>> custom = new ConcurrentHashMap<>();
    private final boolean papi;

    public Placeholders(boolean papiPresent) {
        this.papi = papiPresent;
        if (!papiPresent) registerBuiltins();
    }

    public boolean hasPapi() {
        return papi;
    }

    public void register(String name, Function<Player, String> fn) {
        custom.put(name.toLowerCase(Locale.ROOT), fn);
    }

    public void unregister(String name) {
        custom.remove(name.toLowerCase(Locale.ROOT));
    }

    /** Replaces every %token% in the text. */
    public String parse(Player p, String text) {
        return parse(p, text, null);
    }

    /**
     * @param escaper applied to each resolved value (used to neutralise MiniMessage tags in player-controlled values)
     */
    public String parse(Player p, String text, UnaryOperator<String> escaper) {
        if (text == null || text.indexOf('%') < 0) return text == null ? "" : text;
        Matcher m = TOKEN.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String token = m.group(0);
            String value = resolve(p, m.group(1), token);
            if (value == null) value = token;
            else if (escaper != null) value = escaper.apply(value);
            m.appendReplacement(sb, Matcher.quoteReplacement(value));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private String resolve(Player p, String name, String token) {
        Function<Player, String> fn = custom.get(name.toLowerCase(Locale.ROOT));
        if (fn != null) {
            try {
                return fn.apply(p);
            } catch (RuntimeException e) {
                return "";
            }
        }
        if (papi) {
            String out = PapiBridge.apply(p, token);
            return out.equals(token) ? null : out;
        }
        return null;
    }

    public double number(Player p, String expr) {
        String s = parse(p, expr).trim();
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            // tolerate things like "20 HP" or "1,5"
            StringBuilder b = new StringBuilder();
            for (char c : s.replace(',', '.').toCharArray()) {
                if ((c >= '0' && c <= '9') || c == '.' || (c == '-' && b.length() == 0)) b.append(c);
                else if (b.length() > 0) break;
            }
            try {
                return b.length() == 0 ? 0 : Double.parseDouble(b.toString());
            } catch (NumberFormatException e2) {
                return 0;
            }
        }
    }

    /** Evaluates "%a% > 5", "%x% == yes" or a bare value (true unless empty / false / 0). */
    public boolean test(Player p, String condition) {
        String c = parse(p, condition).trim();
        Matcher m = COMPARE.matcher(c);
        if (!m.matches()) {
            return !(c.isEmpty() || c.equalsIgnoreCase("false") || c.equals("0"));
        }
        String l = m.group(1).trim();
        String op = m.group(2);
        String r = m.group(3).trim();
        Double ln = tryNum(l);
        Double rn = tryNum(r);
        if (ln != null && rn != null) {
            return switch (op) {
                case ">" -> ln > rn;
                case "<" -> ln < rn;
                case ">=" -> ln >= rn;
                case "<=" -> ln <= rn;
                case "==" -> ln.doubleValue() == rn.doubleValue();
                default -> ln.doubleValue() != rn.doubleValue();
            };
        }
        return switch (op) {
            case "==" -> l.equalsIgnoreCase(r);
            case "!=" -> !l.equalsIgnoreCase(r);
            default -> false;
        };
    }

    private static Double tryNum(String s) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void registerBuiltins() {
        register("player_name", Player::getName);
        register("player_health", p -> String.valueOf(Math.round(p.getHealth() * 10.0) / 10.0));
        // getMaxHealth() is deprecated but avoids the Attribute enum, which was renamed in newer versions
        register("player_max_health", p -> String.valueOf(Math.round(p.getMaxHealth() * 10.0) / 10.0));
        register("player_food_level", p -> String.valueOf(p.getFoodLevel()));
        register("player_level", p -> String.valueOf(p.getLevel()));
        register("player_exp", p -> String.valueOf(p.getExp()));
        register("player_remaining_air", p -> String.valueOf(p.getRemainingAir()));
        register("player_max_air", p -> String.valueOf(p.getMaximumAir()));
        register("player_world", p -> p.getWorld().getName());
        register("server_online", p -> String.valueOf(Bukkit.getOnlinePlayers().size()));
    }

    /** Isolated so PlaceholderAPI classes are only loaded when the plugin is installed. */
    private static final class PapiBridge {
        static String apply(Player p, String text) {
            return PlaceholderAPI.setPlaceholders(p, text);
        }
    }
}
