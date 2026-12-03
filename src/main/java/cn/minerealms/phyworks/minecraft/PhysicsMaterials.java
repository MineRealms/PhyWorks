package cn.minerealms.phyworks.minecraft;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.PhysicsMaterial;
import cn.minerealms.phyworks.api.SurfaceMaterial;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Frozen contact, penetration, and fracture inputs assigned to Assimp surface keys. */
public final class PhysicsMaterials {
    private static final Map<String, PhysicsMaterial> BUILTIN = builtins();
    private static final Map<String, PhysicsMaterial> JAVA = new LinkedHashMap<>();
    private static volatile Map<String, PhysicsMaterial> active = Map.of();

    /** Also callable from KubeJS startup scripts through Java.loadClass. Takes effect next server session. */
    public static synchronized void register(String id, String json) {
        if (json == null || json.length() > 65_536) throw new IllegalArgumentException("Physics material JSON exceeds 64KiB");
        if (JAVA.size() >= 128 && !JAVA.containsKey(id)) throw new IllegalArgumentException("Too many contact materials");
        JAVA.put(id, parse(id, JsonParser.parseString(json).getAsJsonObject(),
                BUILTIN.getOrDefault(id, PhysicsMaterial.DEFAULT)));
    }

    public static synchronized void register(PhysicsMaterial material) {
        if (JAVA.size() >= 128 && !JAVA.containsKey(material.id())) throw new IllegalArgumentException("Too many contact materials");
        JAVA.put(material.id(), material);
    }

    private static Map<String, PhysicsMaterial> builtins() {
        Map<String, PhysicsMaterial> next = new LinkedHashMap<>();
        next.put("phyworks:default", PhysicsMaterial.DEFAULT);
        next.put("phyworks:steel", preset("phyworks:steel", .6f, .4f, .15f, 7850, 1500, 250, 2, 22, .75f, 800, PhysicsMaterial.ImpactEffect.SPARKS));
        next.put("phyworks:glass", preset("phyworks:glass", .5f, .4f, .05f, 2500, 6000, 50, .3f, 14, .04f, 120, PhysicsMaterial.ImpactEffect.GLASS));
        next.put("phyworks:concrete", preset("phyworks:concrete", .8f, .65f, .02f, 2400, 100, 30, 1.5f, 18, .45f, 500, PhysicsMaterial.ImpactEffect.STONE));
        next.put("phyworks:wood", preset("phyworks:wood", .7f, .55f, .08f, 700, 20, 10, .35f, 10, .12f, 90, PhysicsMaterial.ImpactEffect.WOOD));
        next.put("phyworks:aluminum",preset("phyworks:aluminum",.6f,.4f,.1f,2700,180,95,.65f,18,.2f,60,PhysicsMaterial.ImpactEffect.SPARKS));
        return Map.copyOf(next);
    }

