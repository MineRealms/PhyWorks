package cn.minerealms.phyworks.client;

import cn.minerealms.assimploader.collision.ModelInstanceIdentity;
import cn.minerealms.assimploader.model.*;
import cn.minerealms.assimploader.render.*;
import cn.minerealms.assimploader.rendering.*;
import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.geometry.SurfaceMesh;
import cn.minerealms.phyworks.geometry.DamageMeshCodec;
import cn.minerealms.phyworks.geometry.SupportFracture;
import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.network.DamagePacket;
import cn.minerealms.phyworks.network.FragmentPosePacket;
import cn.minerealms.phyworks.network.ReplicationCheckPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import net.minecraft.world.phys.AABB;

import java.util.*;

/** Optional Assimp client adapter. Generated buffers change only when server topology or source scene changes. */
public final class AssimpDamageClient {
    private record Key(long position,UUID identity) { }
    private static final class RenderPiece {
        final SupportFracture.Fragment fragment;final Matrix4f transform=new Matrix4f();final float radius;AssimpMesh mesh;
        RenderPiece(SupportFracture.Fragment fragment){this.fragment=fragment;float r=0;float[] v=fragment.surface().vertices();
            for(int i=0;i<v.length;i+=3)r=Math.max(r,(float)new Vector3(v[i],v[i+1],v[i+2]).subtract(fragment.center()).length());radius=r;}
    }
    private static final class Part {
        final DamagePacket header;final SurfaceMesh surface;final Map<Integer,RenderPiece> fragments=new LinkedHashMap<>();final long receivedAt;
        AssimpScene scene;AssimpMesh generated;
        Part(DamagePacket header,DamageMeshCodec.Decoded decoded,long time){this.header=header;this.surface=decoded.surface();receivedAt=time;
            for(var fragment:decoded.fragments())fragments.put(fragment.id(),new RenderPiece(fragment));}
        long byteSize(){return surface.byteSize()+fragments.values().stream().mapToLong(p->p.fragment.surface().byteSize()).sum();}
        void close(){List<AssimpMesh> meshes=new ArrayList<>();if(generated!=null)meshes.add(generated);for(var piece:fragments.values())if(piece.mesh!=null){meshes.add(piece.mesh);piece.mesh=null;}
            for(var mesh:meshes){CachedMeshRenderer.invalidateMesh(mesh);OculusEntityBufferCache.invalidateStaticMesh(scene,mesh);}generated=null;scene=null;}
    }
    private static final class ObjectState {
        final Map<String,Part> parts=new LinkedHashMap<>();
        AssimpScene cachedScene;List<SceneTransforms.Instance> instances;
    }
    private static final Map<Key,ObjectState> OBJECTS=new LinkedHashMap<>();
    private record PoseKey(Key owner,String part,int id){}
    private static final boolean REPLICATION_SMOKE=Boolean.getBoolean("phyworks.clientReplicationSmoke");
    private static final class Motion {
        FragmentPosePacket latest,first;BodyState previous;long received;long intervalNanos=100_000_000L;
        final Map<Long,FragmentPosePacket> history=REPLICATION_SMOKE?new LinkedHashMap<>():null;
    }
    private static final Map<PoseKey,Motion> MOTION=new LinkedHashMap<>();
    private static final long MAX_BYTES=64L*1024*1024;
    private static long bytes;
    private static int parts;
    public static void register(){ModelInstanceRenderHooks.register(ResourceLocation.tryParse("phyworks:damage"),AssimpDamageClient::instances);
        ModelInstanceRenderHooks.registerBounds(ResourceLocation.tryParse("phyworks:fragments"),AssimpDamageClient::bounds);}
    public static boolean accept(DamagePacket header,DamageMeshCodec.Decoded decoded){
        var world=net.minecraft.client.Minecraft.getInstance().level;if(world==null)return false;
        Key key=new Key(header.position().asLong(),header.instanceId());ObjectState state=OBJECTS.get(key);
        Part old=state==null?null:state.parts.get(header.part());
        if(old!=null && old.header.revision()>header.revision())return false;
        Part next=new Part(header,decoded,world.getGameTime());
        long nextBytes=bytes-(old==null?0:old.byteSize())+next.byteSize();
        if(nextBytes>MAX_BYTES || old==null && parts>=128){PhyWorks.LOGGER.warn("Client damage geometry budget exceeded at {}",header.position());return false;}
        if(state==null){state=new ObjectState();OBJECTS.put(key,state);}
        if(old!=null){
            next.scene=old.scene;
            if(sameSurface(old.surface,next.surface)){next.generated=old.generated;old.generated=null;}
            for(var entry:next.fragments.entrySet()){
                var prior=old.fragments.get(entry.getKey());
                if(prior!=null&&sameSurface(prior.fragment.surface(),entry.getValue().fragment.surface())){entry.getValue().mesh=prior.mesh;prior.mesh=null;}
            }
            old.close();
        }else parts++;
        state.parts.put(header.part(),next);state.cachedScene=null;state.instances=null;bytes=nextBytes;
        MOTION.entrySet().removeIf(e->e.getKey().owner().equals(key)&&e.getKey().part().equals(header.part())&&!next.fragments.containsKey(e.getKey().id())&&e.getValue().latest.revision()<=header.revision());
        PhyWorks.LOGGER.info("Applied damage snapshot: position={}, part={}, revision={}, bytes={}, fragments={}",header.position(),header.part(),header.revision(),next.byteSize(),next.fragments.size());
        return true;
    }
    private static List<SceneTransforms.Instance> instances(Level level,BlockPos position,AssimpScene source){
        if(!(level.getBlockEntity(position) instanceof ModelInstanceIdentity identity))return null;
        ObjectState state=OBJECTS.get(new Key(position.asLong(),identity.modelInstanceId()));if(state==null)return null;
        updateTransforms(state,position,identity.modelInstanceId());
        if(state.cachedScene==source && state.instances!=null)return state.instances;
        List<SceneTransforms.Instance> result=new ArrayList<>();
        for(var original:SceneTransforms.instances(source)){
            String node=original.node()==null?source.getNodeNameForMesh(original.mesh()):original.node().getName();
            Part replacement=null;
            for(var part:state.parts.values())if(part.header.mesh().equals(original.mesh().getName())&&part.header.node().equals(node==null?"":node)){replacement=part;break;}
            if(replacement==null){result.add(original);continue;}
            if(replacement.scene!=source){
                replacement.close();replacement.scene=source;
            }
            var surface=replacement.surface;
            if(replacement.generated==null&&!surface.isEmpty())replacement.generated=AssimpMesh.fromOutwardTriangles(original.mesh().getName(),original.mesh().getMaterialIndex(),
                    surface.vertices(),surface.triangles(),surface.normals(),surface.texCoords(),surface.colors());
            for(var piece:replacement.fragments.values())if(piece.mesh==null){var detached=piece.fragment.surface();
                    piece.mesh=AssimpMesh.fromOutwardTriangles(original.mesh().getName(),original.mesh().getMaterialIndex(),
                            detached.vertices(),detached.triangles(),detached.normals(),detached.texCoords(),detached.colors());
            }
            if(replacement.generated!=null)result.add(new SceneTransforms.Instance(replacement.generated,new Matrix4f(),original.node()));
            for(var piece:replacement.fragments.values())if(piece.mesh!=null)result.add(new SceneTransforms.Instance(piece.mesh,piece.transform,original.node()));
        }
        state.cachedScene=source;state.instances=List.copyOf(result);return state.instances;
    }
    public static void remove(BlockPos position,UUID identity,String part){
        Key key=new Key(position.asLong(),identity);ObjectState state=OBJECTS.get(key);if(state==null)return;
        Part old=state.parts.remove(part);if(old!=null){bytes-=old.byteSize();parts--;old.close();state.cachedScene=null;state.instances=null;}
        MOTION.keySet().removeIf(k->k.owner().equals(key)&&k.part().equals(part));
        if(state.parts.isEmpty())OBJECTS.remove(key);
    }
    public static void prune(Level world){
        long now=System.nanoTime();
        MOTION.entrySet().removeIf(e->!world.hasChunkAt(BlockPos.of(e.getKey().owner().position()))
                ||!OBJECTS.containsKey(e.getKey().owner())&&now-e.getValue().received>10_000_000_000L);
        for(var key:List.copyOf(OBJECTS.keySet())){
            BlockPos position=BlockPos.of(key.position());var entity=world.getBlockEntity(position);
            boolean expired=OBJECTS.get(key).parts.values().stream().allMatch(p->world.getGameTime()-p.receivedAt>100);
            if(!world.hasChunkAt(position) || entity instanceof ModelInstanceIdentity identity && !identity.modelInstanceId().equals(key.identity())
                    || expired && !(entity instanceof ModelInstanceIdentity)){
                for(String part:List.copyOf(OBJECTS.get(key).parts.keySet()))remove(position,key.identity(),part);
            }
        }
    }
    public static void clear(){for(var state:OBJECTS.values())for(var part:state.parts.values())part.close();OBJECTS.clear();MOTION.clear();bytes=0;parts=0;}
    public static void pose(FragmentPosePacket packet){
        PoseKey key=new PoseKey(new Key(packet.owner().asLong(),packet.identity()),packet.part(),packet.fragmentId());Motion motion=MOTION.get(key);
        if(motion!=null&&(motion.latest.revision()>packet.revision()||motion.latest.revision()==packet.revision()&&motion.latest.tick()>=packet.tick()))return;
        if(motion==null){if(MOTION.size()>=4096)return;motion=new Motion();MOTION.put(key,motion);}
        if(motion.latest!=null)motion.intervalNanos=Math.max(50_000_000L,Math.min(1_000_000_000L,(packet.tick()-motion.latest.tick())*50_000_000L));
        motion.previous=motion.latest==null?packet.state():motion.latest.state();motion.latest=packet;motion.received=System.nanoTime();
        if(REPLICATION_SMOKE){
            if(motion.first==null)motion.first=packet;
            motion.history.put(packet.tick(),packet);
            while(motion.history.size()>128)motion.history.remove(motion.history.keySet().iterator().next());
        }
    }
    private static BodyState pose(Part part,RenderPiece piece,BlockPos position,UUID identity){
        Motion motion=MOTION.get(new PoseKey(new Key(position.asLong(),identity),part.header.part(),piece.fragment.id()));
        if(motion==null)return new BodyState(new Vector3(position.getX()+.5,position.getY(),position.getZ()+.5).add(piece.fragment.center()),Rotation.IDENTITY,Vector3.ZERO,true);
        double alpha=Math.min(1,Math.max(0,(System.nanoTime()-motion.received)/(double)motion.intervalNanos));
        var a=motion.previous;var b=motion.latest.state();Vector3 point=a.position().scale(1-alpha).add(b.position().scale(alpha));
        Quaternionf rotation=new Quaternionf(a.rotation().x(),a.rotation().y(),a.rotation().z(),a.rotation().w()).slerp(new Quaternionf(b.rotation().x(),b.rotation().y(),b.rotation().z(),b.rotation().w()),(float)alpha).normalize();
        return new BodyState(point,new Rotation(rotation.x,rotation.y,rotation.z,rotation.w),b.velocity(),b.sleeping());
    }
    private static void updateTransforms(ObjectState state,BlockPos position,UUID identity){
        for(var part:state.parts.values())for(var piece:part.fragments.values()){var pose=pose(part,piece,position,identity);var r=pose.rotation();var center=piece.fragment.center();
            piece.transform.identity().translate((float)(pose.position().x()-position.getX()-.5),(float)(pose.position().y()-position.getY()),(float)(pose.position().z()-position.getZ()-.5))
                    .rotate(new Quaternionf(r.x(),r.y(),r.z(),r.w())).translate((float)-center.x(),(float)-center.y(),(float)-center.z());}
    }
    private static AABB bounds(Level level,BlockPos position,AABB original){
        if(!(level.getBlockEntity(position) instanceof ModelInstanceIdentity owner))return original;
        var state=OBJECTS.get(new Key(position.asLong(),owner.modelInstanceId()));if(state==null)return original;
        AABB result=original;for(var part:state.parts.values())for(var piece:part.fragments.values()){var pose=pose(part,piece,position,owner.modelInstanceId());var p=pose.position();float r=piece.radius+.1f;
            result=result.minmax(new AABB(p.x()-r,p.y()-r,p.z()-r,p.x()+r,p.y()+r,p.z()+r));}return result;
    }
    public static boolean contains(long position,UUID identity,String part){var state=OBJECTS.get(new Key(position,identity));return state!=null&&state.parts.containsKey(part);}
    public static int fragments(long position,UUID identity,String part){var state=OBJECTS.get(new Key(position,identity));var region=state==null?null:state.parts.get(part);return region==null?0:region.fragments.size();}
    public record DebugTopology(long revision,Set<Integer> fragmentIds,ReplicationCheckPacket.Geometry geometry){
        public DebugTopology {fragmentIds=Set.copyOf(fragmentIds);}
    }
    /** Inspection only: this reads topology decoded by the normal DamagePacket path. */
    public static DebugTopology debugTopology(long position,UUID identity,String part){
        var state=OBJECTS.get(new Key(position,identity));var region=state==null?null:state.parts.get(part);if(region==null)return null;
        return new DebugTopology(region.header.revision(),region.fragments.keySet(),ReplicationCheckPacket.geometry(region.surface,region.fragments.values().stream().map(piece->piece.fragment).toList()));
    }
    /** Exact received packets, retained only during the opt-in replication smoke. */
    public static FragmentPosePacket debugPose(long position,UUID identity,String part,int id,long tick){
        var motion=MOTION.get(new PoseKey(new Key(position,identity),part,id));
        if(motion==null||!REPLICATION_SMOKE)return null;
        if(motion.first!=null&&motion.first.tick()==tick)return motion.first;
        return motion.history.get(tick);
    }
    private static boolean sameSurface(SurfaceMesh a,SurfaceMesh b){return Arrays.equals(a.vertices(),b.vertices())&&Arrays.equals(a.triangles(),b.triangles())
            &&Arrays.equals(a.normals(),b.normals())&&Arrays.equals(a.texCoords(),b.texCoords())&&Arrays.equals(a.colors(),b.colors());}
    private AssimpDamageClient(){ }
}
