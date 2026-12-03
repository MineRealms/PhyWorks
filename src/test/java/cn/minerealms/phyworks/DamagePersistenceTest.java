package cn.minerealms.phyworks;

import cn.minerealms.phyworks.geometry.*;
import cn.minerealms.phyworks.minecraft.*;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DamagePersistenceTest {
    private static DamageMeshCodec.Encoded encoded() {
        float[] vertices={0,0,0,1,0,0,0,1,0};int[] faces={0,1,2};
        var surface=new SurfaceMesh(vertices,faces,null,new float[]{0,0,1,0,0,1},null);
        return DamageMeshCodec.encode(new SolidGeometry.Mesh(vertices,faces,1),surface);
    }
    @Test void compressedMeshRoundtripAndCorruptionLimits() {
        var encoded=encoded();var decoded=DamageMeshCodec.decode(encoded);
        assertArrayEquals(new float[]{0,0,1,0,0,1},decoded.surface().texCoords());
        assertEquals(1,decoded.topology().volumeM3());
        byte[] copy=encoded.bytes();copy[0]^=1;
        assertThrows(IllegalArgumentException.class,()->DamageMeshCodec.decode(new DamageMeshCodec.Encoded(copy)));
        assertNotEquals(copy[0],encoded.bytes()[0]);
        assertThrows(IllegalArgumentException.class,()->new DamageMeshCodec.Encoded(new byte[DamageMeshCodec.MAX_ENCODED_BYTES+1]));
        assertThrows(IllegalArgumentException.class,()->DamageMeshCodec.decode(new DamageMeshCodec.Encoded(new byte[]{1,2,3})));
    }
    @Test void savedWorldRoundtripSeparatesPositionIdentityAndSourceHash() {
        var data=new DamageWorldData();var id=UUID.randomUUID();var pos=new BlockPos(4,65,9);
        data.put(new DamageWorldData.Entry(pos,id,"test:column","source-a","0:Column",2,encoded()));
        data.put(new DamageWorldData.Entry(pos,id,"test:column","source-a","1:Glass",3,encoded()));
        var loaded=DamageWorldData.load(data.saveData(new CompoundTag()));
        assertEquals(2,loaded.at(pos,id).size());assertEquals(0,loaded.at(pos,UUID.randomUUID()).size());
        assertEquals("source-a",loaded.at(pos,id).get(0).fingerprint());assertEquals(data.byteSize(),loaded.byteSize());
        loaded.pruneOtherInstances(pos,UUID.randomUUID());assertEquals(0,loaded.size());assertEquals(0,loaded.byteSize());
        data.remove(pos,UUID.randomUUID());assertEquals(2,data.size());
        data.remove(pos,id);assertEquals(0,data.size());assertEquals(0,data.byteSize());
    }
    @Test void destructionIsOptInAndSelectorsAndNumericBudgetsAreStrict() {
        assertFalse(DestructionProfiles.parse(JsonParser.parseString("{}").getAsJsonObject()).enabled());
        var policy=DestructionProfiles.parse(JsonParser.parseString("{\"enabled\":true,\"meshes\":[\"Wood.*\"],\"segments\":24}").getAsJsonObject());
        assertTrue(policy.includes("Wood.Column"));assertFalse(policy.includes("WoodXColumn"));assertEquals(24,policy.segments());
        for(String json:new String[]{"{\"segments\":8.5}","{\"enabled\":\"true\"}","{\"meshes\":[]}","{\"maxRadiusM\":2}","{\"unknown\":1}"})
            assertThrows(IllegalArgumentException.class,()->DestructionProfiles.parse(JsonParser.parseString(json).getAsJsonObject()));
    }
}
