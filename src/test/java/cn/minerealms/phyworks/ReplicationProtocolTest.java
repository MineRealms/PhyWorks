package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.geometry.SurfaceMesh;
import cn.minerealms.phyworks.network.*;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ReplicationProtocolTest {
    @Test void largestExpectedStateFitsTheForgePayloadAndPreservesExactMotionEvidence(){
        Set<Integer> ids=new LinkedHashSet<>();List<ReplicationCheckPacket.Sample> samples=new ArrayList<>();
        var state=new BodyState(new Vector3(8.5,180.4,8.5),Rotation.IDENTITY,new Vector3(.1,.2,.3),false,new Vector3(1,2,3));
        for(int id=1;id<=32;id++){
            ids.add(id);samples.add(new ReplicationCheckPacket.Sample(id,1,100,state));samples.add(new ReplicationCheckPacket.Sample(id,2,120,state));
        }
        var fixture=new ReplicationCheckPacket.Fixture(new BlockPos(8,180,8),UUID.randomUUID(),"x".repeat(256),2,ids,new ReplicationCheckPacket.Geometry(100_000,42),samples);
        List<ReplicationCheckPacket.DebrisSample> debris=new ArrayList<>();
        for(int i=0;i<32;i++)debris.add(new ReplicationCheckPacket.DebrisSample(100+i,42L+i,DebrisBurstPacket.Kind.GLASS,DebrisBurstPacket.MAX_COUNT,1234+i));
        var expected=new ReplicationCheckPacket(UUID.randomUUID(),3,List.of(fixture,fixture),debris);
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{
            ReplicationCheckPacket.encode(expected,buffer);assertTrue(buffer.readableBytes()<32767,"Both fixtures must fit Forge's custom-payload limit");
            assertEquals(expected,ReplicationCheckPacket.decode(buffer));assertEquals(0,buffer.readableBytes());
        }finally{buffer.release();}
    }
    @Test void malformedExpectationCountsAreRejectedBeforeAllocatingFixtures(){
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{
            buffer.writeUUID(UUID.randomUUID());buffer.writeVarInt(1);buffer.writeVarInt(3);
            assertThrows(IllegalArgumentException.class,()->ReplicationCheckPacket.decode(buffer));
        }finally{buffer.release();}
    }
    @Test void geometryEvidenceIncludesTextureAndInteriorColorAttributes(){
        float[] points={0,0,0,1,0,0,0,1,0};int[] triangles={0,1,2};
        var plain=new SurfaceMesh(points,triangles,null,new float[]{0,0,1,0,0,1},null);
        var changedUv=new SurfaceMesh(points,triangles,null,new float[]{0,0,.5f,0,0,1},null);
        var colored=new SurfaceMesh(points,triangles,null,plain.texCoords(),new float[]{1,0,0,1,1,0,0,1,1,0,0,1});
        assertNotEquals(ReplicationCheckPacket.geometry(plain,List.of()),ReplicationCheckPacket.geometry(changedUv,List.of()));
        assertNotEquals(ReplicationCheckPacket.geometry(plain,List.of()),ReplicationCheckPacket.geometry(colored,List.of()));
    }
    @Test void acknowledgementIsBoundedAndCarriesNoPhysicsMutation(){
        var expected=new ReplicationAckPacket(UUID.randomUUID(),3,true,"received topology and exact server poses verified");
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{ReplicationAckPacket.encode(expected,buffer);assertEquals(expected,ReplicationAckPacket.decode(buffer));assertEquals(0,buffer.readableBytes());}
        finally{buffer.release();}
        assertThrows(IllegalArgumentException.class,()->new ReplicationAckPacket(UUID.randomUUID(),4,true,""));
        assertThrows(IllegalArgumentException.class,()->new ReplicationAckPacket(UUID.randomUUID(),3,false,"x".repeat(257)));
    }
}
