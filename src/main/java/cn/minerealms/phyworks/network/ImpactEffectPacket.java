package cn.minerealms.phyworks.network;

import cn.minerealms.phyworks.api.PhysicsMaterial;
import cn.minerealms.phyworks.api.Vector3;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
//? if neoforge {
/*import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.codec.StreamCodec;*///?}

/** Cosmetic initial conditions. Clients may discard these without changing gameplay. */
public record ImpactEffectPacket(ResourceLocation dimension,Vector3 position,Vector3 normal,
                                 PhysicsMaterial.ImpactEffect effect,int count,double speed,long seed)
        //? if neoforge {
        /*implements CustomPacketPayload*///?}
{
    //? if neoforge {
    /*public static final Type<ImpactEffectPacket> TYPE=new Type<>(ResourceLocation.tryParse("phyworks:impact_effect"));
    public static final StreamCodec<FriendlyByteBuf,ImpactEffectPacket> STREAM_CODEC=CustomPacketPayload.codec(ImpactEffectPacket::encode,ImpactEffectPacket::decode);
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}*///?}
    public ImpactEffectPacket{
        if(dimension==null||position==null||normal==null||effect==null||position.length()>100_000_000||normal.length()>1.01
                ||count<0||count>16||!Double.isFinite(speed)||speed<0||speed>.2)throw new IllegalArgumentException("Invalid cosmetic impact");
    }
    public static void encode(ImpactEffectPacket p,FriendlyByteBuf b){b.writeResourceLocation(p.dimension);vector(b,p.position);vector(b,p.normal);b.writeEnum(p.effect);b.writeByte(p.count);b.writeDouble(p.speed);b.writeLong(p.seed);}
    public static ImpactEffectPacket decode(FriendlyByteBuf b){return new ImpactEffectPacket(b.readResourceLocation(),vector(b),vector(b),b.readEnum(PhysicsMaterial.ImpactEffect.class),b.readUnsignedByte(),b.readDouble(),b.readLong());}
    private static void vector(FriendlyByteBuf b,Vector3 v){b.writeDouble(v.x());b.writeDouble(v.y());b.writeDouble(v.z());}
    private static Vector3 vector(FriendlyByteBuf b){return new Vector3(b.readDouble(),b.readDouble(),b.readDouble());}
}
