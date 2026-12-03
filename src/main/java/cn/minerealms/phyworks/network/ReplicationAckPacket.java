package cn.minerealms.phyworks.network;

import net.minecraft.network.FriendlyByteBuf;
import java.util.Objects;
import java.util.UUID;
//? if neoforge {
/*import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.codec.StreamCodec;*///?}

/** Only the isolated smoke consumes this acknowledgement; it cannot change physics settings. */
public record ReplicationAckPacket(UUID session,int phase,boolean passed,String detail)
        //? if neoforge {
        /*implements CustomPacketPayload*///?}
{
    //? if neoforge {
    /*public static final Type<ReplicationAckPacket> TYPE=new Type<>(net.minecraft.resources.ResourceLocation.tryParse("phyworks:replication_ack"));
    public static final StreamCodec<FriendlyByteBuf,ReplicationAckPacket> STREAM_CODEC=CustomPacketPayload.codec(ReplicationAckPacket::encode,ReplicationAckPacket::decode);
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}*///?}
    public ReplicationAckPacket {
        Objects.requireNonNull(session);
        if(phase<1||phase>3||detail==null||detail.length()>256)throw new IllegalArgumentException("Invalid replication acknowledgement");
    }
    public static void encode(ReplicationAckPacket packet,FriendlyByteBuf buffer){buffer.writeUUID(packet.session);buffer.writeVarInt(packet.phase);buffer.writeBoolean(packet.passed);buffer.writeUtf(packet.detail,256);}
    public static ReplicationAckPacket decode(FriendlyByteBuf buffer){return new ReplicationAckPacket(buffer.readUUID(),buffer.readVarInt(),buffer.readBoolean(),buffer.readUtf(256));}
}
