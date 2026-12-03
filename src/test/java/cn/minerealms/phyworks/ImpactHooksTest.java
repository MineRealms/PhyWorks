package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.ballistics.*;
import cn.minerealms.phyworks.compat.kubejs.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class ImpactHooksTest {
    @Test void callbacksAreBoundedAndFailedMutationsRollbackAndDisable(){
        String scope="test:hooks";var failed=new AtomicInteger();var observed=new AtomicInteger();
        ImpactHooks.clearScope(scope);
        try{
            ImpactHooks.before("test:valid",scope,event->{event.resistanceScale(2);event.impulseScale(.5);});
            ImpactHooks.before("test:failing",scope,event->{failed.incrementAndGet();event.resistanceScale(3);event.destruction(false);throw new IllegalStateException("expected");});
            ImpactHooks.after("test:after",scope,event->observed.incrementAndGet());
            var contact=new ImpactHooks.Contact(null,UUID.randomUUID(),"test:ammo","test:gun",null,new Vector3(400,0,0),.1,640);
            var before=ImpactHooks.before(contact);assertEquals(2,before.resistanceScale());assertTrue(before.destruction());assertEquals(.5,before.impulseScale());
            assertEquals(2,before.settings(BallisticSettings.DEFAULT).resistanceScale());assertThrows(IllegalStateException.class,()->before.impulseScale(1));
            ImpactHooks.before(contact);assertEquals(1,failed.get());
            ImpactHooks.after(new ImpactHooks.After(contact,null,false));assertEquals(1,observed.get());
            ImpactHooks.clearScope(scope);assertEquals(1,ImpactHooks.before(contact).resistanceScale());
        }finally{ImpactHooks.clearScope(scope);}
    }
    @Test void scriptDefinitionsClearByScopeAndCopiesCannotMutatePendingInputs(){
        String scope="kubejs:SERVER";ScriptPhysicsDefinitions.clear(scope);
        try{
            var api=new PhyWorksScriptApi(scope);api.material("test:wood","{\"densityKgM3\":650}");
            api.projectile("test:ammo","{\"massGrams\":10}");api.destruction("test:mesh","{\"enabled\":true}");
            assertEquals(650,ScriptPhysicsDefinitions.materials().get("test:wood").densityKgM3());
            var snapshot=ScriptPhysicsDefinitions.ballistics();snapshot.get("test:ammo").addProperty("massGrams",99);
            assertEquals(10,ScriptPhysicsDefinitions.ballistics().get("test:ammo").get("massGrams").getAsInt());
            assertThrows(IllegalArgumentException.class,()->api.projectile("test:bad","{\"massGrams\":-1}"));
            ScriptPhysicsDefinitions.clear(scope);assertTrue(ScriptPhysicsDefinitions.materials().isEmpty());assertTrue(ScriptPhysicsDefinitions.ballistics().isEmpty());assertTrue(ScriptPhysicsDefinitions.destruction().isEmpty());
        }finally{ScriptPhysicsDefinitions.clear(scope);}
    }
}
