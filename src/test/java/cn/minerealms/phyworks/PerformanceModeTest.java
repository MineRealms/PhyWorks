package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.backend.physx.PhysXBackend;
import cn.minerealms.phyworks.core.FixedStepper;
import cn.minerealms.phyworks.minecraft.PerformanceWorldData;
import cn.minerealms.phyworks.network.*;
import io.netty.buffer.Unpooled;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class PerformanceModeTest {
    @Test void switchesNativeIntegrationWithoutReplacingBodiesOrMotion(){
        try(var world=new PhysXBackend().createWorld(WorldSettings.defaults())){
            world.performance(PerformanceMode.NORMAL);
            var body=world.addBody(new BodyDefinition(BodyType.DYNAMIC,new Vector3(0,5,0),Rotation.IDENTITY,
                    List.of(new BoxCollider("piece",Vector3.ZERO,new Vector3(.25,.25,.25))),SurfaceMaterial.DEFAULT,2));
            world.impulseAt(body,new Vector3(.2,5,0),new Vector3(0,0,1));
            assertEquals(1,world.advance(.05));
            assertEquals(2,world.advance(.05));
            var before=world.state(body);long steps=world.stats().steps();
            world.performance(PerformanceMode.ULTRA);
            assertEquals(before,world.state(body));
            assertEquals(6,world.advance(.05));assertEquals(steps+6,world.stats().steps());
            assertTrue(world.state(body).angularVelocity().length()>.1);
            world.performance(PerformanceMode.NORMAL);assertEquals(1,world.stats().dynamicBodies());
            assertEquals(0,world.stats().nativeErrors());
        }
    }
    @Test void qualitySwitchKeepsFractionalTimeAndStepCounters(){
        var stepper=new FixedStepper(1.0/30,2);assertEquals(1,stepper.advance(.05,()->{}));
        stepper.configure(1.0/120,8);assertEquals(8,stepper.advance(.05,()->{}));
        assertEquals(9,stepper.steps());assertEquals(0,stepper.droppedSeconds(),1e-9);
    }
    @Test void savedPolicyAndReadOnlyPacketRoundTrip(){
        var tag=new CompoundTag();tag.putString("mode","ULTRA");
        var restored=PerformanceWorldData.load(tag);assertEquals(PerformanceMode.ULTRA,restored.mode());
        assertEquals("ULTRA",restored.saveData(new CompoundTag()).getString("mode"));
        tag.putString("mode","bad");assertEquals(PerformanceMode.NORMAL,PerformanceWorldData.load(tag).mode());
        var buffer=new FriendlyByteBuf(Unpooled.buffer());try{
            var p=new PerformancePacket(PerformanceMode.ULTRA);PerformancePacket.encode(p,buffer);assertEquals(p,PerformancePacket.decode(buffer));
        }finally{buffer.release();}
    }
    @Test void cosmeticInitialConditionsAreBoundedAndRoundTrip(){
        var p=new ImpactEffectPacket(ResourceLocation.tryParse("minecraft:overworld"),new Vector3(0,64,0),new Vector3(0,1,0),PhysicsMaterial.ImpactEffect.WOOD,12,.08,42);
        var buffer=new FriendlyByteBuf(Unpooled.buffer());try{ImpactEffectPacket.encode(p,buffer);assertEquals(p,ImpactEffectPacket.decode(buffer));}finally{buffer.release();}
        assertThrows(IllegalArgumentException.class,()->new ImpactEffectPacket(p.dimension(),p.position(),p.normal(),p.effect(),17,.08,42));
    }
}
