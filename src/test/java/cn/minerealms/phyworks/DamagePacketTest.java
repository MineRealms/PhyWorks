package cn.minerealms.phyworks;

import cn.minerealms.phyworks.network.*;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class DamagePacketTest {
    private static DamagePacket packet(UUID identity,UUID transfer,long revision,int offset,int size,String source){
        return new DamagePacket(ResourceLocation.tryParse("minecraft:overworld"),new BlockPos(4,65,8),identity,"test:wood",source,"0:wood","wood","node","woodMat",
                revision,transfer,offset,size,new byte[Math.min(DamagePacket.CHUNK_BYTES,size-offset)]);
    }
    @Test void packetCodecRetainsIdentityAndBounds(){
        var original=packet(UUID.randomUUID(),UUID.randomUUID(),4,0,50000,"hash");
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{DamagePacket.encode(original,buffer);var decoded=DamagePacket.decode(buffer);
            assertEquals(original.instanceId(),decoded.instanceId());assertEquals(original.transferId(),decoded.transferId());
            assertEquals(original.revision(),decoded.revision());assertArrayEquals(original.data(),decoded.data());assertEquals(0,buffer.readableBytes());
        }finally{buffer.release();}
        assertThrows(IllegalArgumentException.class,()->packet(UUID.randomUUID(),UUID.randomUUID(),1,1,50000,"hash"));
        assertThrows(IllegalArgumentException.class,()->packet(UUID.randomUUID(),UUID.randomUUID(),0,0,100,"hash"));
        assertThrows(IllegalArgumentException.class,()->new DamageReplication.Snapshot(new BlockPos(1,2,3),UUID.randomUUID(),"test:wood","hash",
                "wood","invalid\nmesh","node","material",1,new cn.minerealms.phyworks.geometry.DamageMeshCodec.Encoded(new byte[]{1})));
    }
    @Test void assemblyIsOrderedBoundedExpiresAndRejectsMetadataChanges(){
        var assembler=new DamageAssembler();UUID id=UUID.randomUUID(),transfer=UUID.randomUUID();
        assertNull(assembler.accept(packet(id,transfer,1,DamagePacket.CHUNK_BYTES,50000,"hash"),1));
        assertEquals(0,assembler.byteSize());
        assertNull(assembler.accept(packet(id,transfer,1,0,50000,"hash"),2));assertEquals(50000,assembler.byteSize());
        assertThrows(IllegalArgumentException.class,()->assembler.accept(packet(id,transfer,1,DamagePacket.CHUNK_BYTES,50000,"different"),3));
        assertEquals(0,assembler.byteSize());
        assertNull(assembler.accept(packet(id,transfer,2,0,50000,"hash"),4));
        assertNull(assembler.accept(packet(id,UUID.randomUUID(),1,0,100,"hash"),5));
        assertNull(assembler.accept(packet(id,transfer,2,DamagePacket.CHUNK_BYTES,50000,"hash"),6));
        var complete=assembler.accept(packet(id,transfer,2,DamagePacket.CHUNK_BYTES*2,50000,"hash"),7);
        assertNotNull(complete);assertEquals(50000,complete.encoded().size());assertEquals(0,assembler.byteSize());
        assembler.accept(packet(id,UUID.randomUUID(),3,0,50000,"hash"),8);assembler.expire(16_000_000_009L);assertEquals(0,assembler.byteSize());
        for(int i=0;i<9;i++)assembler.accept(packet(UUID.randomUUID(),UUID.randomUUID(),1,0,100000,"hash"),17_000_000_000L);
        assertEquals(800000,assembler.byteSize());assembler.clear();assertEquals(0,assembler.byteSize());
    }
    @Test void slowTransferExpiresOnlyWhenProgressStops(){
        var assembler=new DamageAssembler();UUID id=UUID.randomUUID(),transfer=UUID.randomUUID();
        assertNull(assembler.accept(packet(id,transfer,1,0,100000,"hash"),0));
        assertNull(assembler.accept(packet(id,transfer,1,DamagePacket.CHUNK_BYTES,100000,"hash"),10_000_000_000L));
        assertNull(assembler.accept(packet(id,transfer,1,DamagePacket.CHUNK_BYTES*2,100000,"hash"),20_000_000_000L));
        assembler.expire(30_000_000_000L);assertEquals(100000,assembler.byteSize());
        // Duplicate/out-of-order fragments do not keep an abandoned transfer alive.
        assertNull(assembler.accept(packet(id,transfer,1,DamagePacket.CHUNK_BYTES,100000,"hash"),30_000_000_000L));
        assembler.expire(36_000_000_000L);assertEquals(0,assembler.byteSize());
    }
}
