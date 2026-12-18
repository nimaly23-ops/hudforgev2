package id.hudforge.model;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A named HUD layout made of elements. */
public final class HudDef {

    public final String id;
    public final boolean enabled;
    public final String permission; // empty = everyone
    public final List<ElementDef> elements;

    private HudDef(String id, boolean enabled, String permission, List<ElementDef> elements) {
        this.id = id;
        this.enabled = enabled;
        this.permission = permission;
        this.elements = elements;
    }

    /**
     * @param forcedId when not null, the HUD id is taken from here (file name / URL) and must match the body if present
     */
    public static HudDef parse(String forcedId, Map<?, ?> m) {
        String id = forcedId != null ? forcedId : String.valueOf(m.get("id"));
        if (!ElementDef.ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid HUD id '" + id + "' (use a-z 0-9 _ -, max 32)");
        }
        Object bodyId = m.get("id");
        if (forcedId != null && bodyId != null && !forcedId.equals(String.valueOf(bodyId))) {
            throw new IllegalArgumentException("HUD id in body ('" + bodyId + "') does not match '" + forcedId + "'");
        }
        Object en = m.get("enabled");
        boolean enabled = en == null || Boolean.parseBoolean(String.valueOf(en));
        Object perm = m.get("permission");
        String permission = perm == null ? "" : String.valueOf(perm).trim();

        List<ElementDef> els = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Object raw = m.get("elements");
        if (raw instanceof List<?> list) {
            if (list.size() > 200) throw new IllegalArgumentException("Max 200 elements per HUD");
            for (Object o : list) {
                if (!(o instanceof Map<?, ?> em)) throw new IllegalArgumentException("Each element must be an object");
                ElementDef el = ElementDef.parse(em);
                if (!seen.add(el.id)) throw new IllegalArgumentException("Duplicate element id '" + el.id + "'");
                els.add(el);
            }
        }
        return new HudDef(id, enabled, permission, List.copyOf(els));
    }

    public Map<String, Object> toMap() {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("id", id);
        o.put("enabled", enabled);
        o.put("permission", permission);
        List<Map<String, Object>> list = new ArrayList<>();
        for (ElementDef e : elements) list.add(e.toMap());
        o.put("elements", list);
        return o;
    }
}
