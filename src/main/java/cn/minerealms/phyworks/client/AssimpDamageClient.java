package cn.minerealms.phyworks.client;

import cn.minerealms.assimploader.collision.ModelInstanceIdentity;
import cn.minerealms.assimploader.model.*;
import cn.minerealms.assimploader.render.*;
import cn.minerealms.assimploader.rendering.*;
import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.geometry.SurfaceMesh;
import cn.minerealms.phyworks.network.DamagePacket;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.joml.Matrix4f;

import java.util.*;

/** Optional Assimp client adapter. Generated buffers change only when server topology or source scene changes. */
public final class AssimpDamageClient {
    private record Key(long position,UUID identity) { }
    private static final class Part {
        final DamagePacket header;final SurfaceMesh surface;final long receivedAt;
        AssimpScene scene;AssimpMesh generated;
        Part(DamagePacket header,SurfaceMesh surface,long time){this.header=header;this.surface=surface;receivedAt=time;}
        void close(){if(generated!=null){CachedMeshRenderer.invalidateMesh(generated);OculusEntityBufferCache.invalidateStaticMesh(scene,generated);generated=null;scene=null;}}
    }
    private static final class ObjectState {
        final Map<String,Part> parts=new LinkedHashMap<>();
        AssimpScene cachedScene;List<SceneTransforms.Instance> instances;
    }
    private static final Map<Key,ObjectState> OBJECTS=new LinkedHashMap<>();
    private static final long MAX_BYTES=64L*1024*1024;
    private static long bytes;
    private static int parts;
    public static void register(){ModelInstanceRenderHooks.register(ResourceLocation.tryParse("phyworks:damage"),AssimpDamageClient::instances);}
    public static boolean accept(DamagePacket header,SurfaceMesh surface){
        var world=net.minecraft.client.Minecraft.getInstance().level;if(world==null)return false;
        Key key=new Key(header.position().asLong(),header.instanceId());ObjectState state=OBJECTS.get(key);
        Part old=state==null?null:state.parts.get(header.part());
        if(old!=null && old.header.revision()>header.revision())return false;
        long nextBytes=bytes-(old==null?0:old.surface.byteSize())+surface.byteSize();
        if(nextBytes>MAX_BYTES || old==null && parts>=128){PhyWorks.LOGGER.warn("Client damage geometry budget exceeded at {}",header.position());return false;}
        if(state==null){state=new ObjectState();OBJECTS.put(key,state);}
        if(old!=null)old.close();else parts++;
        state.parts.put(header.part(),new Part(header,surface,world.getGameTime()));state.cachedScene=null;state.instances=null;bytes=nextBytes;
        PhyWorks.LOGGER.debug("Applied damage snapshot: position={}, part={}, revision={}, bytes={}",header.position(),header.part(),header.revision(),surface.byteSize());
        return true;
    }
    private static List<SceneTransforms.Instance> instances(Level level,BlockPos position,AssimpScene source){
        if(!(level.getBlockEntity(position) instanceof ModelInstanceIdentity identity))return null;
        ObjectState state=OBJECTS.get(new Key(position.asLong(),identity.modelInstanceId()));if(state==null)return null;
        if(state.cachedScene==source && state.instances!=null)return state.instances;
        List<SceneTransforms.Instance> result=new ArrayList<>();
        for(var original:SceneTransforms.instances(source)){
            String node=original.node()==null?source.getNodeNameForMesh(original.mesh()):original.node().getName();
            Part replacement=null;
            for(var part:state.parts.values())if(part.header.mesh().equals(original.mesh().getName())&&part.header.node().equals(node==null?"":node)){replacement=part;break;}
            if(replacement==null){result.add(original);continue;}
            if(replacement.scene!=source || replacement.generated==null){
                replacement.close();var surface=replacement.surface;
                replacement.generated=AssimpMesh.fromOutwardTriangles(original.mesh().getName(),original.mesh().getMaterialIndex(),
                        surface.vertices(),surface.triangles(),surface.normals(),surface.texCoords(),surface.colors());replacement.scene=source;
            }
            result.add(new SceneTransforms.Instance(replacement.generated,new Matrix4f(),original.node()));
        }
        state.cachedScene=source;state.instances=List.copyOf(result);return state.instances;
    }
    public static void remove(BlockPos position,UUID identity,String part){
        Key key=new Key(position.asLong(),identity);ObjectState state=OBJECTS.get(key);if(state==null)return;
        Part old=state.parts.remove(part);if(old!=null){bytes-=old.surface.byteSize();parts--;old.close();state.cachedScene=null;state.instances=null;}
        if(state.parts.isEmpty())OBJECTS.remove(key);
    }
    public static void prune(Level world){
        for(var key:List.copyOf(OBJECTS.keySet())){
            BlockPos position=BlockPos.of(key.position());var entity=world.getBlockEntity(position);
            boolean expired=OBJECTS.get(key).parts.values().stream().allMatch(p->world.getGameTime()-p.receivedAt>100);
            if(!world.hasChunkAt(position) || entity instanceof ModelInstanceIdentity identity && !identity.modelInstanceId().equals(key.identity())
                    || expired && !(entity instanceof ModelInstanceIdentity)){
                for(String part:List.copyOf(OBJECTS.get(key).parts.keySet()))remove(position,key.identity(),part);
            }
        }
    }
    public static void clear(){for(var state:OBJECTS.values())for(var part:state.parts.values())part.close();OBJECTS.clear();bytes=0;parts=0;}
    public static boolean contains(long position,UUID identity,String part){var state=OBJECTS.get(new Key(position,identity));return state!=null&&state.parts.containsKey(part);}
    private AssimpDamageClient(){ }
}
