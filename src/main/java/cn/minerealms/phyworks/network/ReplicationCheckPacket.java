package cn.minerealms.phyworks.network;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.geometry.SurfaceMesh;
import cn.minerealms.phyworks.geometry.SupportFracture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import java.util.*;
//? if neoforge {
/*import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.codec.StreamCodec;*///?}

/** Opt-in verification expectations. These are never applied to client geometry or motion. */
public record ReplicationCheckPacket(UUID session,int phase,List<Fixture> fixtures,List<DebrisSample> debris)
        //? if neoforge {
        /*implements CustomPacketPayload*///?}
{
    //? if neoforge {
    /*public static final Type<ReplicationCheckPacket> TYPE=new Type<>(net.minecraft.resources.ResourceLocation.tryParse("phyworks:replication_check"));
    public static final StreamCodec<FriendlyByteBuf,ReplicationCheckPacket> STREAM_CODEC=CustomPacketPayload.codec(ReplicationCheckPacket::encode,ReplicationCheckPacket::decode);
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}*///?}
    public record Geometry(int triangles,int hash){}
    public record DebrisSample(long tick,long seed,DebrisBurstPacket.Kind kind,int count,int initialStateHash){
        public DebrisSample{
            Objects.requireNonNull(kind);
            if(tick<0||count<1||count>DebrisBurstPacket.MAX_COUNT)throw new IllegalArgumentException("Invalid debris expectation");
        }
        public static DebrisSample of(DebrisBurstPacket packet){
            return new DebrisSample(packet.serverTick(),packet.seed(),packet.kind(),packet.count(),cn.minerealms.phyworks.core.DebrisRecipe.expand(packet).hashCode());
        }
    }
    public record Sample(int id,long revision,long tick,BodyState state){
        public Sample {
            Objects.requireNonNull(state);
            if(id<1||id>262144||revision<1||revision>4096||tick<0||state.velocity().length()>10000||state.angularVelocity().length()>10000)
                throw new IllegalArgumentException("Invalid replication sample");
        }
        public static Sample of(FragmentPosePacket packet){return new Sample(packet.fragmentId(),packet.revision(),packet.tick(),packet.state());}
    }
    public record Fixture(BlockPos position,UUID identity,String part,long revision,Set<Integer> ids,Geometry geometry,List<Sample> samples){
        public Fixture {
            Objects.requireNonNull(position);Objects.requireNonNull(identity);Objects.requireNonNull(geometry);
            ids=Set.copyOf(ids);samples=List.copyOf(samples);position=position.immutable();
            if(part==null||part.isEmpty()||part.length()>256||part.chars().anyMatch(c->c<32)||revision<1||revision>4096||ids.size()>32||samples.size()>64
                    ||ids.stream().anyMatch(id->id<1||id>262144)||geometry.triangles()<1||geometry.triangles()>10_000_000)
                throw new IllegalArgumentException("Invalid replication fixture");
            for(var sample:samples)if(!ids.contains(sample.id())||sample.revision()>revision
                    ||sample.state().position().subtract(new Vector3(position.getX()+.5,position.getY(),position.getZ()+.5)).length()>128)
                throw new IllegalArgumentException("Sample does not belong to fixture");
        }
    }
    public ReplicationCheckPacket {
        Objects.requireNonNull(session);fixtures=List.copyOf(fixtures);debris=List.copyOf(debris);
        if(phase<1||phase>3||fixtures.isEmpty()||fixtures.size()>2||debris.size()>32)throw new IllegalArgumentException("Invalid replication check");
    }
    public ReplicationCheckPacket(UUID session,int phase,List<Fixture> fixtures){this(session,phase,fixtures,List.of());}
    public static Geometry geometry(SurfaceMesh anchor,Collection<SupportFracture.Fragment> fragments){
        int triangles=anchor.triangles().length/3,hash=hash(anchor);
        for(var piece:fragments.stream().sorted(Comparator.comparingInt(SupportFracture.Fragment::id)).toList()){
            triangles+=piece.surface().triangles().length/3;
            hash=31*hash+piece.id();hash=31*hash+piece.parentId();hash=31*hash+piece.generation();
            hash=31*hash+piece.center().hashCode();hash=31*hash+hash(piece.surface());
        }
        return new Geometry(triangles,hash);
    }
    private static int hash(SurfaceMesh mesh){
        int hash=Arrays.hashCode(mesh.vertices());hash=31*hash+Arrays.hashCode(mesh.triangles());
        hash=31*hash+Arrays.hashCode(mesh.normals());hash=31*hash+Arrays.hashCode(mesh.texCoords());return 31*hash+Arrays.hashCode(mesh.colors());
    }
    public static void encode(ReplicationCheckPacket packet,FriendlyByteBuf buffer){
        buffer.writeUUID(packet.session);buffer.writeVarInt(packet.phase);buffer.writeVarInt(packet.fixtures.size());
        for(var fixture:packet.fixtures){
            buffer.writeBlockPos(fixture.position());buffer.writeUUID(fixture.identity());buffer.writeUtf(fixture.part(),256);buffer.writeVarLong(fixture.revision());
            buffer.writeVarInt(fixture.ids().size());for(int id:fixture.ids().stream().sorted().toList())buffer.writeVarInt(id);
            buffer.writeVarInt(fixture.geometry().triangles());buffer.writeInt(fixture.geometry().hash());buffer.writeVarInt(fixture.samples().size());
            for(var sample:fixture.samples()){
                buffer.writeVarInt(sample.id());buffer.writeVarLong(sample.revision());buffer.writeLong(sample.tick());
                vector(buffer,sample.state().position());var r=sample.state().rotation();buffer.writeFloat(r.x());buffer.writeFloat(r.y());buffer.writeFloat(r.z());buffer.writeFloat(r.w());
                vector(buffer,sample.state().velocity());vector(buffer,sample.state().angularVelocity());buffer.writeBoolean(sample.state().sleeping());
            }
        }
        buffer.writeVarInt(packet.debris.size());
        for(var debris:packet.debris){buffer.writeLong(debris.tick());buffer.writeLong(debris.seed());buffer.writeEnum(debris.kind());buffer.writeVarInt(debris.count());buffer.writeInt(debris.initialStateHash());}
    }
    public static ReplicationCheckPacket decode(FriendlyByteBuf buffer){
        UUID session=buffer.readUUID();int phase=buffer.readVarInt(),count=count(buffer,2);List<Fixture> fixtures=new ArrayList<>();
        for(int i=0;i<count;i++){
            var position=buffer.readBlockPos();var identity=buffer.readUUID();var part=buffer.readUtf(256);long revision=buffer.readVarLong();
            int idsCount=count(buffer,32);Set<Integer> ids=new LinkedHashSet<>();
            for(int j=0;j<idsCount;j++)if(!ids.add(buffer.readVarInt()))throw new IllegalArgumentException("Duplicate expected component ID");
            var geometry=new Geometry(buffer.readVarInt(),buffer.readInt());int samplesCount=count(buffer,64);List<Sample> samples=new ArrayList<>();
            for(int j=0;j<samplesCount;j++){
                int id=buffer.readVarInt();long rev=buffer.readVarLong(),tick=buffer.readLong();var point=vector(buffer);
                var r=new Rotation(buffer.readFloat(),buffer.readFloat(),buffer.readFloat(),buffer.readFloat());var velocity=vector(buffer);var angular=vector(buffer);boolean sleeping=buffer.readBoolean();
                samples.add(new Sample(id,rev,tick,new BodyState(point,r,velocity,sleeping,angular)));
            }
            fixtures.add(new Fixture(position,identity,part,revision,ids,geometry,samples));
        }
        int debrisCount=count(buffer,32);List<DebrisSample> debris=new ArrayList<>();
        for(int i=0;i<debrisCount;i++)debris.add(new DebrisSample(buffer.readLong(),buffer.readLong(),buffer.readEnum(DebrisBurstPacket.Kind.class),buffer.readVarInt(),buffer.readInt()));
        return new ReplicationCheckPacket(session,phase,fixtures,debris);
    }
    private static int count(FriendlyByteBuf buffer,int maximum){int count=buffer.readVarInt();if(count<0||count>maximum)throw new IllegalArgumentException("Replication check budget exceeded");return count;}
    private static void vector(FriendlyByteBuf buffer,Vector3 value){buffer.writeDouble(value.x());buffer.writeDouble(value.y());buffer.writeDouble(value.z());}
    private static Vector3 vector(FriendlyByteBuf buffer){return new Vector3(buffer.readDouble(),buffer.readDouble(),buffer.readDouble());}
}
