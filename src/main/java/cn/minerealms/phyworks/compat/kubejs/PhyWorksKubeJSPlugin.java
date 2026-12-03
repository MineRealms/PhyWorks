package cn.minerealms.phyworks.compat.kubejs;

import cn.minerealms.phyworks.ballistics.ImpactHooks;
//? if forge {
import dev.latvian.mods.kubejs.KubeJSPlugin;
import dev.latvian.mods.kubejs.script.BindingsEvent;
import dev.latvian.mods.kubejs.script.ScriptType;

public final class PhyWorksKubeJSPlugin extends KubeJSPlugin {
    @Override public void registerBindings(BindingsEvent event){
        if(event.getType()==ScriptType.SERVER||event.getType()==ScriptType.STARTUP){
            String scope="kubejs:"+event.getType().name();ImpactHooks.clearScope(scope);ScriptPhysicsDefinitions.clear(scope);event.add("PhyWorks",new PhyWorksScriptApi(scope));
        }
    }
}
//?}
//? if neoforge {
/*import dev.latvian.mods.kubejs.plugin.KubeJSPlugin;
import dev.latvian.mods.kubejs.script.BindingRegistry;
import dev.latvian.mods.kubejs.script.ScriptType;

public final class PhyWorksKubeJSPlugin implements KubeJSPlugin {
    @Override public void beforeScriptsLoaded(dev.latvian.mods.kubejs.script.ScriptManager manager){
        if(manager.scriptType==ScriptType.SERVER||manager.scriptType==ScriptType.STARTUP){
            String scope="kubejs:"+manager.scriptType.name();ImpactHooks.clearScope(scope);ScriptPhysicsDefinitions.clear(scope);
        }
    }
    @Override public void registerBindings(BindingRegistry registry){
        if(registry.type()==ScriptType.SERVER||registry.type()==ScriptType.STARTUP){
            String scope="kubejs:"+registry.type().name();registry.add("PhyWorks",new PhyWorksScriptApi(scope));
        }
    }
}
*///?}
