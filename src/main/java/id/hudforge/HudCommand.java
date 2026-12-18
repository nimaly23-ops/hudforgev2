package id.hudforge;

import id.hudforge.pack.PackResult;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class HudCommand implements CommandExecutor, TabCompleter {

    private final HudForgePlugin plugin;

    HudCommand(HudForgePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        String sub = a.length == 0 ? "info" : a[0].toLowerCase(Locale.ROOT);
        try {
            switch (sub) {
                case "toggle" -> {
                    if (!(s instanceof Player p)) {
                        s.sendMessage("Players only.");
                        return true;
                    }
                    if (!p.hasPermission("hudforge.toggle")) return deny(s);
                    boolean nowVisible = plugin.prefs().isHidden(p.getUniqueId());
                    plugin.setHudVisible(p, nowVisible);
                    p.sendMessage("HUD " + (nowVisible ? "enabled." : "disabled."));
                }
                case "info" -> {
                    PackResult pack = plugin.registry().pack();
                    s.sendMessage("HudForge: " + plugin.registry().all().size() + " HUD(s), PlaceholderAPI "
                            + (plugin.placeholders().hasPapi() ? "yes" : "no") + ", pack "
                            + (pack == null ? "-" : pack.sha1.substring(0, 8) + " (" + pack.zip.length / 1024 + " KiB)"));
                    s.sendMessage("Commands: /hud toggle" + (s.hasPermission("hudforge.admin")
                            ? ", reload, pack <build|send [player]>, editor, token" : ""));
                }
                case "reload" -> {
                    if (!s.hasPermission("hudforge.admin")) return deny(s);
                    plugin.reloadEverything();
                    PackResult pack = plugin.registry().pack();
                    s.sendMessage("Reloaded. " + plugin.registry().all().size() + " HUD(s), pack " + pack.sha1.substring(0, 8)
                            + (pack.warnings.isEmpty() ? "" : ", " + pack.warnings.size() + " warning(s), see console"));
                }
                case "pack" -> {
                    if (!s.hasPermission("hudforge.admin")) return deny(s);
                    String what = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "build";
                    if (what.equals("build")) {
                        PackResult r = plugin.registry().rebuildPack();
                        s.sendMessage("Pack built: sha1 " + r.sha1 + ", " + r.zip.length / 1024 + " KiB, "
                                + r.warnings.size() + " warning(s).");
                    } else if (what.equals("send")) {
                        if (plugin.packUrl() == null) {
                            s.sendMessage("No pack URL. Set pack.url or rest.public-url in config.yml.");
                            return true;
                        }
                        if (a.length > 2) {
                            Player t = Bukkit.getPlayerExact(a[2]);
                            if (t == null) {
                                s.sendMessage("Player not online.");
                                return true;
                            }
                            plugin.sendPack(t);
                            s.sendMessage("Pack sent to " + t.getName() + ".");
                        } else {
                            s.sendMessage("Pack sent to " + plugin.sendPackToAll() + " player(s).");
                        }
                    } else {
                        s.sendMessage("Usage: /hud pack <build|send [player]>");
                    }
                }
                case "editor" -> {
                    if (!s.hasPermission("hudforge.admin")) return deny(s);
                    String pub = plugin.getConfig().getString("rest.public-url", "").trim();
                    String base = pub.isEmpty()
                            ? "http://" + plugin.getConfig().getString("rest.bind", "127.0.0.1") + ":" + plugin.getConfig().getInt("rest.port", 8765)
                            : pub.replaceAll("/+$", "");
                    s.sendMessage("Editor: " + base + "/#token=" + plugin.getConfig().getString("rest.token"));
                    s.sendMessage("Keep this link private: the token gives full control over your HUDs.");
                }
                case "token" -> {
                    if (!s.hasPermission("hudforge.admin")) return deny(s);
                    plugin.regenerateToken();
                    s.sendMessage("New API token generated. Use /hud editor to get a fresh link.");
                }
                default -> s.sendMessage("Unknown subcommand. Try /hud info");
            }
        } catch (IOException e) {
            s.sendMessage("Error: " + e.getMessage());
        }
        return true;
    }

    private static boolean deny(CommandSender s) {
        s.sendMessage("You do not have permission.");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            out.add("toggle");
            out.add("info");
            if (s.hasPermission("hudforge.admin")) out.addAll(List.of("reload", "pack", "editor", "token"));
        } else if (a.length == 2 && a[0].equalsIgnoreCase("pack") && s.hasPermission("hudforge.admin")) {
            out.addAll(List.of("build", "send"));
        } else if (a.length == 3 && a[0].equalsIgnoreCase("pack") && a[1].equalsIgnoreCase("send")) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        }
        String prefix = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(prefix));
        return out;
    }
}
