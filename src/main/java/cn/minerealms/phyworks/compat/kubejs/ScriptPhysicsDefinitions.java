package cn.minerealms.phyworks.compat.kubejs;

import cn.minerealms.phyworks.api.PhysicsMaterial;
import cn.minerealms.phyworks.minecraft.*;
import com.google.gson.*;
import java.util.*;

/** Pending script inputs, separate from Java defaults and the active server snapshot. */
public final class ScriptPhysicsDefinitions {
    private static final Map<String,Map<String,PhysicsMaterial>> MATERIALS=new LinkedHashMap<>();
    private static final Map<String,Map<String,JsonObject>> BALLISTICS=new LinkedHashMap<>();
    private static final Map<String,Map<String,DestructionProfiles.Policy>> DESTRUCTION=new LinkedHashMap<>();
    static synchronized void material(String scope,String id,String json){put(MATERIALS,scope,id,PhysicsMaterials.parse(id,parse(json)),128);}
    static synchronized void projectile(String scope,String id,String json){
        JsonObject data=parse(json);if(id.equals("phyworks:settings"))BallisticsData.parseSettings(data);else BallisticsData.parseAmmo(data);
        put(BALLISTICS,scope,id,data,256);
    }
    static synchronized void destruction(String scope,String id,String json){put(DESTRUCTION,scope,id,DestructionProfiles.parse(parse(json)),256);}
    public static synchronized void clear(String scope){MATERIALS.remove(scope);BALLISTICS.remove(scope);DESTRUCTION.remove(scope);}
    private static JsonObject parse(String json){if(json==null||json.length()>65536)throw new IllegalArgumentException("Physics JSON exceeds 64KiB");return JsonParser.parseString(json).getAsJsonObject();}
    private static <T> void put(Map<String,Map<String,T>> values,String scope,String id,T data,int limit){
        if(id==null||!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")||!List.of("kubejs:STARTUP","kubejs:SERVER").contains(scope))throw new IllegalArgumentException("Invalid script definition identity");
        var merged=merge(values);if(!merged.containsKey(id)&&merged.size()>=limit)throw new IllegalArgumentException("Too many script physics definitions");
        values.computeIfAbsent(scope,k->new LinkedHashMap<>()).put(id,data);
    }
    private static <T> Map<String,T> merge(Map<String,Map<String,T>> values){
        Map<String,T> result=new LinkedHashMap<>();
        for(String scope:List.of("kubejs:STARTUP","kubejs:SERVER"))result.putAll(values.getOrDefault(scope,Map.of()));
        return result;
    }
    public static synchronized Map<String,PhysicsMaterial> materials(){return Map.copyOf(merge(MATERIALS));}
    public static synchronized Map<String,JsonObject> ballistics(){var copy=merge(BALLISTICS);copy.replaceAll((id,data)->data.deepCopy());return Map.copyOf(copy);}
    public static synchronized Map<String,DestructionProfiles.Policy> destruction(){return Map.copyOf(merge(DESTRUCTION));}
    private ScriptPhysicsDefinitions(){}
}
