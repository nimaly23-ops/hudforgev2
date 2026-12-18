package id.hudforge.rest;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import id.hudforge.HudForgePlugin;
import id.hudforge.model.HudDef;
import id.hudforge.pack.PackResult;
import id.hudforge.pack.TextureStore;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Small embedded HTTP server (JDK built-in, no dependencies): serves the web editor, the generated pack and a
 * token-protected JSON API used by the editor.
 */
public final class RestServer {

    private static final int MAX_JSON = 512 * 1024;
    private static final int MAX_PNG = 1024 * 1024;
    private static final Gson GSON = new Gson();

    private final HudForgePlugin plugin;
    private HttpServer server;
    private ExecutorService pool;

    public RestServer(HudForgePlugin plugin) {
        this.plugin = plugin;
    }

    public void start(String bind, int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(bind, port), 0);
        pool = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "HudForge-REST");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(pool);
        server.createContext("/", this::handle);
        server.start();
    }

    public void stop() {
        if (server != null) server.stop(0);
        if (pool != null) pool.shutdownNow();
    }

    // ------------------------------------------------------------------ routing

    private void handle(HttpExchange ex) throws IOException {
        try {
            cors(ex);
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getPath();
            if (method.equals("OPTIONS")) {
                ex.sendResponseHeaders(204, -1);
                return;
            }
            if (path.equals("/") || path.equals("/index.html")) {
                serveEditor(ex);
            } else if (path.equals("/pack.zip")) {
                servePack(ex);
            } else if (path.startsWith("/api/")) {
                authenticate(ex);
                api(ex, method, path.substring(5));
            } else {
                json(ex, 404, error("Not found"));
            }
        } catch (HttpError e) {
            json(ex, e.status, error(e.getMessage()));
        } catch (IllegalArgumentException e) {
            json(ex, 400, error(e.getMessage()));
        } catch (Exception e) {
            plugin.getLogger().warning("REST error on " + ex.getRequestURI().getPath() + ": " + e);
            json(ex, 500, error("Internal error"));
        } finally {
            ex.close();
        }
    }

    private void api(HttpExchange ex, String method, String path) throws Exception {
        String[] seg = path.split("/", 2);
        String head = seg[0];
        String rest = seg.length > 1 ? seg[1] : "";

        switch (head) {
            case "status" -> {
                requireMethod(method, "GET");
                PackResult pack = plugin.registry().pack();
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("plugin", plugin.getDescription().getVersion());
                o.put("placeholderApi", plugin.placeholders().hasPapi());
                o.put("huds", plugin.registry().all().size());
                o.put("packSha1", pack == null ? null : pack.sha1);
                o.put("packSize", pack == null ? 0 : pack.zip.length);
                o.put("packWarnings", pack == null ? List.of() : pack.warnings);
                json(ex, 200, o);
            }
            case "huds" -> huds(ex, method, rest);
            case "textures" -> textures(ex, method, rest);
            case "pack" -> {
                if (!rest.equals("build")) throw new HttpError(404, "Not found");
                requireMethod(method, "POST");
                PackResult r = plugin.registry().rebuildPack();
                boolean push = "true".equals(query(ex).get("push"));
                int pushed = 0;
                if (push) pushed = sync(() -> plugin.sendPackToAll());
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("sha1", r.sha1);
                o.put("size", r.zip.length);
                o.put("warnings", r.warnings);
                o.put("pushedTo", pushed);
                json(ex, 200, o);
            }
            case "parse" -> {
                requireMethod(method, "POST");
                Map<String, Object> body = readJson(ex);
                String player = String.valueOf(body.getOrDefault("player", ""));
                String text = String.valueOf(body.getOrDefault("text", ""));
                String result = sync(() -> {
                    Player p = Bukkit.getPlayerExact(player);
                    if (p == null) throw new IllegalArgumentException("Player not online: " + player);
                    return plugin.placeholders().parse(p, text);
                });
                json(ex, 200, Map.of("result", result));
            }
            default -> throw new HttpError(404, "Not found");
        }
    }

    private void huds(HttpExchange ex, String method, String id) throws Exception {
        if (id.isEmpty()) {
            requireMethod(method, "GET");
            List<Map<String, Object>> list = new ArrayList<>();
            for (HudDef h : plugin.registry().all()) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("id", h.id);
                o.put("enabled", h.enabled);
                o.put("elements", h.elements.size());
                list.add(o);
            }
            json(ex, 200, list);
            return;
        }
        switch (method) {
            case "GET" -> {
                HudDef h = plugin.registry().get(id);
                if (h == null) throw new HttpError(404, "HUD not found");
                json(ex, 200, h.toMap());
            }
            case "PUT" -> {
                Map<String, Object> body = readJson(ex);
                PackResult r = plugin.registry().put(id, body);
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("ok", true);
                o.put("packSha1", r.sha1);
                o.put("warnings", r.warnings);
                json(ex, 200, o);
            }
            case "DELETE" -> {
                if (!plugin.registry().delete(id)) throw new HttpError(404, "HUD not found");
                json(ex, 200, Map.of("ok", true));
            }
            default -> throw new HttpError(405, "Method not allowed");
        }
    }

    private void textures(HttpExchange ex, String method, String name) throws Exception {
        TextureStore store = plugin.registry().textures();
        if (name.isEmpty()) {
            requireMethod(method, "GET");
            List<Map<String, Object>> list = new ArrayList<>();
            for (TextureStore.Info i : store.list()) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("name", i.name());
                o.put("width", i.width());
                o.put("height", i.height());
                o.put("size", i.size());
                list.add(o);
            }
            json(ex, 200, list);
            return;
        }
        if (!TextureStore.validName(name)) throw new HttpError(400, "Invalid texture name");
        switch (method) {
            case "GET" -> {
                byte[] data = store.readBytes(name);
                if (data == null) throw new HttpError(404, "Texture not found");
                bytes(ex, 200, "image/png", data);
            }
            case "PUT" -> {
                byte[] data = readBody(ex, MAX_PNG);
                if (data.length < 8 || (data[0] & 0xFF) != 0x89 || data[1] != 'P' || data[2] != 'N' || data[3] != 'G') {
                    throw new HttpError(400, "Body must be a PNG file");
                }
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(data));
                if (img == null) throw new HttpError(400, "Unreadable PNG");
                if (img.getWidth() > 1024 || img.getHeight() > 512) throw new HttpError(400, "Texture too large (max 1024x512)");
                store.write(name, data);
                json(ex, 200, Map.of("ok", true, "width", img.getWidth(), "height", img.getHeight()));
            }
            case "DELETE" -> {
                if (!store.delete(name)) throw new HttpError(404, "Texture not found");
                json(ex, 200, Map.of("ok", true));
            }
            default -> throw new HttpError(405, "Method not allowed");
        }
    }

    // ------------------------------------------------------------------ static content

    private void serveEditor(HttpExchange ex) throws IOException {
        try (InputStream in = plugin.getResource("web/index.html")) {
            if (in == null) throw new HttpError(404, "Editor not bundled");
            bytes(ex, 200, "text/html; charset=utf-8", in.readAllBytes());
        }
    }

    private void servePack(HttpExchange ex) throws IOException {
        PackResult p = plugin.registry().pack();
        if (p == null) throw new HttpError(404, "Pack not built yet");
        ex.getResponseHeaders().set("Cache-Control", "no-cache");
        bytes(ex, 200, "application/zip", p.zip);
    }

    // ------------------------------------------------------------------ helpers

    private void authenticate(HttpExchange ex) {
        String h = ex.getRequestHeaders().getFirst("Authorization");
        String expected = plugin.getConfig().getString("rest.token", "");
        boolean ok = h != null && h.startsWith("Bearer ") && !expected.isEmpty()
                && MessageDigest.isEqual(h.substring(7).trim().getBytes(StandardCharsets.UTF_8),
                expected.getBytes(StandardCharsets.UTF_8));
        if (!ok) {
            try {
                Thread.sleep(250); // slow down guessing
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            throw new HttpError(401, "Missing or wrong token");
        }
    }

    private void cors(HttpExchange ex) {
        String origin = plugin.getConfig().getString("rest.cors-origin", "");
        if (origin.isEmpty()) return;
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", origin);
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Authorization, Content-Type");
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, PUT, POST, DELETE, OPTIONS");
    }

    private static void requireMethod(String actual, String expected) {
        if (!actual.equals(expected)) throw new HttpError(405, "Method not allowed");
    }

    private <T> T sync(Callable<T> c) throws Exception {
        try {
            return Bukkit.getScheduler().callSyncMethod(plugin, c).get(10, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException e) {
            if (e.getCause() instanceof Exception cause) throw cause;
            throw e;
        }
    }

    private static Map<String, Object> readJson(HttpExchange ex) throws IOException {
        String s = new String(readBody(ex, MAX_JSON), StandardCharsets.UTF_8);
        try {
            Map<String, Object> m = GSON.fromJson(s, new TypeToken<Map<String, Object>>() {}.getType());
            if (m == null) throw new HttpError(400, "Empty JSON body");
            return m;
        } catch (com.google.gson.JsonParseException e) {
            throw new HttpError(400, "Invalid JSON");
        }
    }

    private static byte[] readBody(HttpExchange ex, int max) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            byte[] data = in.readNBytes(max + 1);
            if (data.length > max) throw new HttpError(413, "Body too large");
            return data;
        }
    }

    private static Map<String, String> query(HttpExchange ex) {
        Map<String, String> m = new HashMap<>();
        String q = ex.getRequestURI().getRawQuery();
        if (q == null) return m;
        for (String part : q.split("&")) {
            int i = part.indexOf('=');
            String k = i < 0 ? part : part.substring(0, i);
            String v = i < 0 ? "" : part.substring(i + 1);
            m.put(URLDecoder.decode(k, StandardCharsets.UTF_8), URLDecoder.decode(v, StandardCharsets.UTF_8));
        }
        return m;
    }

    private static Map<String, Object> error(String msg) {
        return Map.of("error", msg == null ? "error" : msg);
    }

    private static void json(HttpExchange ex, int status, Object body) throws IOException {
        bytes(ex, status, "application/json; charset=utf-8", GSON.toJson(body).getBytes(StandardCharsets.UTF_8));
    }

    private static void bytes(HttpExchange ex, int status, String type, byte[] data) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(status, data.length == 0 ? -1 : data.length);
        if (data.length > 0) ex.getResponseBody().write(data);
    }

    private static final class HttpError extends RuntimeException {
        final int status;

        HttpError(int status, String msg) {
            super(msg);
            this.status = status;
        }
    }
}
