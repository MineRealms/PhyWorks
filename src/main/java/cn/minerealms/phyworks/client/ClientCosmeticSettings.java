package cn.minerealms.phyworks.client;

import com.google.gson.JsonObject;

/** Machine-local limits only. Existing and future configuration keys survive each save. */
public record ClientCosmeticSettings(String impactEffects,double debrisLifetimeSeconds,int debrisMaxFragments,int debrisStepBudget) {
    public static final ClientCosmeticSettings DEFAULT=new ClientCosmeticSettings("FULL",4,256,1536);
    public ClientCosmeticSettings {
        if(!java.util.Set.of("FULL","REDUCED","MINIMAL").contains(impactEffects)||!Double.isFinite(debrisLifetimeSeconds)
                ||debrisLifetimeSeconds<0||debrisLifetimeSeconds>8||debrisMaxFragments<0||debrisMaxFragments>512||debrisStepBudget<32||debrisStepBudget>4096)
            throw new IllegalArgumentException("Invalid local cosmetic limits");
    }
    public static ClientCosmeticSettings read(JsonObject json){
        String effects=DEFAULT.impactEffects;double lifetime=DEFAULT.debrisLifetimeSeconds;int fragments=DEFAULT.debrisMaxFragments,steps=DEFAULT.debrisStepBudget;
        try{String value=json.get("impactEffects").getAsString();if(java.util.Set.of("FULL","REDUCED","MINIMAL").contains(value))effects=value;}catch(RuntimeException ignored){}
        try{double value=json.get("debrisLifetimeSeconds").getAsDouble();if(Double.isFinite(value)&&value>=0&&value<=8)lifetime=value;}catch(RuntimeException ignored){}
        try{int value=json.get("debrisMaxFragments").getAsInt();if(value>=0&&value<=512)fragments=value;}catch(RuntimeException ignored){}
        try{int value=json.get("debrisStepBudget").getAsInt();if(value>=32&&value<=4096)steps=value;}catch(RuntimeException ignored){}
        return new ClientCosmeticSettings(effects,lifetime,fragments,steps);
    }
    public JsonObject merge(JsonObject original){
        JsonObject json=original.deepCopy();json.addProperty("impactEffects",impactEffects);json.addProperty("debrisLifetimeSeconds",debrisLifetimeSeconds);
        json.addProperty("debrisMaxFragments",debrisMaxFragments);json.addProperty("debrisStepBudget",debrisStepBudget);return json;
    }
}
