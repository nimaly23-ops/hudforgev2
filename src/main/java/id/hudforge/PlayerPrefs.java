package id.hudforge;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/** Remembers which players switched their HUD off. */
public final class PlayerPrefs {

    private final File file;
    private final Logger log;
    private final Set<UUID> hidden = ConcurrentHashMap.newKeySet();

    public PlayerPrefs(File file, Logger log) {
        this.file = file;
        this.log = log;
        if (file.isFile()) {
            YamlConfiguration yc = YamlConfiguration.loadConfiguration(file);
            for (String s : yc.getStringList("hidden")) {
                try {
                    hidden.add(UUID.fromString(s));
                } catch (IllegalArgumentException ignored) {
                    // skip corrupt entry
                }
            }
        }
    }

    public boolean isHidden(UUID id) {
        return hidden.contains(id);
    }

    public void setHidden(UUID id, boolean value) {
        if (value) hidden.add(id);
        else hidden.remove(id);
        save();
    }

    public synchronized void save() {
        YamlConfiguration yc = new YamlConfiguration();
        List<String> list = hidden.stream().map(UUID::toString).sorted().toList();
        yc.set("hidden", list);
        try {
            file.getParentFile().mkdirs();
            yc.save(file);
        } catch (IOException e) {
            log.warning("Could not save " + file.getName() + ": " + e.getMessage());
        }
    }
}
