package cn.minerealms.phyworks.minecraft;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.ballistics.*;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Authoring inputs freeze on server start. Runtime reloads cannot mutate a shot's rules. */
public final class BallisticsData {
    private static final Map<String, JsonObject> JAVA = new LinkedHashMap<>();
    private static Map<String, ProjectileSpec> ammo = Map.of();
    private static BallisticSettings settings = BallisticSettings.DEFAULT;

    /** Java/KubeJS server scripts. Data-pack entries take precedence at the next world start. */
    public static synchronized void register(String id, String json) {
        if (id == null || !id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") || json == null || json.length() > 65_536)
            throw new IllegalArgumentException("Invalid ballistic definition");
        if (JAVA.size() >= 256 && !JAVA.containsKey(id)) throw new IllegalArgumentException("Too many ballistic definitions");
        JsonObject data = JsonParser.parseString(json).getAsJsonObject();
        if (id.equals("phyworks:settings")) parseSettings(data); else parseAmmo(data);
        JAVA.put(id, data.deepCopy());
    }

    static synchronized void start(MinecraftServer server) {
        Map<String, JsonObject> data = new LinkedHashMap<>(JAVA);
        cn.minerealms.phyworks.compat.kubejs.ScriptPhysicsDefinitions.ballistics().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry->{
            if(data.size()<256||data.containsKey(entry.getKey()))data.put(entry.getKey(),entry.getValue());
            else PhyWorks.LOGGER.error("Ballistic limit reached; skipping script {}",entry.getKey());
        });
        server.getResourceManager().listResources("phyworks_ballistics", key -> key.getPath().endsWith(".json"))
                .entrySet().stream().sorted(Map.Entry.comparingByKey(java.util.Comparator.comparing(Object::toString)))
                .limit(256).forEach(entry -> {
                    String path = entry.getKey().getPath();
                    String id = entry.getKey().getNamespace() + ":" + path.substring("phyworks_ballistics/".length(), path.length() - 5);
                    try (var stream = entry.getValue().open()) {
                        byte[] bytes = stream.readNBytes(65_537);
                        if (bytes.length > 65_536) throw new IllegalArgumentException("Ballistic JSON exceeds 64 KiB");
                        JsonObject value = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
                        if (id.equals("phyworks:settings")) parseSettings(value); else parseAmmo(value);
                        if (data.size() >= 256 && !data.containsKey(id)) throw new IllegalArgumentException("Too many ballistic definitions");
                        data.put(id, value);
                    } catch (Exception failure) { PhyWorks.LOGGER.error("Invalid ballistic definition {}", id, failure); }
                });
        settings = data.containsKey("phyworks:settings") ? parseSettings(data.remove("phyworks:settings")) : BallisticSettings.DEFAULT;
        Map<String, ProjectileSpec> next = new LinkedHashMap<>(cn.minerealms.phyworks.compat.tacz.TaczProjectilePresets.all());
        data.forEach((id, value) -> next.put(id, parseAmmo(value)));
        ammo = Map.copyOf(next);
        PhyWorks.LOGGER.info("Frozen ballistic settings: enabled={}, ammoOverrides={}, penetration={}, ricochet={}",
                settings.enabled(), ammo.size(), settings.penetration(), settings.ricochet());
    }

    public static BallisticSettings settings() { return settings; }
    public static ProjectileSpec projectile(String ammoId, String gunId) {
        return ammo.getOrDefault(gunId, ammo.getOrDefault(ammoId, ProjectileSpec.DEFAULT));
    }
    static void stop() { ammo = Map.of(); settings = BallisticSettings.DEFAULT; }

    public static ProjectileSpec parseAmmo(JsonObject json) {
        fields(json, List.of("massGrams", "diameterMm", "penetrationFactor", "ricochetRetention"));
        var d = ProjectileSpec.DEFAULT;
        return new ProjectileSpec(value(json, "massGrams", d.massKg() * 1000) / 1000,
                value(json, "diameterMm", d.diameterM() * 1000) / 1000,
                value(json, "penetrationFactor", d.penetrationFactor()), value(json, "ricochetRetention", d.ricochetRetention()));
    }

    public static BallisticSettings parseSettings(JsonObject json) {
        fields(json, List.of("enabled", "penetration", "ricochet", "impulse", "particles", "logHits", "resistanceScale",
                "fallbackThicknessM", "maxThicknessM", "minEnergyJ", "maxInteractions", "maxTraceM"));
        var d = BallisticSettings.DEFAULT;
        double count = value(json, "maxInteractions", d.maxInteractions());
        if (count != Math.rint(count)) throw new IllegalArgumentException("maxInteractions must be an integer");
        return new BallisticSettings(bool(json, "enabled", d.enabled()), bool(json, "penetration", d.penetration()),
                bool(json, "ricochet", d.ricochet()), bool(json, "impulse", d.impulse()), bool(json, "particles", d.particles()),
                bool(json, "logHits", d.logHits()), value(json, "resistanceScale", d.resistanceScale()),
                value(json, "fallbackThicknessM", d.fallbackThicknessM()), value(json, "maxThicknessM", d.maxThicknessM()),
                value(json, "minEnergyJ", d.minEnergyJ()), (int) count, value(json, "maxTraceM", d.maxTraceM()));
    }

    private static void fields(JsonObject json, List<String> allowed) {
        for (String field : json.keySet()) if (!allowed.contains(field)) throw new IllegalArgumentException("Unknown ballistic field: " + field);
    }
    private static double value(JsonObject json, String key, double fallback) {
        if (!json.has(key)) return fallback;
        if (!json.get(key).isJsonPrimitive() || !json.getAsJsonPrimitive(key).isNumber())
            throw new IllegalArgumentException(key + " must be numeric");
        return json.get(key).getAsDouble();
    }
    private static boolean bool(JsonObject json, String key, boolean fallback) {
        if (!json.has(key)) return fallback;
        if (!json.get(key).isJsonPrimitive() || !json.getAsJsonPrimitive(key).isBoolean())
            throw new IllegalArgumentException(key + " must be boolean");
        return json.get(key).getAsBoolean();
    }
    private BallisticsData() { }
}
