package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.ballistics.*;
import cn.minerealms.phyworks.client.ClientCosmeticSettings;
import cn.minerealms.phyworks.core.*;
import cn.minerealms.phyworks.geometry.LocalImpactModel;
import cn.minerealms.phyworks.minecraft.UltraImpactEffects;
import cn.minerealms.phyworks.network.DebrisBurstPacket;
import com.google.gson.JsonObject;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class UltraDebrisTest {
    private static final ResourceLocation DIM=ResourceLocation.tryParse("minecraft:overworld");
    private static final Vector3 DIRECTION=new Vector3(0,0,1),ENTRY=new Vector3(.5,100,.5),EXIT=new Vector3(.5,100,.55);
    private static final ImpactSolver.Result RESULT=new ImpactSolver.Result(ImpactSolver.Response.PENETRATE,new Vector3(0,0,500),Vector3.ZERO,2000,1800,200);
    private static PhysicsMaterial material(PhysicsMaterial.ImpactEffect effect,float spall){
        var contact=new SurfaceMaterial("phyworks:test",.5f,.4f,.1f);
        return new PhysicsMaterial(contact.id(),contact,700,40,20,1,20,spall,20,effect);
    }
    private static DebrisBurstPacket packet(long seed){
        return new DebrisBurstPacket(DIM,100,120,seed,DebrisBurstPacket.Kind.WOOD,ENTRY,EXIT,DIRECTION,4,12,.002,1,700,.00762,350);
    }
    @Test void recipePreservesTheWireSeedAndRejectsCorruptBounds(){
        var expected=packet(0x123456789abcdef0L);var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{
            DebrisBurstPacket.encode(expected,buffer);assertTrue(buffer.readableBytes()<256);
            assertEquals(expected,DebrisBurstPacket.decode(buffer));assertEquals(0,buffer.readableBytes());
        }finally{buffer.release();}
        assertThrows(IllegalArgumentException.class,()->new DebrisBurstPacket(DIM,100,161,1,DebrisBurstPacket.Kind.WOOD,ENTRY,EXIT,DIRECTION,4,12,.002,1,700,.00762,350));
        assertThrows(IllegalArgumentException.class,()->new DebrisBurstPacket(DIM,100,120,1,DebrisBurstPacket.Kind.WOOD,ENTRY,EXIT,DIRECTION,4,45,.002,1,700,.00762,350));
        assertThrows(IllegalArgumentException.class,()->new DebrisBurstPacket(DIM,100,120,1,DebrisBurstPacket.Kind.WOOD,ENTRY,EXIT,DIRECTION,4,12,.002,7,700,.00762,350));
        assertTrue(expected.expired(220));assertFalse(expected.expired(219));
        var corrupt=new FriendlyByteBuf(Unpooled.buffer());
        try{
            DebrisBurstPacket.encode(expected,corrupt);byte[] encoded=new byte[corrupt.readableBytes()];corrupt.readBytes(encoded);
            for(int length=0;length<encoded.length;length++){
                var truncated=new FriendlyByteBuf(Unpooled.wrappedBuffer(Arrays.copyOf(encoded,length)));
                try{assertThrows(RuntimeException.class,()->DebrisBurstPacket.decode(truncated));}finally{truncated.release();}
            }
        }finally{corrupt.release();}
    }
    @Test void deterministicExpansionConservesBudgetsAndChangesWithSeed(){
        var p=packet(18);var first=DebrisRecipe.expand(p);assertEquals(first,DebrisRecipe.expand(p));assertNotEquals(first,DebrisRecipe.expand(packet(19)));
        double mass=0,energy=0;
        for(var piece:first){
            mass+=piece.massKg();energy+=.5*piece.massKg()*piece.velocity().length()*piece.velocity().length()
                    +.5*piece.massKg()*piece.halfExtents().length()*piece.halfExtents().length()*piece.spin().length()*piece.spin().length();
            assertEquals(piece.exit(),piece.velocity().z()>0);
            double volume=4.0/3*piece.halfExtents().x()*piece.halfExtents().y()*piece.halfExtents().z();
            assertEquals(piece.massKg(),volume*p.densityKgM3(),1e-12);
            assertTrue(piece.halfExtents().length()<.03,"Small physical splinters, not large flying cubes");
        }
        assertEquals(p.massKg(),mass,1e-12);assertTrue(energy<=p.energyJ());
        assertThrows(UnsupportedOperationException.class,()->first.clear());
        // Reduced clients retain stable fragment IDs and exactly the same corresponding states.
        assertEquals(first.get(4),DebrisRecipe.expand(p).stream().filter(f->f.id()%4==0).toList().get(1));
    }
    @Test void serverPlannerUsesLocalEjectaAndSkipsSoftNoSpallOrZeroEnergy(){
        var local=new LocalImpactModel.Plan(.05,.004,.012,.003,.02,.0003,.7,600,0,false);
        var p=UltraImpactEffects.recipe(DIM,100,11,ENTRY,EXIT,DIRECTION,material(PhysicsMaterial.ImpactEffect.WOOD,.5f),ProjectileSpec.DEFAULT,RESULT,local);
        assertNotNull(p);assertTrue(p.exitCount()>p.entryCount());assertTrue(p.massKg()<=local.ejectaMassKg());assertTrue(p.energyJ()<=local.ejectaEnergyJ());
        assertTrue(p.count()<=DebrisBurstPacket.MAX_COUNT);assertTrue(p.lifetimeTicks()<=DebrisBurstPacket.MAX_LIFETIME_TICKS);
        assertNull(UltraImpactEffects.recipe(DIM,100,11,ENTRY,EXIT,DIRECTION,material(PhysicsMaterial.ImpactEffect.NONE,1),ProjectileSpec.DEFAULT,RESULT,local));
        assertNull(UltraImpactEffects.recipe(DIM,100,11,ENTRY,EXIT,DIRECTION,material(PhysicsMaterial.ImpactEffect.WOOD,0),ProjectileSpec.DEFAULT,RESULT,local));
        var noEnergy=new LocalImpactModel.Plan(.05,.004,.012,.003,.02,.0003,0,600,0,false);
        assertNull(UltraImpactEffects.recipe(DIM,100,11,ENTRY,EXIT,DIRECTION,material(PhysicsMaterial.ImpactEffect.WOOD,1),ProjectileSpec.DEFAULT,RESULT,noEnergy));
    }
    @Test void everyMaterialHasFiniteBoundedMassEnergyAndDirection(){
        for(var effect:List.of(PhysicsMaterial.ImpactEffect.WOOD,PhysicsMaterial.ImpactEffect.STONE,PhysicsMaterial.ImpactEffect.GLASS,PhysicsMaterial.ImpactEffect.SPARKS)){
            var m=material(effect,1);var damage=m.damage();
            var nativeMaterial=new LocalImpactModel.Material(LocalImpactModel.Kind.valueOf(damage.kind().name()),m.densityKgM3(),m.yieldStrengthMPa(),damage.tensileStrengthMPa(),damage.fractureEnergyJm2(),damage.specificHeatJkgK(),damage.meltingKelvin());
            for(double deposited:new double[]{.001,.1,10,1000,100000}){
                var local=LocalImpactModel.javaPlan(new LocalImpactModel.Input(nativeMaterial,.00762,.001,deposited,1000,1,true));
                var result=new ImpactSolver.Result(ImpactSolver.Response.PENETRATE,DIRECTION,Vector3.ZERO,deposited+1000,1000,deposited);
                var p=UltraImpactEffects.recipe(DIM,100,42,ENTRY,EXIT,DIRECTION,m,ProjectileSpec.DEFAULT,result,local);assertNotNull(p);
                double kinetic=DebrisRecipe.expand(p).stream().mapToDouble(f->.5*f.massKg()*(f.velocity().length()*f.velocity().length()
                        +f.halfExtents().length()*f.halfExtents().length()*f.spin().length()*f.spin().length())).sum();
                assertTrue(kinetic<=local.ejectaEnergyJ()+1e-12);assertTrue(p.massKg()<=local.ejectaMassKg());
            }
        }
    }
    @Test void fixedStepFallsBouncesAndSleepsOnLocalGround(){
        DebrisDynamics.Collision ground=(from,to)->to.y()<=0?new DebrisDynamics.Hit(new Vector3(to.x(),0,to.z()),new Vector3(0,1,0)):null;
        for(var kind:DebrisBurstPacket.Kind.values())for(double extent:new double[]{.0005,.002,.005,.01,.05}){
            var f=new DebrisRecipe.Fragment(0,new Vector3(0,1,0),Vector3.ZERO,new Vector3(extent,extent,extent),Vector3.ZERO,Vector3.ZERO,.001,false);
            var p=new DebrisDynamics.Particle(f);String description=kind+" half extent="+extent;
            p.step(kind,ground);assertTrue(p.position.y()<1,description);assertTrue(p.velocity.y()<0,description);
            for(int i=0;i<600;i++)p.step(kind,ground);
            assertTrue(p.sleeping,description);assertTrue(p.position.y()>=0,description);assertEquals(Vector3.ZERO,p.velocity,description);
            var rest=p.position;p.step(kind,ground);assertEquals(rest,p.position,description);
        }
    }
    @Test void losingNearbySupportResetsTheSleepWindow(){
        var f=new DebrisRecipe.Fragment(0,new Vector3(0,.0051,0),Vector3.ZERO,new Vector3(.01,.01,.01),Vector3.ZERO,Vector3.ZERO,.001,false);
        var p=new DebrisDynamics.Particle(f);
        DebrisDynamics.Collision ground=(from,to)->to.y()<=0?new DebrisDynamics.Hit(new Vector3(to.x(),0,to.z()),new Vector3(0,1,0)):null;
        p.step(DebrisBurstPacket.Kind.STONE,ground);p.step(DebrisBurstPacket.Kind.STONE,ground);
        assertFalse(p.sleeping,"Two supported steps must not prematurely sleep");
        for(int i=0;i<10;i++)p.step(DebrisBurstPacket.Kind.STONE,(from,to)->null);
        assertFalse(p.sleeping,"An unsupported fragment must keep falling");assertTrue(p.position.y()<-.05);assertTrue(p.velocity.y()<0);
    }
    @Test void settingsMergePreservesUnknownKeysAndValidatesIndependentLimits(){
        var original=new JsonObject();original.addProperty("otherPluginSetting",17);original.addProperty("impactEffects","REDUCED");
        original.addProperty("debrisLifetimeSeconds",1.25);original.addProperty("debrisStepBudget",4097);
        var settings=ClientCosmeticSettings.read(original);assertEquals(1.25,settings.debrisLifetimeSeconds());assertEquals(1536,settings.debrisStepBudget());
        var merged=settings.merge(original);assertEquals(17,merged.get("otherPluginSetting").getAsInt());assertEquals("REDUCED",merged.get("impactEffects").getAsString());
        assertFalse(original.has("debrisMaxFragments"));
        assertThrows(IllegalArgumentException.class,()->new ClientCosmeticSettings("FULL",Double.NaN,100,300));
        assertThrows(IllegalArgumentException.class,()->new ClientCosmeticSettings("FULL",9,100,300));
        assertThrows(IllegalArgumentException.class,()->new ClientCosmeticSettings("FULL",4,513,300));
    }
}
