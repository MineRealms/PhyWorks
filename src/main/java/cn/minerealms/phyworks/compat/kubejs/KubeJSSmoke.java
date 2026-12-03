package cn.minerealms.phyworks.compat.kubejs;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.ballistics.ImpactHooks;
import cn.minerealms.phyworks.minecraft.PhysicsMaterials;

/** Called by the opt-in development script and the real TaCZ verification. */
public final class KubeJSSmoke {
    private static int before,after;
    public static void before(ImpactHooks.Before event){
        if(!event.contact().level().getServer().isSameThread())throw new IllegalStateException("Script ran outside the server thread");
        event.resistanceScale(1);before++;
    }
    public static void after(ImpactHooks.After event){if(event.result().remainingEnergyJ()>event.contact().energyJ())throw new IllegalStateException("Script observed created energy");after++;}
    public static void verify(){
        if(before<5||after!=before||PhysicsMaterials.resolve("phyworks_smoke:wood").densityKgM3()!=650)throw new IllegalStateException("KubeJS bindings or actual TaCZ callbacks did not execute: "+before+"/"+after);
        PhyWorks.LOGGER.info("PHYWORKS_KUBEJS_PASS before={} after={} activeScriptMaterial=true",before,after);
    }
    private KubeJSSmoke(){}
}
