package cn.minerealms.phyworks.minecraft;

import cn.minerealms.phyworks.PhyWorks;
import com.google.gson.*;
import net.minecraft.server.MinecraftServer;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import cn.minerealms.phyworks.api.Vector3;
import cn.minerealms.phyworks.geometry.SupportFracture;
import cn.minerealms.phyworks.geometry.FractureSettings;
import cn.minerealms.phyworks.geometry.LoadSettings;

/** Opt-in destruction policy per collision profile. Rules freeze at world start alongside geometry. */
public final class DestructionProfiles {
    public record Policy(boolean enabled, List<String> meshes, double minDepositedEnergyJ, double entryScale,
                         double exitScale, double maxRadiusM, int segments, int maxRevisions, int maxPendingCuts,SupportFracture.Bond support,FractureSettings fracture,LoadSettings loads) {
        public Policy(boolean enabled,List<String> meshes,double minDepositedEnergyJ,double entryScale,double exitScale,double maxRadiusM,int segments,int maxRevisions,int maxPendingCuts,SupportFracture.Bond support,FractureSettings fracture){
            this(enabled,meshes,minDepositedEnergyJ,entryScale,exitScale,maxRadiusM,segments,maxRevisions,maxPendingCuts,support,fracture,LoadSettings.DEFAULT);
        }
        public Policy(boolean enabled,List<String> meshes,double minDepositedEnergyJ,double entryScale,double exitScale,double maxRadiusM,int segments,int maxRevisions,int maxPendingCuts){
            this(enabled,meshes,minDepositedEnergyJ,entryScale,exitScale,maxRadiusM,segments,maxRevisions,maxPendingCuts,null,null);
        }
        public Policy(boolean enabled,List<String> meshes,double minDepositedEnergyJ,double entryScale,double exitScale,double maxRadiusM,int segments,int maxRevisions,int maxPendingCuts,SupportFracture.Bond support){
            this(enabled,meshes,minDepositedEnergyJ,entryScale,exitScale,maxRadiusM,segments,maxRevisions,maxPendingCuts,support,null);
        }
        public Policy {
            Objects.requireNonNull(loads);
            meshes = List.copyOf(meshes);
            if (meshes.isEmpty() || meshes.size() > 64 || meshes.stream().anyMatch(s -> s.isEmpty() || s.length() > 256)
                    || !Double.isFinite(minDepositedEnergyJ) || minDepositedEnergyJ < 0 || minDepositedEnergyJ > 1e9
                    || !Double.isFinite(entryScale) || entryScale < .1 || entryScale > 100
                    || !Double.isFinite(exitScale) || exitScale < 0 || exitScale > 100
                    || !Double.isFinite(maxRadiusM) || maxRadiusM < .001 || maxRadiusM > 1
                    || segments < 8 || segments > 64 || maxRevisions < 1 || maxRevisions > 4096
                    || maxPendingCuts < 1 || maxPendingCuts > 64) throw new IllegalArgumentException("Invalid destruction policy");
        }
        public boolean includes(String mesh) {
            for (String glob : meshes) if (Pattern.matches("\\Q" + glob.replace("*", "\\E.*\\Q") + "\\E", mesh)) return true;
            return false;
        }
    }
    public static final Policy DISABLED = new Policy(false, List.of("*"), 1, 1, 4, .25, 16, 256, 16);
    private static final Map<String, Policy> JAVA = new LinkedHashMap<>();
    private static Map<String, Policy> active = Map.of();

