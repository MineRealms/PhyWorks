package cn.minerealms.phyworks.compat.tacz;

import cn.minerealms.phyworks.ballistics.ProjectileSpec;
import java.util.*;

/** Configurable representative projectile loads for TaCZ's stock ammunition IDs; velocity remains TaCZ's. */
public final class TaczProjectilePresets {
    private static final Map<String,ProjectileSpec> PRESETS=create();
    private static Map<String,ProjectileSpec> create(){
        Map<String,ProjectileSpec> map=new LinkedHashMap<>();
        add(map,"9mm",8,9);add(map,"45acp",14.9,11.43);add(map,"357mag",10.2,9.07);
        add(map,"50ae",19.4,12.7);add(map,"500mag",22.7,12.7);add(map,"22wmr",2.6,5.69);
        add(map,"46x30",2,4.65);add(map,"57x28",2,5.7);add(map,"762x25",5.5,7.85);
        add(map,"545x39",3.4,5.62);add(map,"556x45",4,5.7);add(map,"58x42",4.2,5.8);
        add(map,"762x39",7.9,7.92);add(map,"762x54",9.6,7.92);add(map,"308",9.7,7.82);
        add(map,"30_06",10.7,7.82);add(map,"792x57",12.8,8.22);add(map,"68x51fury",8.8,7.04);
        add(map,"338",16.2,8.59);add(map,"45_70",19.4,11.63);add(map,"50bmg",45.9,12.95);
        return Map.copyOf(map);
    }
    private static void add(Map<String,ProjectileSpec> map,String id,double grams,double mm){map.put("tacz:"+id,new ProjectileSpec(grams/1000,mm/1000,1,.45));}
    public static Map<String,ProjectileSpec> all(){return PRESETS;}
    private TaczProjectilePresets(){}
}
