package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.backend.physx.PhysXBackend;
import cn.minerealms.phyworks.geometry.*;
import cn.minerealms.phyworks.minecraft.*;
import cn.minerealms.phyworks.network.FragmentPosePacket;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SupportFractureTest {
    private static final float[] V={-.5f,-.5f,-.5f,.5f,-.5f,-.5f,.5f,.5f,-.5f,-.5f,.5f,-.5f,
            -.5f,-.5f,.5f,.5f,-.5f,.5f,.5f,.5f,.5f,-.5f,.5f,.5f};
    private static final int[] T={0,2,1,0,3,2,4,5,6,4,6,7,0,1,5,0,5,4,3,7,6,3,6,2,0,4,7,0,7,3,1,2,6,1,6,5};
    @Test void remainingCapAreaAccumulatesEnergyThenSeparatesAndRestoresARealFallingBody(){
        assertTrue(NativeGeometry.available(),NativeGeometry.status());
        var source=new SurfaceMesh(V,T,null,null,null);
        var bond=new SupportFracture.Bond(new Vector3(0,1,0),0,1000,100,.5,.001);
        try(var instance=new MeshDamageInstance("wood",source,10);var world=new PhysXBackend().createWorld(WorldSettings.defaults())){
            var contact=new Vector3(-.5,.1,.25);var impulse=new Vector3(3,0,1);
            assertTrue(instance.request(0,null,new SupportFracture.Load(bond,100,contact,impulse),Runnable::run));
            assertTrue(instance.commitReady(next->{assertNull(next.fragment());assertEquals(100,next.supportEnergyJ());}));
            assertTrue(instance.request(1,null,new SupportFracture.Load(bond,950,contact,impulse),Runnable::run));
            instance.commitReady(next->{assertNotNull(next.fragment());assertEquals(.5,next.topology().volumeM3(),1e-6);});
            var revision=instance.snapshot();var piece=revision.fragment();assertEquals(.25,piece.center().y(),1e-6);
            assertEquals(1,SupportFracture.capArea(revision.topology(),new Vector3(0,1,0),0),1e-6);
            var decoded=DamageMeshCodec.decode(revision.encoded());assertNotNull(decoded.fragment());assertEquals(1050,decoded.supportEnergyJ());
            assertEquals(1,revision.topology().volumeM3()+piece.topology().volumeM3(),1e-6);
            var origin=new Vector3(0,3,0);
            world.addBody(BodyDefinition.box(BodyType.STATIC,new Vector3(0,-.5,0),new Vector3(20,.5,20),1));
            var body=world.addBody(new BodyDefinition(BodyType.DYNAMIC,origin.add(piece.center()),Rotation.IDENTITY,List.of(),List.of(),
                    List.of(new ConvexMeshCollider("piece",PhysicsMaterial.DEFAULT,SupportFracture.convexPoints(piece))),SurfaceMaterial.DEFAULT,2));
            world.impulseAt(body,origin.add(piece.contact()),piece.impulse());
            for(int i=0;i<20;i++)world.advance(1.0/60);
            assertTrue(world.state(body).angularVelocity().length()>.1);assertTrue(world.state(body).position().y()<3.25);
            for(int i=0;i<1200;i++)world.advance(1.0/60);
            BodyState pose=world.state(body);assertTrue(pose.sleeping(),pose.toString());assertTrue(pose.position().y()>.1&&pose.position().y()<1);
            assertEquals(0,world.stats().nativeErrors());
            var data=new DamageWorldData();var id=UUID.randomUUID();var pos=new BlockPos(0,3,0);
            data.put(new DamageWorldData.Entry(pos,id,"test:wood","wood","piece",2,revision.encoded(),pose));
            var loaded=DamageWorldData.load(data.saveData(new CompoundTag()));assertEquals(pose,loaded.at(pos,id).get(0).fragmentPose());
            try(var restored=new MeshDamageInstance("wood",source,10)){
                assertTrue(restored.restore(2,loaded.at(pos,id).get(0).encoded(),Runnable::run));restored.commitReady(next->assertNotNull(next.fragment()));
                assertEquals(1050,restored.snapshot().supportEnergyJ());
            }
            world.velocity(body,new Vector3(0,1,0),new Vector3(0,2,0),false);assertEquals(2,world.state(body).angularVelocity().y(),1e-6);
        }
    }
    @Test void supportAreaUsesRemainingMaterialAndPolicyRejectsInvalidNormal(){
        try(var solid=SolidGeometry.mesh(V,T);var projector=new SurfaceProjector(new SurfaceMesh(V,T,null,null,null))){
            solid.cutTunnel(new Vector3(-.5,0,0),new Vector3(.5,0,0),.1,.15,16);
            var halves=solid.splitByPlane(new Vector3(0,1,0),0);
            try{double area=SupportFracture.capArea(halves.get(0).snapshot(),new Vector3(0,1,0),0);assertTrue(area>.6&&area<.9,"area="+area);}
            finally{halves.forEach(SolidGeometry::close);}
        }
        var policy=DestructionProfiles.parse(JsonParser.parseString("{\"support\":{\"normal\":[0,2,0],\"offsetM\":0.5}}").getAsJsonObject());
        assertEquals(1,policy.support().normal().length(),1e-9);
        assertThrows(IllegalArgumentException.class,()->DestructionProfiles.parse(JsonParser.parseString("{\"support\":{\"normal\":[0,0,0]}}").getAsJsonObject()));
    }
    @Test void fragmentPoseCodecPreservesOwnerRevisionAndMotion(){
        var state=new BodyState(new Vector3(2,3,4),Rotation.IDENTITY,new Vector3(1,2,3),false,new Vector3(.1,.2,.3));
        var original=new FragmentPosePacket(ResourceLocation.tryParse("minecraft:overworld"),new BlockPos(1,2,3),UUID.randomUUID(),"wood",2,42,state);
        var b=new FriendlyByteBuf(Unpooled.buffer());try{FragmentPosePacket.encode(original,b);assertEquals(original,FragmentPosePacket.decode(b));assertEquals(0,b.readableBytes());}finally{b.release();}
    }
}
