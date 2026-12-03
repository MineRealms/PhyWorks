package cn.minerealms.phyworks.network;

import cn.minerealms.phyworks.geometry.DamageMeshCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import java.util.UUID;

//? if neoforge {
/*import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.codec.StreamCodec;*///?}

/** Reliable server-to-client snapshot fragments, small enough for both loader payload limits. */
public record DamagePacket(ResourceLocation dimension, BlockPos position, UUID instanceId, String profile, String fingerprint,
                           String part, String mesh, String node, String sourceMaterial, long revision, UUID transferId,
                           int offset, int totalBytes, byte[] data)
        //? if neoforge {
        /*implements CustomPacketPayload*///?}
{
    public static final int CHUNK_BYTES=24*1024;
    //? if neoforge {
    /*public static final Type<DamagePacket> TYPE=new Type<>(ResourceLocation.tryParse("phyworks:damage"));
    public static final StreamCodec<FriendlyByteBuf,DamagePacket> STREAM_CODEC=CustomPacketPayload.codec(DamagePacket::encode,DamagePacket::decode);
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}*///?}
    public DamagePacket {
        if(dimension==null || position==null || instanceId==null || transferId==null || revision<0 || revision>4096
                || data==null || data.length>CHUNK_BYTES || totalBytes<0 || totalBytes>DamageMeshCodec.MAX_ENCODED_BYTES
                || offset<0 || offset>totalBytes || offset%CHUNK_BYTES!=0 || data.length!=Math.min(CHUNK_BYTES,totalBytes-offset)
                || revision==0 && (totalBytes!=0 || offset!=0) || revision>0 && (totalBytes==0 || data.length==0))
            throw new IllegalArgumentException("Invalid damage snapshot fragment");
        validateMetadata(profile,fingerprint,part,mesh,node,sourceMaterial);
        position=position.immutable();data=data.clone();
    }
    public static void validateMetadata(String profile,String fingerprint,String part,String mesh,String node,String sourceMaterial){
        for(String value:new String[]{profile,fingerprint,part,mesh,node,sourceMaterial})
            if(value==null || value.length()>256 || value.chars().anyMatch(c->c<32)) throw new IllegalArgumentException("Invalid damage metadata");
        if(profile.isEmpty() || fingerprint.isEmpty() || part.isEmpty()) throw new IllegalArgumentException("Missing damage source identity");
    }
    @Override public byte[] data(){return data.clone();}
    public int chunkSize(){return data.length;}
    public void copyInto(byte[] target){System.arraycopy(data,0,target,offset,data.length);}
    public static void encode(DamagePacket p,FriendlyByteBuf b){
        b.writeResourceLocation(p.dimension);b.writeBlockPos(p.position);b.writeUUID(p.instanceId);
        b.writeUtf(p.profile,256);b.writeUtf(p.fingerprint,256);b.writeUtf(p.part,256);b.writeUtf(p.mesh,256);b.writeUtf(p.node,256);b.writeUtf(p.sourceMaterial,256);
        b.writeVarLong(p.revision);b.writeUUID(p.transferId);b.writeVarInt(p.offset);b.writeVarInt(p.totalBytes);b.writeByteArray(p.data);
    }
    public static DamagePacket decode(FriendlyByteBuf b){return new DamagePacket(b.readResourceLocation(),b.readBlockPos(),b.readUUID(),
            b.readUtf(256),b.readUtf(256),b.readUtf(256),b.readUtf(256),b.readUtf(256),b.readUtf(256),b.readVarLong(),b.readUUID(),
            b.readVarInt(),b.readVarInt(),b.readByteArray(CHUNK_BYTES));}
}
