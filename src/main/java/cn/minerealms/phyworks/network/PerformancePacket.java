package cn.minerealms.phyworks.network;

import cn.minerealms.phyworks.api.PerformanceMode;
import net.minecraft.network.FriendlyByteBuf;
import java.util.Objects;
//? if neoforge {
/*import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.codec.StreamCodec;*///?}

/** Display state only. There is deliberately no client request to change this policy. */
public record PerformancePacket(PerformanceMode mode)
        //? if neoforge {
        /*implements CustomPacketPayload*///?}
{
    //? if neoforge {
    /*public static final Type<PerformancePacket> TYPE=new Type<>(net.minecraft.resources.ResourceLocation.tryParse("phyworks:performance"));
    public static final StreamCodec<FriendlyByteBuf,PerformancePacket> STREAM_CODEC=CustomPacketPayload.codec(PerformancePacket::encode,PerformancePacket::decode);
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}*///?}
    public PerformancePacket {Objects.requireNonNull(mode);}
    public static void encode(PerformancePacket p,FriendlyByteBuf b){b.writeEnum(p.mode);}
    public static PerformancePacket decode(FriendlyByteBuf b){return new PerformancePacket(b.readEnum(PerformanceMode.class));}
}