    /** Java/KubeJS startup registration. Datapack definitions override this on the next server start. */
    public static synchronized void register(String collisionProfile, String json) {
        validId(collisionProfile);
        if (json == null || json.length() > 65_536 || JAVA.size() >= 256 && !JAVA.containsKey(collisionProfile))
            throw new IllegalArgumentException("Destruction profile budget exceeded");
        JAVA.put(collisionProfile, parse(JsonParser.parseString(json).getAsJsonObject()));
    }
    public static synchronized void register(String collisionProfile, Policy policy) {
        validId(collisionProfile); Objects.requireNonNull(policy);
        if (JAVA.size() >= 256 && !JAVA.containsKey(collisionProfile)) throw new IllegalArgumentException("Too many destruction profiles");
        JAVA.put(collisionProfile, policy);
    }
    static synchronized void start(MinecraftServer server) {
        Map<String, Policy> next = new LinkedHashMap<>(JAVA);
        cn.minerealms.phyworks.compat.kubejs.ScriptPhysicsDefinitions.destruction().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry->{
            if(next.size()<256||next.containsKey(entry.getKey()))next.put(entry.getKey(),entry.getValue());
            else PhyWorks.LOGGER.error("Destruction limit reached; skipping script {}",entry.getKey());
        });
        server.getResourceManager().listResources("phyworks_destruction", key -> key.getPath().endsWith(".json"))
                .entrySet().stream().sorted(Map.Entry.comparingByKey(Comparator.comparing(Object::toString))).limit(256).forEach(entry -> {
                    String path = entry.getKey().getPath();
                    String id = entry.getKey().getNamespace() + ":" + path.substring("phyworks_destruction/".length(), path.length() - 5);
                    try (var input = entry.getValue().open()) {
                        byte[] bytes = input.readNBytes(65_537);
                        if (bytes.length > 65_536 || next.size() >= 256 && !next.containsKey(id)) throw new IllegalArgumentException("Destruction profile budget exceeded");
                        next.put(id, parse(JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject()));
                    } catch (Exception error) { PhyWorks.LOGGER.error("Invalid destruction policy {}", id, error); }
                });
        active = Map.copyOf(next);
        PhyWorks.LOGGER.info("Frozen destruction profiles: {} configured, {} enabled", active.size(), active.values().stream().filter(Policy::enabled).count());
    }
    public static Policy resolve(String id) { return active.getOrDefault(id, DISABLED); }
    static void stop() { active = Map.of(); }

    public static Policy parse(JsonObject json) {
        for (String key : json.keySet()) if (!List.of("enabled", "meshes", "minDepositedEnergyJ", "entryScale", "exitScale", "maxRadiusM",
                "segments", "maxRevisions", "maxPendingCuts","support","fracture","loads").contains(key)) throw new IllegalArgumentException("Unknown destruction field: " + key);
        List<String> meshes = new ArrayList<>();
        if (json.has("meshes")) for (var item : json.getAsJsonArray("meshes")) {
            if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("Mesh selectors must be strings");
            meshes.add(item.getAsString());
        } else meshes.add("*");
        boolean enabled = false;
        if (json.has("enabled")) {
            if (!json.get("enabled").isJsonPrimitive() || !json.getAsJsonPrimitive("enabled").isBoolean()) throw new IllegalArgumentException("enabled must be boolean");
            enabled = json.get("enabled").getAsBoolean();
        }
        return new Policy(enabled, meshes, value(json,"minDepositedEnergyJ",1),value(json,"entryScale",1),value(json,"exitScale",4),
                value(json,"maxRadiusM",.25),integer(json,"segments",16),integer(json,"maxRevisions",256),integer(json,"maxPendingCuts",16),
                json.has("support")?support(json.getAsJsonObject("support")):null,
                json.has("fracture")?fracture(json.getAsJsonObject("fracture")):null,
                json.has("loads")?loads(json.getAsJsonObject("loads")):LoadSettings.DEFAULT);
    }
    private static LoadSettings loads(JsonObject json){
        for(String key:json.keySet())if(!List.of("collisionFracture","minimumCollisionSpeedMps","collisionEnergyFraction","blastCoupling").contains(key))throw new IllegalArgumentException("Unknown load field: "+key);
        boolean collisions=false;
        if(json.has("collisionFracture")){
            if(!json.get("collisionFracture").isJsonPrimitive()||!json.getAsJsonPrimitive("collisionFracture").isBoolean())throw new IllegalArgumentException("collisionFracture must be boolean");
            collisions=json.get("collisionFracture").getAsBoolean();
        }
        return new LoadSettings(collisions,value(json,"minimumCollisionSpeedMps",1),value(json,"collisionEnergyFraction",.15),value(json,"blastCoupling",0));
    }
    private static FractureSettings fracture(JsonObject json){
        for(String field:json.keySet())if(!List.of("anchored","toughnessJm2","minimumEnergyJ","minVolumeM3","maxPieces","maxGeneration","separationEnergyFraction","activationEnergyJ").contains(field))
            throw new IllegalArgumentException("Unknown fracture field: "+field);
        boolean anchored=true;
        if(json.has("anchored")){
            if(!json.get("anchored").isJsonPrimitive()||!json.getAsJsonPrimitive("anchored").isBoolean())throw new IllegalArgumentException("anchored must be boolean");
            anchored=json.get("anchored").getAsBoolean();
        }
        return new FractureSettings(anchored,value(json,"toughnessJm2",1000),value(json,"minimumEnergyJ",90),value(json,"minVolumeM3",.000001),
                integer(json,"maxPieces",8),integer(json,"maxGeneration",4),value(json,"separationEnergyFraction",.05),value(json,"activationEnergyJ",value(json,"minimumEnergyJ",90)));
    }
    private static SupportFracture.Bond support(JsonObject json){
        for(String field:json.keySet())if(!List.of("normal","offsetM","toughnessJm2","minimumEnergyJ","influenceM","minVolumeM3").contains(field))
            throw new IllegalArgumentException("Unknown support field: "+field);
        var array=json.getAsJsonArray("normal");if(array==null||array.size()!=3)throw new IllegalArgumentException("Support normal needs 3 numbers");
        Vector3 normal=new Vector3(array.get(0).getAsDouble(),array.get(1).getAsDouble(),array.get(2).getAsDouble());
        if(normal.length()<1e-6)throw new IllegalArgumentException("Support normal cannot be zero");
        return new SupportFracture.Bond(normal.scale(1/normal.length()),value(json,"offsetM",0),value(json,"toughnessJm2",10000),
                value(json,"minimumEnergyJ",250),value(json,"influenceM",.5),value(json,"minVolumeM3",.00001));
    }
    private static double value(JsonObject json,String name,double fallback) {
        if (!json.has(name)) return fallback;
        if (!json.get(name).isJsonPrimitive() || !json.getAsJsonPrimitive(name).isNumber()) throw new IllegalArgumentException(name+" must be numeric");
        return json.get(name).getAsDouble();
    }
    private static int integer(JsonObject json,String name,int fallback) {
        double value=value(json,name,fallback);
        if (!Double.isFinite(value) || value != Math.rint(value) || value<Integer.MIN_VALUE || value>Integer.MAX_VALUE) throw new IllegalArgumentException(name+" must be an integer");
        return (int)value;
    }
    private static void validId(String id) {
        if (id==null || id.length()>256 || !id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) throw new IllegalArgumentException("Invalid collision profile ID");
    }
    private DestructionProfiles() { }
}
