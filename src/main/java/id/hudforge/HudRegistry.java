package id.hudforge;

import id.hudforge.model.ElementDef;
import id.hudforge.model.HudDef;
import id.hudforge.pack.PackBuilder;
import id.hudforge.pack.PackResult;
import id.hudforge.pack.TextureStore;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.logging.Logger;
import java.util.stream.Stream;

/** Loads/saves HUD files and owns the most recently built resource pack. */
public final class HudRegistry {

    private final Path hudDir;
    private final TextureStore textures;
    private final Logger log;
    private volatile PackBuilder builder;

    private volatile Map<String, HudDef> huds = Map.of();
    private volatile PackResult pack;

    public HudRegistry(Path hudDir, TextureStore textures, PackBuilder builder, Logger log) throws IOException {
        this.hudDir = hudDir;
        this.textures = textures;
        this.builder = builder;
        this.log = log;
        Files.createDirectories(hudDir);
    }

    public TextureStore textures() {
        return textures;
    }

    public void setBuilder(PackBuilder builder) {
        this.builder = builder;
    }

    public Collection<HudDef> all() {
        return huds.values();
    }

    public HudDef get(String id) {
        return huds.get(id);
    }

    public PackResult pack() {
        return pack;
    }

    public synchronized PackResult reloadAll() throws IOException {
        Map<String, HudDef> loaded = new TreeMap<>();
        try (Stream<Path> s = Files.list(hudDir)) {
            List<Path> files = s.filter(f -> f.getFileName().toString().endsWith(".yml"))
                    .sorted(Comparator.comparing(Path::toString)).toList();
            for (Path f : files) {
                String name = f.getFileName().toString();
                String id = name.substring(0, name.length() - 4);
                try {
                    YamlConfiguration yc = YamlConfiguration.loadConfiguration(f.toFile());
                    loaded.put(id, HudDef.parse(id, yc.getValues(false)));
                } catch (RuntimeException e) {
                    log.warning("Skipping HUD file " + name + ": " + e.getMessage());
                }
            }
        }
        this.huds = loaded;
        return rebuildPack();
    }

    public synchronized PackResult rebuildPack() throws IOException {
        PackResult r = builder.build(huds.values());
        this.pack = r;
        for (String w : r.warnings) log.warning("[pack] " + w);
        return r;
    }

    /** Validates, saves and activates a HUD, then rebuilds the pack. */
    public synchronized PackResult put(String id, Map<String, Object> body) throws IOException {
        HudDef def = HudDef.parse(id, body);
        YamlConfiguration yc = new YamlConfiguration();
        for (Map.Entry<String, Object> e : def.toMap().entrySet()) yc.set(e.getKey(), e.getValue());
        yc.save(fileFor(id).toFile());
        Map<String, HudDef> copy = new TreeMap<>(huds);
        copy.put(id, def);
        this.huds = copy;
        return rebuildPack();
    }

    public synchronized boolean delete(String id) throws IOException {
        if (!ElementDef.ID.matcher(id).matches()) return false;
        boolean existed = Files.deleteIfExists(fileFor(id));
        Map<String, HudDef> copy = new TreeMap<>(huds);
        copy.remove(id);
        this.huds = copy;
        rebuildPack();
        return existed;
    }

    public List<HudDef> sorted() {
        return new ArrayList<>(huds.values());
    }

    private Path fileFor(String id) {
        if (!ElementDef.ID.matcher(id).matches()) throw new IllegalArgumentException("Invalid HUD id");
        return hudDir.resolve(id + ".yml");
    }
}
