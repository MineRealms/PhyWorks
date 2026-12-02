package cn.minerealms.phyworks.network;

import cn.minerealms.phyworks.api.Vector3;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import java.util.UUID;

//? if neoforge {
/*import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.codec.StreamCodec;
*///?}

/** Server result plus exact trajectory correction. No client-to-server counterpart exists. */
public record ImpactPacket(ResourceLocation dimension, int entityId, UUID entityUuid, Vector3 position,
                           Vector3 velocity, Vector3 contact, Vector3 normal, String material,
                           int response, double incomingEnergyJ, double remainingEnergyJ)
        //? if neoforge {
        /*implements CustomPacketPayload*///?}
{
    //? if neoforge {
    /*public static final Type<ImpactPacket> TYPE=new Type<>(ResourceLocation.tryParse("phyworks:impact"));
    public static final StreamCodec<FriendlyByteBuf,ImpactPacket> STREAM_CODEC=CustomPacketPayload.codec(ImpactPacket::encode,ImpactPacket::decode);
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    *///?}
    public ImpactPacket {
        if(dimension==null||entityUuid==null||position==null||velocity==null||contact==null||normal==null||entityId<0
                ||position.length()>100_000_000||contact.length()>100_000_000||velocity.length()>5000||normal.length()>1.01
                ||material==null||material.isBlank()||material.length()>256||material.chars().anyMatch(c->c<32)
                ||response<0||response>2||!Double.isFinite(incomingEnergyJ)||!Double.isFinite(remainingEnergyJ)
                ||incomingEnergyJ<0||incomingEnergyJ>1e15||remainingEnergyJ<0||remainingEnergyJ>incomingEnergyJ+1e-6)
            throw new IllegalArgumentException("Invalid physics impact packet");
    }
    public static void encode(ImpactPacket p,FriendlyByteBuf b){
        b.writeResourceLocation(p.dimension);b.writeVarInt(p.entityId);b.writeUUID(p.entityUuid);
        write(b,p.position);write(b,p.velocity);write(b,p.contact);write(b,p.normal);
        b.writeUtf(p.material,256);b.writeByte(p.response);b.writeDouble(p.incomingEnergyJ);b.writeDouble(p.remainingEnergyJ);
    }
    public static ImpactPacket decode(FriendlyByteBuf b){
        return new ImpactPacket(b.readResourceLocation(),b.readVarInt(),b.readUUID(),read(b),read(b),read(b),read(b),
                b.readUtf(256),b.readUnsignedByte(),b.readDouble(),b.readDouble());
    }
    private static void write(FriendlyByteBuf b,Vector3 v){b.writeDouble(v.x());b.writeDouble(v.y());b.writeDouble(v.z());}
    private static Vector3 read(FriendlyByteBuf b){return new Vector3(b.readDouble(),b.readDouble(),b.readDouble());}
}
