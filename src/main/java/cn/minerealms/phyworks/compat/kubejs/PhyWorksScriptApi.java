package cn.minerealms.phyworks.compat.kubejs;

import cn.minerealms.phyworks.ballistics.ImpactHooks;
import cn.minerealms.phyworks.minecraft.*;
import java.util.function.Consumer;

/** Authoring registers next-start inputs. Runtime callbacks execute on the authoritative server thread. */
public final class PhyWorksScriptApi {
    private final String scope;
    public PhyWorksScriptApi(String scope){this.scope=scope;}
    public void material(String id,String json){ScriptPhysicsDefinitions.material(scope,id,json);}
    public void projectile(String id,String json){ScriptPhysicsDefinitions.projectile(scope,id,json);}
    public void ballistics(String json){ScriptPhysicsDefinitions.projectile(scope,"phyworks:settings",json);}
    public void destruction(String profile,String json){ScriptPhysicsDefinitions.destruction(scope,profile,json);}
    public String performanceMode(){return ServerPhysics.performance().name();}
    public void beforeImpact(String id,Consumer<ImpactHooks.Before> callback){ImpactHooks.before(id,scope,callback);}
    public void afterImpact(String id,Consumer<ImpactHooks.After> callback){ImpactHooks.after(id,scope,callback);}
}
