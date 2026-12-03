package cn.minerealms.phyworks.network;

import cn.minerealms.phyworks.api.Vector3;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
//? if neoforge {
/*import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.codec.StreamCodec;*///?}

/** One bounded server recipe, never a stream of per-fragment transforms. SI units. */
public record DebrisBurstPacket(ResourceLocation dimension,long serverTick,int lifetimeTicks,long seed,Kind kind,
                                Vector3 entry,Vector3 exit,Vector3 direction,int entryCount,int exitCount,
                                double massKg,double energyJ,double densityKgM3,double diameterM,double heatKelvin)
        //? if neoforge {
        /*implements CustomPacketPayload*///?}
{
    public enum Kind {WOOD,STONE,GLASS,METAL}
    public static final int MAX_COUNT=48,MAX_LIFETIME_TICKS=160;
    //? if neoforge {
    /*public static final Type<DebrisBurstPacket> TYPE=new Type<>(ResourceLocation.tryParse("phyworks:debris_burst"));
    public static final StreamCodec<FriendlyByteBuf,DebrisBurstPacket> STREAM_CODEC=CustomPacketPayload.codec(DebrisBurstPacket::encode,DebrisBurstPacket::decode);
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}*///?}
    public DebrisBurstPacket {
        if(dimension==null||serverTick<0||lifetimeTicks<1||lifetimeTicks>MAX_LIFETIME_TICKS||kind==null
                ||!position(entry)||!position(exit)||entry.subtract(exit).length()>64||direction==null
                ||direction.length()<.999999||direction.length()>1.000001
                ||entryCount<0||exitCount<0||entryCount+exitCount<1||entryCount+exitCount>MAX_COUNT
                ||!range(massKg,1e-12,.25)||!range(energyJ,1e-12,800)||energyJ>.5*massKg*80*80*(1+1e-9)
                ||!range(densityKgM3,1,30000)||!range(diameterM,.0001,1)||!range(heatKelvin,0,10000))
            throw new IllegalArgumentException("Invalid debris recipe");
    }
    public int count(){return entryCount+exitCount;}
    public boolean expired(long gameTime){return gameTime-serverTick>=lifetimeTicks;}
    public static void encode(DebrisBurstPacket p,FriendlyByteBuf b){
        b.writeResourceLocation(p.dimension);b.writeLong(p.serverTick);b.writeVarInt(p.lifetimeTicks);b.writeLong(p.seed);b.writeEnum(p.kind);
        vector(b,p.entry);vector(b,p.exit);vector(b,p.direction);b.writeVarInt(p.entryCount);b.writeVarInt(p.exitCount);
        b.writeDouble(p.massKg);b.writeDouble(p.energyJ);b.writeDouble(p.densityKgM3);b.writeDouble(p.diameterM);b.writeDouble(p.heatKelvin);
    }
    public static DebrisBurstPacket decode(FriendlyByteBuf b){
        return new DebrisBurstPacket(b.readResourceLocation(),b.readLong(),b.readVarInt(),b.readLong(),b.readEnum(Kind.class),
                vector(b),vector(b),vector(b),b.readVarInt(),b.readVarInt(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble());
    }
    private static boolean range(double x,double low,double high){return Double.isFinite(x)&&x>=low&&x<=high;}
    private static boolean position(Vector3 p){return p!=null&&Math.abs(p.x())<=30_000_000&&Math.abs(p.z())<=30_000_000&&Math.abs(p.y())<=100000;}
    private static void vector(FriendlyByteBuf b,Vector3 p){b.writeDouble(p.x());b.writeDouble(p.y());b.writeDouble(p.z());}
    private static Vector3 vector(FriendlyByteBuf b){return new Vector3(b.readDouble(),b.readDouble(),b.readDouble());}
}