    static synchronized void start(MinecraftServer server) {
        Map<String, PhysicsMaterial> next = new LinkedHashMap<>(BUILTIN);
        JAVA.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            if (next.size() < 128 || next.containsKey(entry.getKey())) next.put(entry.getKey(), entry.getValue());
            else PhyWorks.LOGGER.error("Physics material limit reached; skipping {}", entry.getKey());
        });
        cn.minerealms.phyworks.compat.kubejs.ScriptPhysicsDefinitions.materials().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry->{
            if(next.size()<128||next.containsKey(entry.getKey()))next.put(entry.getKey(),entry.getValue());
            else PhyWorks.LOGGER.error("Physics material limit reached; skipping script {}",entry.getKey());
        });
        server.getResourceManager().listResources("phyworks_materials", id -> id.getPath().endsWith(".json"))
                .entrySet().stream().sorted(Map.Entry.comparingByKey(java.util.Comparator.comparing(Object::toString)))
                .limit(128).forEach(entry -> {
                    String path = entry.getKey().getPath();
                    String id = entry.getKey().getNamespace() + ":" + path.substring("phyworks_materials/".length(), path.length() - 5);
                    try (var input = entry.getValue().open()) {
                        if (next.size() >= 128 && !next.containsKey(id))
                            throw new IllegalArgumentException("Physics material limit reached");
                        byte[] bytes = input.readNBytes(65_537);
                        if (bytes.length > 65_536) throw new IllegalArgumentException("Contact material JSON exceeds 64KiB");
                        next.put(id, parse(id, JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject(),
                                next.getOrDefault(id, PhysicsMaterial.DEFAULT)));
                    } catch (Exception failure) {
                        PhyWorks.LOGGER.error("Invalid contact material {}; retaining preset if available", id, failure);
                    }
                });
        active = Map.copyOf(next);
        PhyWorks.LOGGER.info("Frozen {} physics materials for this server session", active.size());
    }

    public static PhysicsMaterial resolve(String key) {
        String id = key.equals("default") ? "phyworks:default" : key;
        PhysicsMaterial material = active.get(id);
        if (material == null) throw new IllegalArgumentException("Unknown PhyWorks contact material: " + id);
        return material;
    }

    public static Map<String, PhysicsMaterial> presets() { return BUILTIN; }

    public static PhysicsMaterial parse(String id, JsonObject json) {
        return parse(id, json, BUILTIN.getOrDefault(id, PhysicsMaterial.DEFAULT));
    }

    public static JsonObject json(PhysicsMaterial material) {
        JsonObject result = new JsonObject();
        result.addProperty("staticFriction", material.contact().staticFriction());
        result.addProperty("dynamicFriction", material.contact().dynamicFriction());
        result.addProperty("restitution", material.contact().restitution());
        result.addProperty("densityKgM3", material.densityKgM3());
        result.addProperty("hardnessMPa", material.hardnessMPa());
        result.addProperty("yieldStrengthMPa", material.yieldStrengthMPa());
        result.addProperty("penetrationResistance", material.penetrationResistance());
        result.addProperty("ricochetAngleDegrees", material.ricochetAngleDegrees());
        result.addProperty("spallFactor", material.spallFactor());
        result.addProperty("fragmentationThresholdJ", material.fragmentationThresholdJ());
        result.addProperty("impactEffect", material.impactEffect().name());
        JsonObject damage=new JsonObject();var values=material.damage();damage.addProperty("kind",values.kind().name());
        damage.addProperty("tensileStrengthMPa",values.tensileStrengthMPa());damage.addProperty("fractureEnergyJm2",values.fractureEnergyJm2());
        damage.addProperty("specificHeatJkgK",values.specificHeatJkgK());damage.addProperty("meltingKelvin",values.meltingKelvin());result.add("damage",damage);
        return result;
    }

    static void stop() { active = Map.of(); }

    private static PhysicsMaterial parse(String id, JsonObject json, PhysicsMaterial fallback) {
        if (id == null || !id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) throw new IllegalArgumentException("Invalid material ID");
        for (String key : json.keySet()) if (!java.util.List.of("staticFriction", "dynamicFriction", "restitution",
                "densityKgM3", "hardnessMPa", "yieldStrengthMPa", "penetrationResistance",
                "ricochetAngleDegrees", "spallFactor", "fragmentationThresholdJ", "impactEffect","damage").contains(key))
            throw new IllegalArgumentException("Unknown contact material field: " + key);
        SurfaceMaterial contact = new SurfaceMaterial(id, value(json, "staticFriction", fallback.contact().staticFriction()),
                value(json, "dynamicFriction", fallback.contact().dynamicFriction()),
                value(json, "restitution", fallback.contact().restitution()));
        var effect=json.has("impactEffect")?PhysicsMaterial.ImpactEffect.valueOf(json.get("impactEffect").getAsString()):fallback.impactEffect();
        float density=value(json,"densityKgM3",fallback.densityKgM3());
        var damage=json.has("damage")?damage(json.getAsJsonObject("damage"),fallback.damage()):
                effect!=fallback.impactEffect()?cn.minerealms.phyworks.api.DamageProperties.defaults(effect,density):fallback.damage();
        return new PhysicsMaterial(id, contact, density,
                value(json, "hardnessMPa", fallback.hardnessMPa()), value(json, "yieldStrengthMPa", fallback.yieldStrengthMPa()),
                value(json, "penetrationResistance", fallback.penetrationResistance()),
                value(json, "ricochetAngleDegrees", fallback.ricochetAngleDegrees()),
                value(json, "spallFactor", fallback.spallFactor()),
                value(json, "fragmentationThresholdJ", fallback.fragmentationThresholdJ()),
                effect,damage);
    }

    private static cn.minerealms.phyworks.api.DamageProperties damage(JsonObject json,cn.minerealms.phyworks.api.DamageProperties fallback){
        for(String key:json.keySet())if(!java.util.List.of("kind","tensileStrengthMPa","fractureEnergyJm2","specificHeatJkgK","meltingKelvin").contains(key))
            throw new IllegalArgumentException("Unknown local damage field: "+key);
        return new cn.minerealms.phyworks.api.DamageProperties(json.has("kind")?cn.minerealms.phyworks.api.DamageProperties.Kind.valueOf(json.get("kind").getAsString()):fallback.kind(),
                value(json,"tensileStrengthMPa",(float)fallback.tensileStrengthMPa()),value(json,"fractureEnergyJm2",(float)fallback.fractureEnergyJm2()),
                value(json,"specificHeatJkgK",(float)fallback.specificHeatJkgK()),value(json,"meltingKelvin",(float)fallback.meltingKelvin()));
    }

    private static PhysicsMaterial preset(String id, float sf, float df, float restitution, float density,
                                          float hardness, float yield, float resistance, float ricochet,
                                          float spall, float fragmentation, PhysicsMaterial.ImpactEffect effect) {
        return new PhysicsMaterial(id, new SurfaceMaterial(id, sf, df, restitution), density, hardness, yield,
                resistance, ricochet, spall, fragmentation, effect);
    }

    private static float value(JsonObject json, String key, float fallback) {
        if (!json.has(key)) return fallback;
        if (!json.get(key).isJsonPrimitive() || !json.getAsJsonPrimitive(key).isNumber())
            throw new IllegalArgumentException(key + " must be numeric");
        return json.get(key).getAsFloat();
    }

    private PhysicsMaterials() { }
}
