package id.hudforge;

import id.hudforge.api.HudForgeAPI;
import id.hudforge.pack.PackBuilder;
import id.hudforge.pack.TextureStore;
import id.hudforge.placeholder.Placeholders;
import id.hudforge.render.HudRenderer;
import id.hudforge.rest.RestServer;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;

public final class HudForgePlugin extends JavaPlugin implements Listener {

    private TextureStore textures;
    private HudRegistry registry;
    private Placeholders placeholders;
    private PlayerPrefs prefs;
    private HudRenderer renderer;
    private RestServer rest;

    @Override
    public void onEnable() {
        System.setProperty("java.awt.headless", "true");
        saveDefaultConfig();
        ensureToken();

        Path data = getDataFolder().toPath();
        try {
            textures = new TextureStore(data.resolve("textures"));
            Files.createDirectories(data.resolve("extra-pack"));
            registry = new HudRegistry(data.resolve("huds"), textures, newBuilder(), getLogger());
            boolean fresh = !Files.exists(data.resolve("huds").resolve("example.yml"))
                    && registry.all().isEmpty()
                    && isDirEmpty(data.resolve("huds"));
            if (fresh) ExampleContent.install(registry, textures);
            registry.reloadAll();
        } catch (IOException e) {
            getLogger().severe("Could not initialise HudForge: " + e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        boolean papi = Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null;
        placeholders = new Placeholders(papi);
        getLogger().info(papi ? "PlaceholderAPI found." : "PlaceholderAPI not found, using the built-in placeholder set.");

        prefs = new PlayerPrefs(new File(getDataFolder(), "data.yml"), getLogger());
        renderer = new HudRenderer(this, registry, placeholders, prefs,
                getConfig().getInt("render.interval-ticks", 4), getConfig().getInt("render.resend-ticks", 40));
        renderer.start();

        new HudForgeAPI(this);
        HudCommand cmd = new HudCommand(this);
        getCommand("hudforge").setExecutor(cmd);
        getCommand("hudforge").setTabCompleter(cmd);
        getServer().getPluginManager().registerEvents(this, this);

        startRest();
        getLogger().info("Loaded " + registry.all().size() + " HUD(s). Pack sha1: "
                + (registry.pack() == null ? "-" : registry.pack().sha1));
    }

    @Override
    public void onDisable() {
        if (rest != null) rest.stop();
        if (renderer != null) renderer.stop();
        if (prefs != null) prefs.save();
        HudForgeAPI.shutdown();
    }

    // ------------------------------------------------------------------ pieces used by other classes

    public HudRegistry registry() {
        return registry;
    }

    public Placeholders placeholders() {
        return placeholders;
    }

    public PlayerPrefs prefs() {
        return prefs;
    }

    public void reloadEverything() throws IOException {
        reloadConfig();
        registry.setBuilder(newBuilder());
        registry.reloadAll();
        if (rest != null) rest.stop();
        startRest();
    }

    public void setHudVisible(Player p, boolean visible) {
        prefs.setHidden(p.getUniqueId(), !visible);
        if (!visible) renderer.clear(p);
        else renderer.forget(p.getUniqueId());
    }

    /** @return the URL players should download the pack from, or null if none is configured */
    public String packUrl() {
        String url = getConfig().getString("pack.url", "").trim();
        if (!url.isEmpty()) return url;
        String pub = getConfig().getString("rest.public-url", "").trim();
        if (pub.isEmpty() || !getConfig().getBoolean("rest.enabled", true)) return null;
        while (pub.endsWith("/")) pub = pub.substring(0, pub.length() - 1);
        return pub + "/pack.zip";
    }

    public boolean sendPack(Player p) {
        String url = packUrl();
        if (url == null || registry.pack() == null) return false;
        // The hash in the query string only busts caches in front of the server; clients verify with the real sha1.
        String full = url.contains("?") ? url : url + "?h=" + registry.pack().sha1.substring(0, 8);
        p.setResourcePack(full, registry.pack().sha1Bytes,
                MiniMessage.miniMessage().deserialize(getConfig().getString("pack.prompt", "")),
                getConfig().getBoolean("pack.force", false));
        return true;
    }

    /** Must be called on the main thread. @return number of players the pack was sent to */
    public int sendPackToAll() {
        int n = 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (sendPack(p)) n++;
        }
        return n;
    }

    // ------------------------------------------------------------------ events

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (!getConfig().getBoolean("pack.send-on-join", false)) return;
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (p.isOnline() && !sendPack(p)) {
                getLogger().warning("pack.send-on-join is on but no URL is known. Set pack.url or rest.public-url.");
            }
        }, 20L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        renderer.forget(e.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ internals

    private PackBuilder newBuilder() {
        var c = getConfig();
        return new PackBuilder(textures, getDataFolder().toPath().resolve("extra-pack"),
                new PackBuilder.Settings(c.getInt("pack.pack-format", 34), c.getInt("pack.min-format", 0),
                        c.getInt("pack.max-format", 0), c.getString("pack.description", "HudForge HUD pack"),
                        c.getInt("pack.glyph-advance-extra", 1)));
    }

    private void startRest() {
        if (!getConfig().getBoolean("rest.enabled", true)) return;
        rest = new RestServer(this);
        String bind = getConfig().getString("rest.bind", "127.0.0.1");
        int port = getConfig().getInt("rest.port", 8765);
        try {
            rest.start(bind, port);
            getLogger().info("Web editor + REST API on http://" + bind + ":" + port + "/  (run /hudforge editor in-game or console)");
            if (!bind.equals("127.0.0.1") && !bind.equals("localhost")) {
                getLogger().warning("REST is bound to " + bind + " over plain HTTP: the API token can be sniffed. "
                        + "Put it behind an HTTPS reverse proxy or an SSH tunnel.");
            }
        } catch (IOException e) {
            getLogger().severe("Could not start REST server on " + bind + ":" + port + ": " + e.getMessage());
            rest = null;
        }
    }

    public String regenerateToken() {
        getConfig().set("rest.token", newToken());
        saveConfig();
        return getConfig().getString("rest.token");
    }

    private void ensureToken() {
        if (getConfig().getString("rest.token", "").isEmpty()) {
            getConfig().set("rest.token", newToken());
            saveConfig();
        }
    }

    private static String newToken() {
        byte[] b = new byte[24];
        new SecureRandom().nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private static boolean isDirEmpty(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return true;
        try (var s = Files.list(dir)) {
            return s.findAny().isEmpty();
        }
    }
}
