package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.compat.tacz.TaczProjectilePresets;
import cn.minerealms.phyworks.minecraft.DestructionProfiles;
import cn.minerealms.phyworks.minecraft.DamageWorldData;
import cn.minerealms.phyworks.geometry.DamageMeshCodec;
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

class DynamicsReplicationTest {
    @Test void movingChildrenInheritVelocityAtTheirOwnCenterAndLocalQueriesRoundtrip(){
        float q=(float)Math.sqrt(.5);
        var parent=new BodyState(new Vector3(20,30,40),new Rotation(0,q,0,q),new Vector3(1,2,3),false,new Vector3(0,2,0));
        var oldCenter=new Vector3(0,1,0);var newCenter=new Vector3(1,1,0);
        var child=BodyTransforms.child(parent,oldCenter,newCenter);
        assertEquals(20,child.position().x(),1e-5);assertEquals(30,child.position().y(),1e-5);assertEquals(39,child.position().z(),1e-5);
        assertEquals(-1,child.velocity().x(),1e-5);assertEquals(2,child.velocity().y(),1e-5);assertEquals(3,child.velocity().z(),1e-5);
        Vector3 local=new Vector3(.3,.7,-.8);
        assertTrue(BodyTransforms.localPoint(parent,oldCenter,BodyTransforms.worldPoint(parent,oldCenter,local)).subtract(local).length()<1e-6);
    }
    @Test void packetAndWorldSaveKeepEachComponentIdentityAndPose(){
        var position=new BlockPos(10,100,20);var identity=UUID.randomUUID();
        var a=new BodyState(new Vector3(10,101,20),Rotation.IDENTITY,new Vector3(1,2,3),false,new Vector3(0,2,0));
        var b=new BodyState(new Vector3(12,100.5,20),Rotation.IDENTITY,Vector3.ZERO,true);
        var packet=new FragmentPosePacket(ResourceLocation.tryParse("minecraft:overworld"),position,identity,"can",9,400,17,a);
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{FragmentPosePacket.encode(packet,buffer);assertEquals(packet,FragmentPosePacket.decode(buffer));assertEquals(0,buffer.readableBytes());}finally{buffer.release();}
        var data=new DamageWorldData();
        data.put(new DamageWorldData.Entry(position,identity,"test:can","mesh","can",9,new DamageMeshCodec.Encoded(new byte[]{1}),Map.of(17,a,18,b)));
        var restored=DamageWorldData.load(data.saveData(new CompoundTag()));
        assertEquals(Map.of(17,a,18,b),restored.at(position,identity).get(0).fragmentPoses());
        data.poses(position,identity,"can",Map.of(18,b));
        assertEquals(Set.of(18),data.at(position,identity).get(0).fragmentPoses().keySet());
    }
    @Test void stockAntimaterielAmmoHasDistinctPhysicalInputsAndFractureRulesAreStrict(){
        var small=TaczProjectilePresets.all().get("tacz:9mm");var large=TaczProjectilePresets.all().get("tacz:50bmg");
        assertNotNull(small);assertNotNull(large);assertTrue(large.massKg()>small.massKg()*5);assertTrue(large.diameterM()>small.diameterM());
        var policy=DestructionProfiles.parse(JsonParser.parseString("{\"enabled\":true,\"fracture\":{\"anchored\":false,\"maxGeneration\":5,\"minimumEnergyJ\":18}}").getAsJsonObject());
        assertFalse(policy.fracture().anchored());assertEquals(5,policy.fracture().maxGeneration());
        assertThrows(IllegalArgumentException.class,()->DestructionProfiles.parse(JsonParser.parseString("{\"fracture\":{\"maxPieces\":1000}}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,()->DestructionProfiles.parse(JsonParser.parseString("{\"fracture\":{\"typo\":1}}").getAsJsonObject()));
    }
}
