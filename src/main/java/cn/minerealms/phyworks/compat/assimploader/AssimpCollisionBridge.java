package cn.minerealms.phyworks.compat.assimploader;

import cn.minerealms.assimploader.collision.*;
import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.api.RayHit;
import cn.minerealms.phyworks.minecraft.PhysicsMaterials;
import cn.minerealms.phyworks.minecraft.ServerPhysics;
import cn.minerealms.phyworks.geometry.FrozenGeometry;
import cn.minerealms.phyworks.geometry.NativeGeometry;
import cn.minerealms.phyworks.geometry.*;
import cn.minerealms.phyworks.ballistics.ImpactSolver;
import cn.minerealms.phyworks.ballistics.ProjectileSpec;
import cn.minerealms.phyworks.minecraft.DestructionProfiles;
import cn.minerealms.phyworks.minecraft.DamageWorldData;
import cn.minerealms.phyworks.network.DamageReplication;
import cn.minerealms.phyworks.network.FragmentPosePacket;
import cn.minerealms.phyworks.network.PhysicsNetworking;
import cn.minerealms.phyworks.minecraft.FragmentTerrain;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.*;
import java.util.concurrent.*;

/** Loaded only when AssimpLoader is installed. Geometry is prepared once per frozen profile. */
public final class AssimpCollisionBridge {
    private static final ResourceLocation SMOKE_PROFILE = ResourceLocation.tryParse("assimpshowcase:showcase/pbr_probe");
    private static final ResourceLocation SMOKE_CUBE_PROFILE = ResourceLocation.tryParse("assimpshowcase:showcase/knife_material");
    private static final String SMOKE_PROPERTY = "phyworks.assimpBridgeSmoke";
    private static boolean smokeRequested;
    private static long smokeStarted;
    private static BlockPos smokePosition;
    private static boolean smokeRemoving;
    private record Shapes(MeshCollisionDefinition.PhysicsMode mode, List<BoxCollider> boxes,
                          List<TriangleMeshCollider> meshes, Map<String,FrozenGeometry> queries,
                          Map<String,MeshCollisionPhysicsMesh> sources) implements AutoCloseable {
        @Override public void close() { queries.values().forEach(FrozenGeometry::close); }
    }
    public record Exit(Vector3 point, double thickness, boolean wholeCompound, boolean found) { }
    private record Attached(UUID token, ResourceLocation profile, BodyHandle body) { }
    private record DamageKey(BlockPos position, String part) { }
    private record QueuedImpact(MeshDamageInstance.Cut cut,SupportFracture.Load load){}
    private static final class DamageTarget {
        final MeshDamageInstance instance;final MeshCollisionPhysicsMesh source;final UUID persistentId;
        final ResourceLocation profile;final String fingerprint;final ArrayDeque<QueuedImpact> cuts=new ArrayDeque<>();
        DamageMeshCodec.Encoded restore;long restoreRevision;long runtimeBytes;boolean failed;
        BodyHandle fragmentBody;BodyState fragmentPose;boolean fragmentInstalled;
        DamageTarget(MeshDamageInstance instance,MeshCollisionPhysicsMesh source,UUID persistentId,ResourceLocation profile,String fingerprint){
            this.instance=instance;this.source=source;this.persistentId=persistentId;this.profile=profile;this.fingerprint=fingerprint;
        }
    }
    private static final Map<ServerLevel, State> STATES = new IdentityHashMap<>();
    private static final ThreadPoolExecutor DAMAGE_WORKERS = new ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8), task -> { Thread thread = new Thread(task, "PhyWorks mesh damage"); thread.setDaemon(true); return thread; },
            new ThreadPoolExecutor.AbortPolicy());
    static { DAMAGE_WORKERS.allowCoreThreadTimeOut(true); }

    public static void tick(ServerLevel level) {
        long revision = MeshCollisionInstanceRegistry.revision(level);
        State state = STATES.get(level);
        if (Boolean.getBoolean(SMOKE_PROPERTY) && !smokeRequested && level == level.getServer().overworld()) beginSmoke(level);
        if (state == null && revision == 0 && !smokeRequested) return;
        if (!ServerPhysics.available()) return;
        if (state == null) {
            state = new State();
            STATES.put(level, state);
        }
        if (smokeRequested && level == level.getServer().overworld() && smokePosition == null) {
            MeshCollisionAsset smokeAsset = MeshCollisionWorldData.get(level).asset(SMOKE_PROFILE);
            if (smokeAsset != null) {
                if (smokeAsset.physicsMode() != MeshCollisionDefinition.PhysicsMode.MESH || smokeAsset.physicsMeshes().isEmpty())
                    throw new IllegalStateException("PBR probe smoke profile did not produce original mesh geometry");
                smokePosition = level.getSharedSpawnPos().offset(8, 2, 8);
                var cubeAsset = MeshCollisionWorldData.get(level).asset(SMOKE_CUBE_PROFILE);
                if (cubeAsset == null || cubeAsset.physicsMode() != MeshCollisionDefinition.PhysicsMode.CUBE)
                    throw new IllegalStateException("Knife smoke profile did not select CUBE mode");
                level.setBlock(smokePosition, BuiltInRegistries.BLOCK.get(ResourceLocation.tryParse("assimploader:showcase_pbr_probe")).defaultBlockState(), 3);
                level.setBlock(smokePosition.offset(4, 0, 0), BuiltInRegistries.BLOCK.get(ResourceLocation.tryParse("assimploader:showcase_pbr_probe")).defaultBlockState(), 3);
                level.setBlock(smokePosition.offset(8, 0, 0), BuiltInRegistries.BLOCK.get(ResourceLocation.tryParse("assimploader:showcase_knife_material")).defaultBlockState(), 3);
                PhyWorks.LOGGER.info("Starting Assimp MESH bridge smoke at {}: {} submeshes, {} fitted player cubes",
                        smokePosition, smokeAsset.physicsMeshes().size(), smokeAsset.playerBoxes().boxes().size());
            } else if (level.getGameTime() - smokeStarted > 200) {
                throw new IllegalStateException("AssimpLoader did not freeze the showcase MESH profile");
            }
        }
        UUID session = MeshCollisionWorldData.get(level).session();
        boolean sessionChanged = state.session == null || !session.equals(state.session);
        boolean changed = revision != state.revision || sessionChanged;
        if (!changed && state.pending.isEmpty()) {
            tickDamage(level,state);
            verifySmoke(level, state);
            return;
        }
        List<MeshCollisionInstanceRegistry.Instance> instances = MeshCollisionInstanceRegistry.snapshot(level).instances();
        PhysicsWorld world = null;
        int removed = 0;
        if (changed) {
            Map<BlockPos, MeshCollisionInstanceRegistry.Instance> current = new HashMap<>();
            for (var instance : instances) current.put(instance.position(), instance);
            var iterator = state.bodies.entrySet().iterator();
            while (iterator.hasNext()) {
                var entry = iterator.next();
                var instance = current.get(entry.getKey());
                if (instance == null || !instance.token().equals(entry.getValue().token()) || sessionChanged) {
                    if (world == null) world = ServerPhysics.world(level);
                    world.removeBody(entry.getValue().body());
                    state.positions.remove(entry.getValue().body());
                    retireDamage(level,state,entry.getKey());
                    state.identities.remove(entry.getKey());
                    iterator.remove();
                    removed++;
                }
            }
            if (sessionChanged) {
                state.shapes.values().forEach(Shapes::close);
                state.shapes.clear();
                state.failed.clear();
            }
            state.pending.clear();
            state.failed.retainAll(instances.stream().map(MeshCollisionInstanceRegistry.Instance::token).collect(java.util.stream.Collectors.toSet()));
            for (var instance : instances)
                if (!state.bodies.containsKey(instance.position()) && !state.failed.contains(instance.token()))
                    state.pending.put(instance.position(), instance);
            state.revision = revision;
            state.session = session;
        }
        if (instances.isEmpty() && state.bodies.isEmpty()) {
            verifySmoke(level, state);
            return;
        }
        if (!state.pending.isEmpty() && world == null) world = ServerPhysics.world(level);
        int attached = 0;
        var pending = state.pending.entrySet().iterator();
        int attempted = 0;
        while (pending.hasNext() && attempted++ < State.MAX_ATTACHMENTS_PER_TICK) {
            var queued = pending.next();
            var instance = queued.getValue();
            pending.remove();
            try {
                MeshCollisionAsset asset = MeshCollisionWorldData.get(level).asset(instance.profile());
                if (asset == null) continue;
                Shapes shapes = state.shapes.computeIfAbsent(instance.profile(), ignored -> convert(asset));
                BlockPos pos = instance.position();
                BodyHandle body = world.addBody(new BodyDefinition(BodyType.STATIC,
                        new Vector3(pos.getX() + .5, pos.getY(), pos.getZ() + .5), Rotation.IDENTITY,
                        shapes.boxes(), shapes.meshes(), SurfaceMaterial.DEFAULT, 1));
                state.bodies.put(pos, new Attached(instance.token(), instance.profile(), body));
                state.positions.put(body,pos);
                state.identities.put(pos,instance.persistentId());
                restoreDamage(level,state,instance,asset,shapes);
                attached++;
                PhyWorks.LOGGER.debug("Attached Assimp collision: dimension={}, pos={}, profile={}, mode={}, shapes={}",
                        level.dimension().location(), pos, instance.profile(), shapes.mode(),
                        shapes.boxes().size() + shapes.meshes().size());
            } catch (RuntimeException | LinkageError failure) {
                state.failed.add(instance.token());
                PhyWorks.LOGGER.error("Skipped Assimp collision instance: dimension={}, pos={}, profile={}; retry on reload of instance",
                        level.dimension().location(), instance.position(), instance.profile(), failure);
            }
        }
        if (changed || attached > 0 || removed > 0) {
            String stats = world == null ? "no active scene" : world.stats().toString();
            PhyWorks.LOGGER.info("Assimp collision sync: dimension={}, instances={}, pending={}, rejected={}, cachedProfiles={}, stats={}",
                    level.dimension().location(), state.bodies.size(), state.pending.size(), state.failed.size(), state.shapes.size(), stats);
        }
        tickDamage(level,state);
        verifySmoke(level, state);
    }

    public static void beginSmoke(ServerLevel level) {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("assimpshowcase"))
            throw new IllegalStateException("AssimpShowcase is required for the MESH bridge smoke test");
        smokeRequested = true;
        smokeStarted = level.getGameTime();
        smokePosition = null;
        smokeRemoving = false;
    }

    private static void verifySmoke(ServerLevel level, State state) {
        if (!smokeRequested || smokePosition == null || level != level.getServer().overworld()) return;
        var scene = ServerPhysics.world(level);
        var asset = MeshCollisionWorldData.get(level).asset(SMOKE_PROFILE);
        if (smokeRemoving) {
            if (state.bodies.isEmpty()) {
                if (scene.stats().bodies() != 0 || scene.stats().shapes() != 0 || scene.stats().nativeErrors() != 0)
                    throw new IllegalStateException("Assimp block removal left native bodies, shapes, or errors");
                PhyWorks.LOGGER.info("PHYWORKS_ASSIMP_BRIDGE_PASS modes=CUBE,MESH submeshes={} triangles={} stats={}",
                        asset.physicsMeshes().size(),
                        asset.physicsMeshes().stream().mapToLong(MeshCollisionPhysicsMesh::triangleCount).sum(), scene.stats());
                smokeRequested = false;
                level.getServer().halt(false);
            }
            return;
        }
        Attached attached = state.bodies.get(smokePosition);
        if (attached != null && state.bodies.containsKey(smokePosition.offset(4, 0, 0))
                && state.bodies.containsKey(smokePosition.offset(8, 0, 0))) {
            var cubeAsset = MeshCollisionWorldData.get(level).asset(SMOKE_CUBE_PROFILE);
            if (asset == null || scene.stats().cookedMeshes() != asset.physicsMeshes().size()
                    || scene.stats().shapes() != asset.physicsMeshes().size() * 2 + cubeAsset.playerBoxes().boxes().size())
                throw new IllegalStateException("Mixed modes did not preserve cube count or share cooked submeshes");
            for (var mesh : asset.physicsMeshes()) {
                float[] vertices = mesh.vertices();
                double minX = Double.POSITIVE_INFINITY, minY = minX, minZ = minX;
                double maxX = Double.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
                for (int i = 0; i < vertices.length; i += 3) {
                    minX = Math.min(minX, vertices[i]); maxX = Math.max(maxX, vertices[i]);
                    minY = Math.min(minY, vertices[i + 1]); maxY = Math.max(maxY, vertices[i + 1]);
                    minZ = Math.min(minZ, vertices[i + 2]); maxZ = Math.max(maxZ, vertices[i + 2]);
                }
                double x = smokePosition.getX() + .5 + (minX + maxX) * .5;
                double z = smokePosition.getZ() + .5 + (minZ + maxZ) * .5;
                RayHit hit = scene.raycast(new Vector3(x, smokePosition.getY() + maxY + 1, z),
                        new Vector3(x, smokePosition.getY() + minY - 1, z)).orElseThrow();
                if (!hit.body().equals(attached.body()) || !hit.materialId().equals(mesh.surface()))
                    throw new IllegalStateException("Original mesh ray did not return its configured surface: " + mesh.node());
                PhyWorks.LOGGER.info("Assimp mesh ray verified: part={}, surface={}", hit.part(), hit.materialId());
            }
            PhyWorks.LOGGER.info("Assimp mixed modes/cache verified: {}", scene.stats());
            level.removeBlock(smokePosition, false);
            level.removeBlock(smokePosition.offset(4, 0, 0), false);
            level.removeBlock(smokePosition.offset(8, 0, 0), false);
            smokeRemoving = true;
            return;
        }
        if (state.failed.stream().anyMatch(token -> MeshCollisionInstanceRegistry.snapshot(level).instances().stream()
                .anyMatch(instance -> instance.position().equals(smokePosition) && instance.token().equals(token))))
            throw new IllegalStateException("Assimp MESH block instance failed to attach to PhysX");
        if (level.getGameTime() - smokeStarted > 400)
            throw new IllegalStateException("Assimp MESH block was not attached within 20 seconds");
    }

    private static Shapes convert(MeshCollisionAsset asset) {
        if (asset.physicsMode() == MeshCollisionDefinition.PhysicsMode.CUBE) {
            List<BoxCollider> boxes = new ArrayList<>();
            for (var box : asset.playerBoxes().boxes()) {
                boxes.add(new BoxCollider("cube_" + boxes.size(),
                        new Vector3((box.minX() + box.maxX()) * .5, (box.minY() + box.maxY()) * .5, (box.minZ() + box.maxZ()) * .5),
                        new Vector3((box.maxX() - box.minX()) * .5, (box.maxY() - box.minY()) * .5, (box.maxZ() - box.minZ()) * .5)));
            }
            float[] bounds=new float[boxes.size()*6];
            for(int i=0;i<boxes.size();i++) {
                var box=asset.playerBoxes().boxes().get(i);
                bounds[i*6]=box.minX();bounds[i*6+1]=box.minY();bounds[i*6+2]=box.minZ();
                bounds[i*6+3]=box.maxX();bounds[i*6+4]=box.maxY();bounds[i*6+5]=box.maxZ();
            }
            return new Shapes(asset.physicsMode(), List.copyOf(boxes), List.of(),Map.of("*",FrozenGeometry.boxes(bounds)),Map.of());
        }
        if (asset.physicsMeshes().isEmpty())
            throw new IllegalStateException("Frozen MESH profile has no source triangles; restart with valid source assets");
        List<TriangleMeshCollider> meshes = new ArrayList<>();
        Map<String,FrozenGeometry> queries=new LinkedHashMap<>();
        Map<String,MeshCollisionPhysicsMesh> sources=new LinkedHashMap<>();
        try { for (var mesh : asset.physicsMeshes()) {
            String name = meshes.size() + ":" + mesh.node() + "/" + mesh.mesh();
            if (name.length() > 256) name = name.substring(0, 256);
            meshes.add(new TriangleMeshCollider(name, PhysicsMaterials.resolve(mesh.surface()), mesh.vertices(), mesh.triangles()));
            queries.put(name,FrozenGeometry.mesh(mesh.vertices(),mesh.triangles()));
            sources.put(name,mesh);
        }}catch(RuntimeException|LinkageError error){queries.values().forEach(FrozenGeometry::close);throw error;}
        return new Shapes(asset.physicsMode(), List.of(), List.copyOf(meshes),Map.copyOf(queries),Map.copyOf(sources));
    }

    public static String source(ServerLevel level, BodyHandle handle) {
        State state = STATES.get(level);
        if (state != null) for (var entry : state.bodies.entrySet()) {
            if (entry.getValue().body().equals(handle))
                return entry.getValue().profile() + "@" + entry.getKey().toShortString();
        }
        return "unmanaged";
    }

    public static boolean attached(ServerLevel level, BlockPos position) {
        State state = STATES.get(level);
        return state != null && state.bodies.containsKey(position);
    }

    public static BlockPos position(ServerLevel level, BodyHandle body) {
        State state = STATES.get(level);
        return state==null?null:state.positions.get(body);
    }

    /** Uses the frozen original submesh or contiguous union of fitted cubes, never a source re-import. */
    public static Exit exit(ServerLevel level, RayHit hit, Vector3 direction, double limit) {
        State state=STATES.get(level);BlockPos pos=position(level,hit.body());
        if(state==null||pos==null)return null;
        Shapes shapes=state.shapes.get(state.bodies.get(pos).profile());
        boolean compound=shapes.mode()==MeshCollisionDefinition.PhysicsMode.CUBE;
        FrozenGeometry query=shapes.queries().get(compound?"*":hit.part());
        if(query==null)return null;
        double inset=.00001;
        Vector3 start=hit.position().add(direction.scale(inset));
        Vector3 local=start.subtract(new Vector3(pos.getX()+.5,pos.getY(),pos.getZ()+.5));
        var damage=state.damage.get(new DamageKey(pos,hit.part()));
        double distance=damage==null?Double.NaN:damage.instance.exit(local,direction,limit);
        if(Double.isNaN(distance))distance=query.exit(local,direction,limit);
        return Double.isFinite(distance)?new Exit(start.add(direction.scale(distance)),distance+inset,compound,true)
                :compound?new Exit(hit.position(),limit,true,false):null;
    }

    public static int instances(ServerLevel level) {
        State state = STATES.get(level);
        return state == null ? 0 : state.bodies.size();
    }

    /** Generic projectile adapter entry. No TaCZ types or entity references are retained in jobs. */
    public static boolean impact(ServerLevel level,RayHit hit,Vector3 exit,ProjectileSpec projectile,ImpactSolver.Result result){
        State state=STATES.get(level);BlockPos pos=position(level,hit.body());
        if(state==null||pos==null||result.response()==ImpactSolver.Response.RICOCHET||!NativeGeometry.available())return false;
        Attached attached=state.bodies.get(pos);Shapes shapes=state.shapes.get(attached.profile());
        var policy=DestructionProfiles.resolve(attached.profile().toString());
        var source=shapes.sources().get(hit.part());
        double deposited=result.incomingEnergyJ()-result.remainingEnergyJ();
        if(!policy.enabled()||source==null||!policy.includes(source.mesh())||deposited<policy.minDepositedEnergyJ())return false;
        if(result.response()!=ImpactSolver.Response.PENETRATE&&policy.support()==null)return false;
        DamageKey key=new DamageKey(pos,hit.part());DamageTarget target=state.damage.get(key);
        if(target==null){
            var asset=MeshCollisionWorldData.get(level).asset(attached.profile());
            target=createDamage(state,key,source,state.identities.get(pos),attached.profile(),asset.fingerprint(),policy.maxRevisions());
            if(target==null)return false;
        }
        long scheduled=Math.max(target.instance.revision(),target.restoreRevision)+target.cuts.size();
        if(target.instance.busy()&&target.instance.revision()>=target.restoreRevision)scheduled++;
        if(target.failed||target.cuts.size()>=policy.maxPendingCuts()||scheduled>=policy.maxRevisions())return false;
        Vector3 origin=new Vector3(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
        double entryRadius=Math.min(policy.maxRadiusM(),Math.max(.001,projectile.diameterM()*.5*policy.entryScale()));
        double exitRadius=Math.min(policy.maxRadiusM(),entryRadius*(1+hit.material().spallFactor()*policy.exitScale()));
        var cut=result.response()==ImpactSolver.Response.PENETRATE?new MeshDamageInstance.Cut(hit.position().subtract(origin),exit.subtract(origin),entryRadius,exitRadius,policy.segments()):null;
        var load=policy.support()==null?null:new SupportFracture.Load(policy.support(),deposited,hit.position().subtract(origin),result.impulseNs());
        target.cuts.add(new QueuedImpact(cut,load));
        return true;
    }

    private static DamageTarget createDamage(State state,DamageKey key,MeshCollisionPhysicsMesh source,UUID identity,
                                              ResourceLocation profile,String fingerprint,int maxRevisions){
        if(state.damage.size()>=128||state.damageBytes+source.byteSize()>64L*1024*1024){
            PhyWorks.LOGGER.warn("Damage instance/source budget exceeded at {}",key.position());return null;
        }
        try {
            SurfaceMesh surface=new SurfaceMesh(source.vertices(),source.triangles(),source.normals(),source.texCoords(),source.colors());
            var target=new DamageTarget(new MeshDamageInstance(fingerprint,surface,maxRevisions),source,identity,profile,fingerprint);
            state.damage.put(key,target);state.damageBytes+=source.byteSize();return target;
        }catch(RuntimeException invalid){PhyWorks.LOGGER.error("Cannot prepare destructible Mesh {} at {}",key.part(),key.position(),invalid);return null;}
    }

    private static void restoreDamage(ServerLevel level,State state,MeshCollisionInstanceRegistry.Instance instance,MeshCollisionAsset asset,Shapes shapes){
        var saved=DamageWorldData.get(level);saved.pruneOtherInstances(instance.position(),instance.persistentId());
        for(var entry:saved.at(instance.position(),instance.persistentId())){
            if(!entry.fingerprint().equals(asset.fingerprint())||!entry.profile().equals(instance.profile().toString())){
                PhyWorks.LOGGER.warn("Quarantined old Mesh damage: position={}, savedSource={}, currentSource={}; source changed at server restart",
                        instance.position(),entry.fingerprint(),asset.fingerprint());continue;
            }
            var source=shapes.sources().get(entry.part());if(source==null)continue;
            var key=new DamageKey(instance.position(),entry.part());
            var target=createDamage(state,key,source,instance.persistentId(),instance.profile(),asset.fingerprint(),4096);
            if(target!=null){target.restore=entry.encoded();target.restoreRevision=entry.revision();target.fragmentPose=entry.fragmentPose();}
        }
    }

    private static void tickDamage(ServerLevel level,State state){
        int commits=0,admitted=0;
        for(var entry:state.damage.entrySet()){
            var key=entry.getKey();var target=entry.getValue();if(target.failed)continue;
            try {
                if(commits<ServerPhysics.performance().damageJobsPerTick()&&target.instance.commitReady(revision->installDamage(level,state,key,target,revision)))commits++;
                if(admitted<ServerPhysics.performance().damageJobsPerTick()&&!target.instance.busy()){
                    if(target.restore!=null){
                        if(target.instance.restore(target.restoreRevision,target.restore,DAMAGE_WORKERS)){target.restore=null;admitted++;}
                    } else if(!target.cuts.isEmpty()&&target.instance.request(target.instance.revision(),target.cuts.peek().cut(),target.cuts.peek().load(),DAMAGE_WORKERS)){
                        target.cuts.remove();admitted++;
                    }
                }
            }catch(RuntimeException|LinkageError failure){
                target.failed=true;target.cuts.clear();
                PhyWorks.LOGGER.error("Mesh damage disabled for position={}, part={}; retained previous revision {}",
                        key.position(),key.part(),target.instance.revision(),failure);
            }
        }
        List<Vector3> centers=new ArrayList<>();
        for(var target:state.damage.values())if(target.fragmentBody!=null)centers.add(ServerPhysics.world(level).state(target.fragmentBody).position());
        FragmentTerrain.update(level,ServerPhysics.world(level),centers);
        DamageReplication.tick(level);
    }

    private static void installDamage(ServerLevel level,State state,DamageKey key,DamageTarget target,MeshDamageInstance.Revision revision){
        Attached attached=state.bodies.get(key.position());
        if(attached==null||!target.persistentId.equals(state.identities.get(key.position())))throw new IllegalStateException("Damage owner unloaded");
        var saved=DamageWorldData.get(level);
        var savedEntry=new DamageWorldData.Entry(key.position(),target.persistentId,target.profile.toString(),target.fingerprint,key.part(),revision.number(),revision.encoded(),target.fragmentPose);
        saved.checkCapacity(savedEntry);
        var snapshot=new DamageReplication.Snapshot(key.position(),target.persistentId,target.profile.toString(),target.fingerprint,key.part(),
                target.source.mesh(),target.source.node(),target.source.sourceMaterial(),revision.number(),revision.encoded());
        long newBytes=revision.surface().byteSize()+revision.topology().byteSize()+revision.encoded().size()+(revision.fragment()==null?0:revision.fragment().byteSize());
        if(state.damageBytes-target.runtimeBytes+newBytes>128L*1024*1024)throw new IllegalStateException("Active damage geometry budget exceeded");
        Shapes original=state.shapes.get(attached.profile());
        List<TriangleMeshCollider> meshes=new ArrayList<>(state.damagedColliders.getOrDefault(key.position(),original.meshes()));
        boolean found=false;
        var topology=revision.topology();
        for(int i=0;i<meshes.size();i++)if(meshes.get(i).part().equals(key.part())){
            meshes.set(i,new TriangleMeshCollider(key.part(),meshes.get(i).material(),topology.vertices(),topology.triangles()));found=true;break;
        }
        if(!found)throw new IllegalStateException("Damage material region disappeared");
        PhysicsWorld world=ServerPhysics.world(level);BlockPos pos=key.position();
        BodyHandle next=world.addBody(new BodyDefinition(BodyType.STATIC,new Vector3(pos.getX()+.5,pos.getY(),pos.getZ()+.5),Rotation.IDENTITY,
                original.boxes(),meshes,SurfaceMaterial.DEFAULT,1));
        BodyHandle fragment=null;
        try{
            if(revision.fragment()!=null&&!target.fragmentInstalled){
                var piece=revision.fragment();Vector3 origin=new Vector3(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
                BodyState pose=target.fragmentPose;
                Vector3 center=pose==null?origin.add(piece.center()):pose.position();
                var material=meshes.stream().filter(m->m.part().equals(key.part())).findFirst().orElseThrow().material();
                float mass=(float)Math.max(.0001,Math.min(1e8,piece.topology().volumeM3()*material.densityKgM3()));
                fragment=world.addBody(new BodyDefinition(BodyType.DYNAMIC,center,pose==null?Rotation.IDENTITY:pose.rotation(),List.of(),List.of(),
                        List.of(new ConvexMeshCollider(key.part(),material,SupportFracture.convexPoints(piece))),material.contact(),mass));
                if(pose==null)world.impulseAt(fragment,origin.add(piece.contact()),piece.impulse());
                else world.velocity(fragment,pose.velocity(),pose.angularVelocity(),pose.sleeping());
            }
            world.removeBody(attached.body());
        }catch(RuntimeException|LinkageError failure){if(fragment!=null)world.removeBody(fragment);world.removeBody(next);throw failure;}
        if(fragment!=null){target.fragmentBody=fragment;target.fragmentInstalled=true;target.fragmentPose=world.state(fragment);
            savedEntry=new DamageWorldData.Entry(pos,target.persistentId,target.profile.toString(),target.fingerprint,key.part(),revision.number(),revision.encoded(),target.fragmentPose);
            PhyWorks.LOGGER.info("Detached Mesh support: position={}, part={}, revision={}, volumeM3={}, center={}, impulseNs={}",pos,key.part(),revision.number(),revision.fragment().topology().volumeM3(),target.fragmentPose.position(),revision.fragment().impulse());
        }
        state.positions.remove(attached.body());state.positions.put(next,pos);
        state.bodies.put(pos,new Attached(attached.token(),attached.profile(),next));state.damagedColliders.put(pos,List.copyOf(meshes));
        saved.put(savedEntry);
        state.damageBytes+=newBytes-target.runtimeBytes;target.runtimeBytes=newBytes;
        DamageReplication.publish(level,snapshot);
        PhyWorks.LOGGER.info("Committed Mesh damage: dimension={}, position={}, part={}, revision={}, triangles={}, compressedBytes={}",
                level.dimension().location(),pos,key.part(),revision.number(),topology.triangleCount(),revision.encoded().size());
    }

    private static void retireDamage(ServerLevel level,State state,BlockPos position){
        var iterator=state.damage.entrySet().iterator();UUID identity=state.identities.get(position);
        while(iterator.hasNext()){var entry=iterator.next();if(entry.getKey().position().equals(position)){
            var target=entry.getValue();if(target.fragmentBody!=null){var world=ServerPhysics.world(level);
                DamageWorldData.get(level).pose(position,target.persistentId,entry.getKey().part(),world.state(target.fragmentBody));world.removeBody(target.fragmentBody);}
            target.instance.close();state.damageBytes-=target.source.byteSize()+target.runtimeBytes;iterator.remove();
        }}
        state.damagedColliders.remove(position);
        if(identity!=null){
            DamageReplication.remove(level,position,identity);
            // An unloaded chunk retains damage; an actually removed/replaced owner does not.
            if(level.hasChunkAt(position)&&(!(level.getBlockEntity(position) instanceof ModelInstanceIdentity owner)||!identity.equals(owner.modelInstanceId())))
                DamageWorldData.get(level).remove(position,identity);
        }
    }

    public static long damageRevision(ServerLevel level,BlockPos pos,String part){
        var state=STATES.get(level);if(state==null)return 0;var target=state.damage.get(new DamageKey(pos,part));return target==null?0:target.instance.revision();
    }
    public static BodyState fragmentState(ServerLevel level,BlockPos pos,String part){
        var state=STATES.get(level);if(state==null)return null;var target=state.damage.get(new DamageKey(pos,part));return target==null?null:target.fragmentPose;
    }
    public static void afterStep(ServerLevel level,PhysicsWorld world){
        var state=STATES.get(level);if(state==null)return;int sent=0;
        for(var entry:state.damage.entrySet()){
            var target=entry.getValue();if(!target.fragmentInstalled)continue;
            if(target.fragmentBody!=null){
                var pose=world.state(target.fragmentBody);Vector3 origin=new Vector3(entry.getKey().position().getX()+.5,entry.getKey().position().getY(),entry.getKey().position().getZ()+.5);
                BlockPos at=BlockPos.containing(pose.position().x(),pose.position().y(),pose.position().z());
                if(pose.position().subtract(origin).length()>64||!level.hasChunkAt(at)){
                    world.removeBody(target.fragmentBody);target.fragmentBody=null;
                    var prior=target.fragmentPose;target.fragmentPose=new BodyState(prior.position(),prior.rotation(),Vector3.ZERO,true,Vector3.ZERO);
                }else target.fragmentPose=pose;
            }
            if(target.fragmentPose==null)continue;
            if(level.getGameTime()%20==0)DamageWorldData.get(level).pose(entry.getKey().position(),target.persistentId,entry.getKey().part(),target.fragmentPose);
            int period=target.fragmentPose.sleeping()?20:ServerPhysics.performance().posePeriodTicks();
            if(level.getGameTime()%period!=Math.floorMod(entry.getKey().hashCode(),period))continue;
            var packet=new FragmentPosePacket(level.dimension().location(),entry.getKey().position(),target.persistentId,entry.getKey().part(),target.instance.revision(),level.getGameTime(),target.fragmentPose);
            for(var player:level.getChunkSource().chunkMap.getPlayers(new net.minecraft.world.level.ChunkPos(entry.getKey().position()),false)){
                if(sent++>=128)break;PhysicsNetworking.sendPose(player,packet);
            }
        }
    }

    public static String status(ServerLevel level) {
        State state = STATES.get(level);
        return state == null ? "Assimp collision: no loaded profile instances"
                : "Assimp collision: attached=" + state.bodies.size() + ", pending=" + state.pending.size()
                + ", rejected=" + state.failed.size() + ", profiles=" + state.shapes.size()+", damagedRegions="+state.damage.size();
    }

    /** Scene teardown owns native handles; discard bridge metadata before closing that scene. */
    public static void unload(ServerLevel level) {
        State state=STATES.remove(level);if(state!=null){
            var world=ServerPhysics.existingWorld(level);
            for(var entry:state.damage.entrySet()){
                var target=entry.getValue();if(target.fragmentBody!=null&&world!=null)DamageWorldData.get(level).pose(entry.getKey().position(),target.persistentId,entry.getKey().part(),world.state(target.fragmentBody));
                target.instance.close();
            }
            if(world!=null)FragmentTerrain.unload(level,world);
            state.shapes.values().forEach(Shapes::close);
        }
        DamageReplication.unload(level);
    }
    public static void stop() { for(var level:STATES.keySet().toArray(ServerLevel[]::new))unload(level);smokeRequested = false; smokePosition = null; smokeRemoving = false; }

    private static final class State {
        private static final int MAX_ATTACHMENTS_PER_TICK = 2;
        private long revision = -1;
        private UUID session;
        private final Map<BlockPos, Attached> bodies = new HashMap<>();
        private final Map<BodyHandle,BlockPos> positions = new HashMap<>();
        private final Map<ResourceLocation, Shapes> shapes = new HashMap<>();
        private final Set<UUID> failed = new HashSet<>();
        private final Map<BlockPos, MeshCollisionInstanceRegistry.Instance> pending = new LinkedHashMap<>();
        private final Map<BlockPos,UUID> identities=new HashMap<>();
        private final Map<DamageKey,DamageTarget> damage=new LinkedHashMap<>();
        private final Map<BlockPos,List<TriangleMeshCollider>> damagedColliders=new HashMap<>();
        private long damageBytes;
    }

    private AssimpCollisionBridge() { }
}
