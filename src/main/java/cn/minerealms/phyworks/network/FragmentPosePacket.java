package cn.minerealms.phyworks.network;

import cn.minerealms.phyworks.api.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import java.util.*;
//? if neoforge {
/*import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.codec.StreamCodec;*///?}

/** Absolute server pose for one stable component ID of a topology revision. */
public record FragmentPosePacket(ResourceLocation dimension,BlockPos owner,UUID identity,String part,long revision,long tick,int fragmentId,BodyState state)
        //? if neoforge {
        /*implements CustomPacketPayload*///?}
{
    public FragmentPosePacket(ResourceLocation dimension,BlockPos owner,UUID identity,String part,long revision,long tick,BodyState state){this(dimension,owner,identity,part,revision,tick,1,state);}
    //? if neoforge {
    /*public static final Type<FragmentPosePacket> TYPE=new Type<>(ResourceLocation.tryParse("phyworks:fragment_pose"));
    public static final StreamCodec<FriendlyByteBuf,FragmentPosePacket> STREAM_CODEC=CustomPacketPayload.codec(FragmentPosePacket::encode,FragmentPosePacket::decode);
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}*///?}
    public FragmentPosePacket {
        Objects.requireNonNull(dimension);Objects.requireNonNull(owner);Objects.requireNonNull(identity);Objects.requireNonNull(state);
        if(part==null||part.isEmpty()||part.length()>256||part.chars().anyMatch(c->c<32)||revision<1||revision>4096
                ||state.position().subtract(new Vector3(owner.getX()+.5,owner.getY(),owner.getZ()+.5)).length()>128
                ||fragmentId<1||fragmentId>262144||state.velocity().length()>10000||state.angularVelocity().length()>10000)throw new IllegalArgumentException("Invalid fragment pose");
        owner=owner.immutable();
    }
    public static void encode(FragmentPosePacket p,FriendlyByteBuf b){
        b.writeResourceLocation(p.dimension);b.writeBlockPos(p.owner);b.writeUUID(p.identity);b.writeUtf(p.part,256);b.writeVarLong(p.revision);b.writeLong(p.tick);
        b.writeVarInt(p.fragmentId);
        vector(b,p.state.position());var r=p.state.rotation();b.writeFloat(r.x());b.writeFloat(r.y());b.writeFloat(r.z());b.writeFloat(r.w());
        vector(b,p.state.velocity());vector(b,p.state.angularVelocity());b.writeBoolean(p.state.sleeping());
    }
    public static FragmentPosePacket decode(FriendlyByteBuf b){
        var dim=b.readResourceLocation();var pos=b.readBlockPos();var identity=b.readUUID();String part=b.readUtf(256);long rev=b.readVarLong(),tick=b.readLong();
        int fragmentId=b.readVarInt();Vector3 point=vector(b);Rotation r=new Rotation(b.readFloat(),b.readFloat(),b.readFloat(),b.readFloat());Vector3 v=vector(b),a=vector(b);boolean sleep=b.readBoolean();
        return new FragmentPosePacket(dim,pos,identity,part,rev,tick,fragmentId,new BodyState(point,r,v,sleep,a));
    }
    private static void vector(FriendlyByteBuf b,Vector3 v){b.writeDouble(v.x());b.writeDouble(v.y());b.writeDouble(v.z());}
    private static Vector3 vector(FriendlyByteBuf b){return new Vector3(b.readDouble(),b.readDouble(),b.readDouble());}
}
