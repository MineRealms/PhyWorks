package cn.minerealms.phyworks.ballistics;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.*;
import net.minecraft.server.level.ServerLevel;
import java.util.*;
import java.util.function.Consumer;

/** Trusted server callbacks, shared by Java and the optional KubeJS adapter. */
public final class ImpactHooks {
    public record Contact(ServerLevel level,UUID projectile,String ammo,String gun,RayHit hit,Vector3 velocityMps,double thicknessM,double energyJ){}
    public static final class Before {
        private final Contact contact;
        private double resistanceScale=1,impulseScale=1;
        private boolean destruction=true;
        private boolean open=true;
        Before(Contact contact){this.contact=Objects.requireNonNull(contact);}
        public Contact contact(){return contact;}
        public double resistanceScale(){return resistanceScale;}
        public double impulseScale(){return impulseScale;}
        public boolean destruction(){return destruction;}
        public void resistanceScale(double value){check();if(!Double.isFinite(value)||value<.1||value>10)throw new IllegalArgumentException("Resistance scale must be in [.1,10]");resistanceScale=value;}
        public void impulseScale(double value){check();if(!Double.isFinite(value)||value<0||value>1)throw new IllegalArgumentException("Impulse scale must be in [0,1]");impulseScale=value;}
        public void destruction(boolean value){check();destruction=value;}
        private void check(){if(!open)throw new IllegalStateException("Impact callback has finished");}
        public BallisticSettings settings(BallisticSettings base){if(resistanceScale==1)return base;return new BallisticSettings(base.enabled(),base.penetration(),base.ricochet(),base.impulse(),base.particles(),base.logHits(),
                Math.max(.001,Math.min(1000,base.resistanceScale()*resistanceScale)),base.fallbackThicknessM(),base.maxThicknessM(),base.minEnergyJ(),base.maxInteractions(),base.maxTraceM());}
    }
    public record After(Contact contact,ImpactSolver.Result result,boolean destructionQueued){}
    private record Listener<T>(String scope,Consumer<T> consumer){}
    private static final Map<String,Listener<Before>> BEFORE=new LinkedHashMap<>();
    private static final Map<String,Listener<After>> AFTER=new LinkedHashMap<>();
    public static void before(String id,String scope,Consumer<Before> callback){register(BEFORE,id,scope,callback);}
    public static void after(String id,String scope,Consumer<After> callback){register(AFTER,id,scope,callback);}
    private static <T> void register(Map<String,Listener<T>> map,String id,String scope,Consumer<T> callback){
        if(id==null||!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")||scope==null||map.size()>=64&&!map.containsKey(id))throw new IllegalArgumentException("Invalid or excessive impact listeners");
        map.put(id,new Listener<>(scope,Objects.requireNonNull(callback)));
    }
    public static void clearScope(String scope){BEFORE.values().removeIf(l->l.scope().equals(scope));AFTER.values().removeIf(l->l.scope().equals(scope));}
    public static Before before(Contact contact){
        var event=new Before(contact);
        for(var entry:List.copyOf(BEFORE.entrySet())){
            double resistance=event.resistanceScale,impulse=event.impulseScale;boolean destruction=event.destruction;
            try{entry.getValue().consumer().accept(event);}
            catch(RuntimeException|LinkageError failure){event.resistanceScale=resistance;event.impulseScale=impulse;event.destruction=destruction;
                BEFORE.remove(entry.getKey(),entry.getValue());PhyWorks.LOGGER.error("Disabled failed before-impact callback {}",entry.getKey(),failure);}
        }
        event.open=false;return event;
    }
    public static void after(After event){
        for(var entry:List.copyOf(AFTER.entrySet()))try{entry.getValue().consumer().accept(event);}
        catch(RuntimeException|LinkageError failure){AFTER.remove(entry.getKey(),entry.getValue());PhyWorks.LOGGER.error("Disabled failed after-impact callback {}",entry.getKey(),failure);}
    }
    private ImpactHooks(){}
}
