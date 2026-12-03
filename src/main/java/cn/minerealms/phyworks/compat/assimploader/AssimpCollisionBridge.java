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
    private record ImpactVisual(Vector3 entry,Vector3 exit,Vector3 direction,PhysicsMaterial material,ProjectileSpec projectile,
                                ImpactSolver.Result result,LocalImpactModel.Plan plan){}
    private record QueuedImpact(MeshDamageInstance.Cut cut,SupportFracture.Load load,FractureLoad fracture,int fragmentId,ImpactVisual visual){
        QueuedImpact(MeshDamageInstance.Cut cut,SupportFracture.Load load,FractureLoad fracture,int fragmentId){this(cut,load,fracture,fragmentId,null);}
    }
    private record PieceOwner(DamageKey key,int id){}
    private static final class Piece {
        final SupportFracture.Fragment fragment;final FrozenGeometry query;final double radius;final long createdTick;BodyHandle body;BodyState pose;
        Piece(SupportFracture.Fragment fragment,FrozenGeometry query,BodyHandle body,BodyState pose,long createdTick){this.fragment=fragment;this.query=query;this.body=body;this.pose=pose;this.createdTick=createdTick;
            double r=0;float[] v=fragment.topology().vertices();for(int i=0;i<v.length;i+=3)r=Math.max(r,new Vector3(v[i],v[i+1],v[i+2]).subtract(fragment.center()).length());radius=r+.001;}
    }
    private static final class DamageTarget {
        final MeshDamageInstance instance;final MeshCollisionPhysicsMesh source;final UUID persistentId;
        final ResourceLocation profile;final String fingerprint;final ArrayDeque<QueuedImpact> cuts=new ArrayDeque<>();
        DamageMeshCodec.Encoded restore;long restoreRevision;long runtimeBytes;boolean failed;
        final Map<Integer,Piece> fragments=new LinkedHashMap<>();
        Map<Integer,BodyState> restorePoses=Map.of();
        int failures;long retryAfter;
        final Map<Integer,Long> lastContact=new HashMap<>();
        ImpactVisual inFlightVisual;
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
                    if(entry.getValue().body()!=null)world.removeBody(entry.getValue().body());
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
            if (handle.equals(entry.getValue().body()))
                return entry.getValue().profile() + "@" + entry.getKey().toShortString();
        }
        if(state!=null&&state.pieces.containsKey(handle)){var piece=state.pieces.get(handle);return piece.key().part()+"#"+piece.id()+"@"+piece.key().position().toShortString();}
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
    /** Contact hulls are for dynamics. Bullet queries use the exact perforated moving surface. */
    public static Optional<RayHit> raycast(ServerLevel level,Vector3 start,Vector3 end){
        var world=ServerPhysics.world(level);var state=STATES.get(level);
        if(state==null||state.pieces.isEmpty())return world.raycast(start,end);
        Optional<RayHit> closest=world.raycast(start,end,1);Vector3 delta=end.subtract(start);double length=delta.length();
        if(length<1e-8)return closest;Vector3 direction=delta.scale(1/length);double best=closest.isPresent()?closest.get().distance():length;
        for(var target:state.damage.values())for(var piece:target.fragments.values()){
            if(piece.body==null)continue;
            Vector3 center=piece.pose.position(),relative=center.subtract(start);double projected=dot(relative,direction);
            double perpendicular2=dot(relative,relative)-projected*projected,radius2=piece.radius*piece.radius;
            if(perpendicular2>radius2)continue;double reach=Math.sqrt(Math.max(0,radius2-perpendicular2));
            double near=Math.max(0,projected-reach-.001),far=Math.min(best,projected+reach+.001);if(near>=far)continue;
            Vector3 localDirection=BodyTransforms.inverseRotate(piece.pose.rotation(),direction);
            for(double offset=near;offset<far;){
                double segment=Math.min(64,far-offset);
                Vector3 localStart=BodyTransforms.localPoint(piece.pose,piece.fragment.center(),start.add(direction.scale(offset)));
                var contact=piece.query.raycast(localStart,localDirection,segment);
                if(contact.isPresent()){
                    var hit=contact.get();double distance=offset+hit.distance();
                    if(distance<best||closest.isEmpty()&&distance<=best){
                        best=distance;closest=Optional.of(new RayHit(piece.body,state.pieces.get(piece.body).key().part(),PhysicsMaterials.resolve(target.source.surface()),
                                start.add(direction.scale(distance)),BodyTransforms.rotate(piece.pose.rotation(),hit.normal()),distance));
                    }
                    break;
                }
                offset+=segment;
            }
        }
        return closest;
    }
    private static double dot(Vector3 a,Vector3 b){return a.x()*b.x()+a.y()*b.y()+a.z()*b.z();}

    /** Uses the frozen original submesh or contiguous union of fitted cubes, never a source re-import. */
    public static Exit exit(ServerLevel level, RayHit hit, Vector3 direction, double limit) {
        State state=STATES.get(level);BlockPos pos=position(level,hit.body());
        if(state==null||pos==null)return null;
        PieceOwner owner=state.pieces.get(hit.body());
        if(owner!=null){
            Piece piece=state.damage.get(owner.key()).fragments.get(owner.id());if(piece==null)return null;
            BodyState pose=ServerPhysics.world(level).state(hit.body());
            Vector3 local=BodyTransforms.localPoint(pose,piece.fragment.center(),hit.position().add(direction.scale(.00001)));
            double distance=piece.query.exit(local,BodyTransforms.inverseRotate(pose.rotation(),direction),limit);
            return Double.isFinite(distance)?new Exit(hit.position().add(direction.scale(distance+.00001)),distance+.00001,false,true):new Exit(hit.position(),limit,false,false);
        }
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
        return impact(level,hit,exit,projectile,result,null);
    }
    public static boolean impact(ServerLevel level,RayHit hit,Vector3 exit,ProjectileSpec projectile,ImpactSolver.Result result,LocalImpactModel.Plan localPlan){
        State state=STATES.get(level);BlockPos pos=position(level,hit.body());
        if(state==null||pos==null||result.response()==ImpactSolver.Response.RICOCHET||!NativeGeometry.available())return false;
        Attached attached=state.bodies.get(pos);Shapes shapes=state.shapes.get(attached.profile());
        var policy=DestructionProfiles.resolve(attached.profile().toString());
        var source=shapes.sources().get(hit.part());
        double deposited=result.incomingEnergyJ()-result.remainingEnergyJ();
        if(!policy.enabled()||source==null||!policy.includes(source.mesh())||deposited<policy.minDepositedEnergyJ())return false;
        if(localPlan==null&&result.response()!=ImpactSolver.Response.PENETRATE&&policy.support()==null&&policy.fracture()==null)return false;
        DamageKey key=new DamageKey(pos,hit.part());DamageTarget target=state.damage.get(key);
        PieceOwner owner=state.pieces.get(hit.body());int fragmentId=owner==null?0:owner.id();
        if(owner!=null){key=owner.key();target=state.damage.get(key);if(target==null)return false;}
        if(target==null){
            var asset=MeshCollisionWorldData.get(level).asset(attached.profile());
            target=createDamage(state,key,source,state.identities.get(pos),attached.profile(),asset.fingerprint(),policy.maxRevisions());
            if(target==null)return false;
        }
        long scheduled=Math.max(target.instance.revision(),target.restoreRevision)+target.cuts.size();
        if(target.instance.busy()&&target.instance.revision()>=target.restoreRevision)scheduled++;
        if(target.failed||level.getGameTime()<target.retryAfter||target.cuts.size()>=policy.maxPendingCuts()||scheduled>=policy.maxRevisions())return false;
        Vector3 origin=new Vector3(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
        double entryRadius=Math.min(policy.maxRadiusM(),Math.max(.001,projectile.diameterM()*.5*policy.entryScale()));
        double exitRadius=Math.min(policy.maxRadiusM(),entryRadius*(1+hit.material().spallFactor()*policy.exitScale()));
        double spallDepth=0;boolean through=result.response()==ImpactSolver.Response.PENETRATE;
        if(localPlan!=null){
            entryRadius=Math.min(policy.maxRadiusM(),Math.max(1e-6,localPlan.entryRadiusM()));
            exitRadius=Math.min(policy.maxRadiusM(),Math.max(1e-6,localPlan.exitRadiusM()));
            through=through&&localPlan.penetrationDepthM()+1e-8>=exit.subtract(hit.position()).length();
            if(!through){
                Vector3 incoming=hit.normal().scale(-1);
                if(exit.subtract(hit.position()).length()>1e-8)incoming=exit.subtract(hit.position()).scale(1/exit.subtract(hit.position()).length());
                exit=hit.position().add(incoming.scale(Math.max(1e-5,localPlan.penetrationDepthM())));exitRadius=1e-6;
            }else if(ServerPhysics.performance()==PerformanceMode.ULTRA)spallDepth=Math.min(localPlan.spallDepthM(),exit.subtract(hit.position()).length());
            else exitRadius=entryRadius;
        }
        Vector3 contact=hit.position().subtract(origin),localExit=exit.subtract(origin),impulse=result.impulseNs();
        Vector3 direction=exit.subtract(hit.position());if(direction.length()<1e-8)direction=hit.normal().scale(-1);else direction=direction.scale(1/direction.length());
        if(fragmentId>0){
            var piece=target.fragments.get(fragmentId);if(piece==null||piece.body==null)return false;
            var pose=ServerPhysics.world(level).state(piece.body);
            contact=BodyTransforms.localPoint(pose,piece.fragment.center(),hit.position());localExit=BodyTransforms.localPoint(pose,piece.fragment.center(),exit);
            direction=BodyTransforms.inverseRotate(pose.rotation(),direction);
            // TaCZ already applied momentum to this existing dynamic body. Children inherit that motion.
            impulse=Vector3.ZERO;
        }
        var cut=through||localPlan!=null&&localPlan.penetrationDepthM()>=1e-5?
                new MeshDamageInstance.Cut(contact,localExit,entryRadius,exitRadius,policy.segments(),spallDepth,
                        localPlan==null||ServerPhysics.performance()!=PerformanceMode.ULTRA?0:Math.min(.05,localPlan.rimHeightM()),through):null;
        double structural=localPlan==null?deposited:localPlan.structuralEnergyJ();
        boolean loose=policy.fracture()!=null&&!policy.fracture().anchored()&&fragmentId==0;
        if(localPlan!=null&&loose)structural=Math.max(structural,Math.max(0,deposited-localPlan.geometryWorkJ()-localPlan.cohesiveWorkJ()-localPlan.ejectaEnergyJ()-localPlan.heatEnergyJ()));
        var load=policy.fracture()!=null||policy.support()==null||fragmentId>0||structural<=0?null:new SupportFracture.Load(policy.support(),structural,contact,impulse);
        var fracture=policy.fracture()==null||structural<=0&&!loose||fragmentId>0&&ServerPhysics.performance()!=PerformanceMode.ULTRA?null:
                new FractureLoad(policy.fracture(),structural,hit.material().densityKgM3(),contact,direction,impulse,
                        target.persistentId.getLeastSignificantBits()^scheduled,ServerPhysics.performance()==PerformanceMode.ULTRA?16:4,localPlan==null||localPlan.localFailure());
        if(cut==null&&load==null&&fracture==null)return false;
        var visual=localPlan==null||!cn.minerealms.phyworks.minecraft.BallisticsData.settings().particles()?null:
                new ImpactVisual(hit.position(),exit,exit.subtract(hit.position()).scale(1/Math.max(1e-12,exit.subtract(hit.position()).length())),hit.material(),projectile,result,localPlan);
        target.cuts.add(new QueuedImpact(cut,load,fracture,fragmentId,visual));
        PhyWorks.LOGGER.debug("Queued physical impact: pos={}, part={}, component={}, depositedJ={}, impulseNs={}, fracture={}",pos,key.part(),fragmentId,deposited,impulse,fracture!=null);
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

    /** Authoritative structural load for contacts, blasts and other adapters; direction and impulse are world-space. */
    public static boolean applyLoad(ServerLevel level,RayHit hit,double energyJ,Vector3 direction,Vector3 impulse,boolean impulseAlreadyApplied){
        if(!Double.isFinite(energyJ)||energyJ<=0||energyJ>1e9||direction.length()<1e-8)throw new IllegalArgumentException("Invalid structural load");
        var state=STATES.get(level);var pos=position(level,hit.body());if(state==null||pos==null||!NativeGeometry.available())return false;
        var attached=state.bodies.get(pos);var policy=DestructionProfiles.resolve(attached.profile().toString());
        var source=state.shapes.get(attached.profile()).sources().get(hit.part());
        if(!policy.enabled()||policy.fracture()==null||source==null||!policy.includes(source.mesh()))return false;
        PieceOwner owner=state.pieces.get(hit.body());int component=owner==null?0:owner.id();
        if(component>0&&!impulseAlreadyApplied)ServerPhysics.world(level).impulseAt(hit.body(),hit.position(),impulse);
        if(energyJ<policy.minDepositedEnergyJ()||component>0&&ServerPhysics.performance()!=PerformanceMode.ULTRA)return false;
        var key=owner==null?new DamageKey(pos,hit.part()):owner.key();var target=state.damage.get(key);
        if(target==null){var asset=MeshCollisionWorldData.get(level).asset(attached.profile());
            target=createDamage(state,key,source,state.identities.get(pos),attached.profile(),asset.fingerprint(),policy.maxRevisions());if(target==null)return false;}
        long scheduled=Math.max(target.instance.revision(),target.restoreRevision)+target.cuts.size()+(target.instance.busy()?1:0);
        if(target.failed||level.getGameTime()<target.retryAfter||target.cuts.size()>=policy.maxPendingCuts()||scheduled>=policy.maxRevisions())return false;
        Vector3 contact=hit.position().subtract(new Vector3(pos.getX()+.5,pos.getY(),pos.getZ()+.5));direction=direction.scale(1/direction.length());
        if(component>0){var piece=target.fragments.get(component);if(piece==null||piece.body==null)return false;
            if(piece.fragment.generation()>=policy.fracture().maxGeneration()||energyJ<policy.fracture().activationEnergyJ())return false;
            var pose=ServerPhysics.world(level).state(piece.body);contact=BodyTransforms.localPoint(pose,piece.fragment.center(),hit.position());
            direction=BodyTransforms.inverseRotate(pose.rotation(),direction);impulse=Vector3.ZERO;
        }
        var load=new FractureLoad(policy.fracture(),energyJ,hit.material().densityKgM3(),contact,direction,impulse,
                target.persistentId.getLeastSignificantBits()^scheduled,ServerPhysics.performance()==PerformanceMode.ULTRA?16:4);
        target.cuts.add(new QueuedImpact(null,null,load,component));return true;
    }

    public static boolean managesBlast(ServerLevel level,BlockPos position){
        var state=STATES.get(level);var owner=state==null?null:state.bodies.get(position);if(owner==null)return false;
        var policy=DestructionProfiles.resolve(owner.profile().toString());return NativeGeometry.available()&&policy.enabled()&&policy.fracture()!=null&&policy.loads().blastCoupling()>0;
    }
    private record BlastCandidate(BodyHandle body,String part,PhysicsMaterial material,Vector3 center,double area,double minimumMass,double coupling){}
    private record BlastLoad(RayHit hit,Vector3 direction,double weight,double minimumMass){}
    /** Vanilla/TaCZ explosion bridge. Radius supplies a configurable game-work scale, not TNT chemistry. */
    public static void blast(ServerLevel level,Vector3 center,double radius){
        var state=STATES.get(level);if(state==null||!Double.isFinite(radius)||radius<=0)return;
        radius=Math.min(32,radius);double reach=radius*2,nominalEnergy=1000*radius*radius*radius;
        List<BlastCandidate> candidates=new ArrayList<>();
        for(var entry:state.bodies.entrySet()){
            var pos=entry.getKey();if(!managesBlast(level,pos))continue;var owner=entry.getValue();
            var policy=DestructionProfiles.resolve(owner.profile().toString());var origin=new Vector3(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
            for(var source:state.shapes.get(owner.profile()).sources().entrySet()){
                if(!policy.includes(source.getValue().mesh()))continue;
                var material=PhysicsMaterials.resolve(source.getValue().surface());
                if(owner.body()!=null){
                    var target=state.damage.get(new DamageKey(pos,source.getKey()));var snapshot=target==null?null:target.instance.snapshot();
                    float[] vertices=snapshot==null?source.getValue().vertices():snapshot.topology().vertices();if(vertices.length==0)continue;
                    double[] bounds={Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY};
                    for(int i=0;i<vertices.length;i+=3)for(int a=0;a<3;a++){bounds[a]=Math.min(bounds[a],vertices[i+a]);bounds[a+3]=Math.max(bounds[a+3],vertices[i+a]);}
                    var point=origin.add(new Vector3((bounds[0]+bounds[3])*.5,(bounds[1]+bounds[4])*.5,(bounds[2]+bounds[5])*.5));
                    Vector3 delta=point.subtract(center);double length=delta.length();if(length>reach+2)continue;
                    var dir=length<1e-8?new Vector3(0,1,0):delta.scale(1/length);
                    double x=bounds[3]-bounds[0],y=bounds[4]-bounds[1],z=bounds[5]-bounds[2];
                    double area=Math.abs(dir.x())*y*z+Math.abs(dir.y())*x*z+Math.abs(dir.z())*x*y;
                    candidates.add(new BlastCandidate(owner.body(),source.getKey(),material,point,area,policy.fracture().minVolumeM3()*material.densityKgM3(),policy.loads().blastCoupling()));
                }
                var target=state.damage.get(new DamageKey(pos,source.getKey()));if(target!=null)for(var piece:target.fragments.values())if(piece.body!=null)
                    candidates.add(new BlastCandidate(piece.body,source.getKey(),material,piece.pose.position(),Math.PI*piece.radius*piece.radius,
                            piece.fragment.topology().volumeM3()*material.densityKgM3(),policy.loads().blastCoupling()));
            }
        }
        candidates.sort(Comparator.comparingDouble(c->c.center().subtract(center).length()));List<BlastLoad> loads=new ArrayList<>();double totalWeight=0;
        for(var candidate:candidates){
            if(loads.size()>=128)break;var delta=candidate.center().subtract(center);double distance=delta.length();if(distance>reach)continue;
            var direction=distance<1e-8?new Vector3(0,1,0):delta.scale(1/distance);
            var actual=raycast(level,center,candidate.center().add(direction.scale(.001)));
            if(actual.isEmpty()||!actual.get().body().equals(candidate.body())||!actual.get().part().equals(candidate.part()))continue;
            var hit=actual.get();
            var from=new net.minecraft.world.phys.Vec3(center.x(),center.y(),center.z());var to=new net.minecraft.world.phys.Vec3(hit.position().x(),hit.position().y(),hit.position().z());
            var block=level.clip(new net.minecraft.world.level.ClipContext(from,to,net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,
                    //? if forge {
                    (net.minecraft.world.entity.Entity)null
                    //?}
                    //? if neoforge {
                    /*net.minecraft.world.phys.shapes.CollisionContext.empty()*///?}
            ){
                @Override public net.minecraft.world.phys.shapes.VoxelShape getBlockShape(net.minecraft.world.level.block.state.BlockState blockState,net.minecraft.world.level.BlockGetter getter,BlockPos pos){
                    return attached(level,pos)?net.minecraft.world.phys.shapes.Shapes.empty():super.getBlockShape(blockState,getter,pos);
                }
            });
            if(block.getType()!=net.minecraft.world.phys.HitResult.Type.MISS&&block.getLocation().distanceToSqr(from)+1e-6<to.distanceToSqr(from))continue;
            double weight=RadialBlast.fraction(candidate.area(),distance,reach,candidate.coupling());if(weight<=0)continue;
            loads.add(new BlastLoad(hit,direction,weight,candidate.minimumMass()));totalWeight+=weight;
        }
        int queued=0;for(var load:loads){
            double energy=nominalEnergy*load.weight()/Math.max(1,totalWeight);
            Vector3 impulse=load.direction().scale(RadialBlast.impulse(energy*.25,Math.max(1e-9,load.minimumMass())));
            if(energy>=.001&&applyLoad(level,load.hit(),energy*.75,load.direction(),impulse,false))queued++;
        }
        PhyWorks.LOGGER.debug("Explosion physics: center={}, radius={}, visibleRegions={}, queuedLoads={}",center,radius,loads.size(),queued);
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
            if(target!=null){target.restore=entry.encoded();target.restoreRevision=entry.revision();target.restorePoses=entry.fragmentPoses();}
        }
    }

    private static void tickDamage(ServerLevel level,State state){
        int commits=0,admitted=0;
        for(var entry:state.damage.entrySet()){
            var key=entry.getKey();var target=entry.getValue();if(target.failed||level.getGameTime()<target.retryAfter)continue;
            try {
                if(commits<ServerPhysics.performance().damageJobsPerTick()&&target.instance.commitReady(revision->installDamage(level,state,key,target,revision))){
                    commits++;
                    var visual=target.inFlightVisual;target.inFlightVisual=null;
                    if(visual!=null){
                        var clipped=ImpactPlans.clipped(visual.plan(),target.instance.snapshot().removedVolumeM3(),visual.material().densityKgM3());
                        if(!cn.minerealms.phyworks.minecraft.UltraImpactEffects.emit(level,visual.entry(),visual.exit(),visual.direction(),visual.material(),visual.projectile(),visual.result(),clipped))
                            cn.minerealms.phyworks.minecraft.ImpactEffects.emit(level,visual.entry(),visual.direction().scale(-1),visual.material(),visual.result());
                    }
                }
                if(admitted<ServerPhysics.performance().damageJobsPerTick()&&!target.instance.busy()){
                    if(target.restore!=null){
                        if(target.instance.restore(target.restoreRevision,target.restore,DAMAGE_WORKERS)){target.restore=null;admitted++;}
                    } else {
                        // A previous queued hit may have replaced its target component during fracture.
                        while(!target.cuts.isEmpty()){
                            var queued=target.cuts.peek();int id=queued.fragmentId();var current=target.instance.snapshot();
                            if(id==0&&current!=null&&current.surface().isEmpty()&&queued.cut()!=null){
                                var cut=queued.cut();var direction=cut.exit().subtract(cut.entry());double length=direction.length();direction=direction.scale(1/length);
                                Piece selected=null;int selectedId=0;double nearest=Double.POSITIVE_INFINITY;
                                for(var component:target.fragments.entrySet()){
                                    var hit=component.getValue().query.raycast(cut.entry().subtract(direction.scale(.0001)),direction,Math.min(64,length+.0002));
                                    if(hit.isPresent()&&hit.get().distance()<nearest){selected=component.getValue();selectedId=component.getKey();nearest=hit.get().distance();}
                                }
                                if(selected!=null){
                                    var fracture=queued.fracture();
                                    if(fracture!=null){
                                        double spent=0;
                                        if(selected.body!=null&&fracture.impulse().length()>0){
                                            var world=ServerPhysics.world(level);var pose=world.state(selected.body);
                                            spent=world.impulseAtLimited(selected.body,BodyTransforms.worldPoint(pose,selected.fragment.center(),fracture.contact()),
                                                    BodyTransforms.rotate(pose.rotation(),fracture.impulse()),fracture.depositedJ());
                                        }
                                        fracture=new FractureLoad(fracture.settings(),Math.max(0,fracture.depositedJ()-spent),fracture.densityKgM3(),fracture.contact(),
                                                fracture.direction(),Vector3.ZERO,fracture.seed(),fracture.pieceBudget(),fracture.failureAllowed()&&ServerPhysics.performance()==PerformanceMode.ULTRA);
                                    }
                                    target.cuts.remove();target.cuts.addFirst(new QueuedImpact(cut,null,fracture,selectedId,queued.visual()));continue;
                                }
                            }
                            if(id==0&&(current==null||!current.surface().isEmpty())||id>0&&target.fragments.containsKey(id))break;
                            target.cuts.remove();
                        }
                        if(!target.cuts.isEmpty()&&target.instance.request(target.instance.revision(),target.cuts.peek().cut(),target.cuts.peek().load(),target.cuts.peek().fracture(),target.cuts.peek().fragmentId(),DAMAGE_WORKERS)){
                            target.inFlightVisual=target.cuts.remove().visual();admitted++;
                        }
                    }
                }
            }catch(RuntimeException|LinkageError failure){
                target.cuts.clear();target.inFlightVisual=null;target.failures++;target.retryAfter=level.getGameTime()+Math.min(200,20L*target.failures);
                if(target.restore!=null)target.failed=true;
                PhyWorks.LOGGER.error("Mesh impact rolled back: position={}, part={}, retainedRevision={}, retryAfterTick={}",
                        key.position(),key.part(),target.instance.revision(),target.retryAfter,failure);
            }
        }
        List<Vector3> centers=new ArrayList<>();
        for(var target:state.damage.values())for(var piece:target.fragments.values())if(piece.body!=null)centers.add(ServerPhysics.world(level).state(piece.body).position());
        FragmentTerrain.update(level,ServerPhysics.world(level),centers);
        DamageReplication.tick(level);
    }

    private static void installDamage(ServerLevel level,State state,DamageKey key,DamageTarget target,MeshDamageInstance.Revision revision){
        Attached attached=state.bodies.get(key.position());
        if(attached==null||!target.persistentId.equals(state.identities.get(key.position())))throw new IllegalStateException("Damage owner unloaded");
        var saved=DamageWorldData.get(level);
        var savedEntry=new DamageWorldData.Entry(key.position(),target.persistentId,target.profile.toString(),target.fingerprint,key.part(),revision.number(),revision.encoded(),Map.<Integer,BodyState>of());
        saved.checkCapacity(savedEntry);
        var snapshot=new DamageReplication.Snapshot(key.position(),target.persistentId,target.profile.toString(),target.fingerprint,key.part(),
                target.source.mesh(),target.source.node(),target.source.sourceMaterial(),revision.number(),revision.encoded());
        long newBytes=revision.surface().byteSize()+revision.topology().byteSize()+revision.encoded().size()+revision.fragments().stream().mapToLong(SupportFracture.Fragment::byteSize).sum();
        if(state.damageBytes-target.runtimeBytes+newBytes>128L*1024*1024)throw new IllegalStateException("Active damage geometry budget exceeded");
        Shapes original=state.shapes.get(attached.profile());
        List<TriangleMeshCollider> meshes=new ArrayList<>(state.damagedColliders.getOrDefault(key.position(),original.meshes()));
        var topology=revision.topology();
        var material=PhysicsMaterials.resolve(target.source.surface());
        meshes.removeIf(mesh->mesh.part().equals(key.part()));
        if(topology.triangleCount()>0)meshes.add(new TriangleMeshCollider(key.part(),material,topology.vertices(),topology.triangles()));
        PhysicsWorld world=ServerPhysics.world(level);BlockPos pos=key.position();
        Vector3 origin=new Vector3(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
        BodyHandle next=meshes.isEmpty()&&original.boxes().isEmpty()?null:world.addBody(new BodyDefinition(BodyType.STATIC,origin,Rotation.IDENTITY,
                original.boxes(),meshes,SurfaceMaterial.DEFAULT,1));
        Map<Integer,Piece> nextPieces=new LinkedHashMap<>();List<Piece> created=new ArrayList<>();
        try{
            for(var fragment:revision.fragments()){
                Piece prior=target.fragments.get(fragment.id());
                if(prior!=null&&prior.fragment==fragment){nextPieces.put(fragment.id(),prior);continue;}
                Piece parent=prior!=null?prior:target.fragments.get(fragment.parentId());
                BodyState pose=target.restorePoses.get(fragment.id());
                boolean restored=pose!=null;
                if(pose==null&&parent!=null){
                    BodyState parentPose=parent.body==null?parent.pose:world.state(parent.body);
                    pose=BodyTransforms.child(parentPose,parent.fragment.center(),fragment.center());
                }
                if(pose==null)pose=new BodyState(origin.add(fragment.center()),Rotation.IDENTITY,Vector3.ZERO,false);
                float mass=(float)Math.max(.0001,Math.min(1e8,fragment.topology().volumeM3()*material.densityKgM3()));
                var query=FrozenGeometry.mesh(fragment.topology().vertices(),fragment.topology().triangles());BodyHandle body=null;
                try{
                    body=world.addBody(new BodyDefinition(BodyType.DYNAMIC,pose.position(),pose.rotation(),List.of(),List.of(),
                            List.of(new ConvexMeshCollider(key.part(),material,SupportFracture.convexPoints(fragment))),material.contact(),mass));
                    world.queryLayer(body,2);
                    world.velocity(body,pose.velocity(),pose.angularVelocity(),pose.sleeping());
                    if(!restored&&fragment.impulse().length()>0){
                        double budget=FractureEngine.impulseEnergy(fragment.topology(),material.densityKgM3(),fragment.impulse(),fragment.contact());
                        world.impulseAtLimited(body,BodyTransforms.worldPoint(pose,fragment.center(),fragment.contact()),BodyTransforms.rotate(pose.rotation(),fragment.impulse()),budget);
                    }
                    Piece piece=new Piece(fragment,query,body,world.state(body),level.getGameTime());created.add(piece);nextPieces.put(fragment.id(),piece);
                }catch(RuntimeException|LinkageError failure){query.close();if(body!=null)world.removeBody(body);throw failure;}
            }
        }catch(RuntimeException|LinkageError failure){
            for(Piece piece:created){world.removeBody(piece.body);piece.query.close();}if(next!=null)world.removeBody(next);throw failure;
        }
        if(attached.body()!=null)world.removeBody(attached.body());
        for(var entry:target.fragments.entrySet())if(nextPieces.get(entry.getKey())!=entry.getValue())closePiece(state,world,entry.getValue());
        target.fragments.clear();target.fragments.putAll(nextPieces);target.restorePoses=Map.of();target.failures=0;
        target.lastContact.keySet().retainAll(nextPieces.keySet());
        for(var entry:nextPieces.entrySet())if(entry.getValue().body!=null){state.positions.put(entry.getValue().body,pos);state.pieces.put(entry.getValue().body,new PieceOwner(key,entry.getKey()));}
        savedEntry=new DamageWorldData.Entry(pos,target.persistentId,target.profile.toString(),target.fingerprint,key.part(),revision.number(),revision.encoded(),poses(target));
        if(!created.isEmpty())PhyWorks.LOGGER.info("Mesh fracture dynamics: position={}, part={}, revision={}, livePieces={}, newPieces={}, massesKg={}",pos,key.part(),revision.number(),nextPieces.size(),created.size(),created.stream().map(p->p.fragment.topology().volumeM3()*material.densityKgM3()).toList());
        state.positions.remove(attached.body());state.positions.put(next,pos);
        if(next==null)state.positions.remove(null);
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
            var target=entry.getValue();var world=ServerPhysics.world(level);
            for(var piece:target.fragments.values())if(piece.body!=null)piece.pose=world.state(piece.body);
            DamageWorldData.get(level).poses(position,target.persistentId,entry.getKey().part(),poses(target));
            for(var piece:target.fragments.values())closePiece(state,world,piece);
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
        var state=STATES.get(level);if(state==null)return null;var target=state.damage.get(new DamageKey(pos,part));return target==null||target.fragments.isEmpty()?null:target.fragments.values().iterator().next().pose;
    }
    public static int fragments(ServerLevel level,BlockPos pos,String part){var state=STATES.get(level);if(state==null)return 0;var target=state.damage.get(new DamageKey(pos,part));return target==null?0:target.fragments.size();}
    public static Map<Integer,BodyState> fragmentStates(ServerLevel level,BlockPos pos,String part){var state=STATES.get(level);if(state==null)return Map.of();var target=state.damage.get(new DamageKey(pos,part));return target==null?Map.of():poses(target);}
    private static Map<Integer,BodyState> poses(DamageTarget target){Map<Integer,BodyState> result=new LinkedHashMap<>();target.fragments.forEach((id,piece)->result.put(id,piece.pose));return Map.copyOf(result);}
    private static void closePiece(State state,PhysicsWorld world,Piece piece){if(piece.body!=null){state.positions.remove(piece.body);state.pieces.remove(piece.body);world.removeBody(piece.body);}piece.query.close();}
    public static void afterStep(ServerLevel level,PhysicsWorld world){
        var state=STATES.get(level);if(state==null)return;List<FragmentPosePacket> packets=new ArrayList<>();
        for(var entry:state.damage.entrySet()){
            var target=entry.getValue();
            for(var component:target.fragments.entrySet()){
                var piece=component.getValue();
                if(piece.body!=null){
                var pose=world.state(piece.body);Vector3 origin=new Vector3(entry.getKey().position().getX()+.5,entry.getKey().position().getY(),entry.getKey().position().getZ()+.5);
                BlockPos at=BlockPos.containing(pose.position().x(),pose.position().y(),pose.position().z());
                if(pose.position().subtract(origin).length()>64||!level.hasChunkAt(at)){
                    state.positions.remove(piece.body);state.pieces.remove(piece.body);world.removeBody(piece.body);piece.body=null;
                    var prior=piece.pose;piece.pose=new BodyState(prior.position(),prior.rotation(),Vector3.ZERO,true,Vector3.ZERO);
                }else piece.pose=pose;
                }
                int period=piece.pose.sleeping()?20:ServerPhysics.performance().posePeriodTicks();
                if(level.getGameTime()%period==Math.floorMod(entry.getKey().hashCode()+component.getKey(),period))
                    packets.add(new FragmentPosePacket(level.dimension().location(),entry.getKey().position(),target.persistentId,entry.getKey().part(),target.instance.revision(),level.getGameTime(),component.getKey(),piece.pose));
            }
            if(level.getGameTime()%20==0&&!target.fragments.isEmpty())DamageWorldData.get(level).poses(entry.getKey().position(),target.persistentId,entry.getKey().part(),poses(target));
        }
        contactLoads(level,state,world.drainContacts());
        if(packets.isEmpty())return;
        int count=Math.min(128,packets.size()),start=Math.floorMod(state.poseCursor,packets.size());state.poseCursor+=count;
        for(int i=0;i<count;i++){var packet=packets.get((start+i)%packets.size());for(var player:level.getChunkSource().chunkMap.getPlayers(new net.minecraft.world.level.ChunkPos(packet.owner()),false))PhysicsNetworking.sendPose(player,packet);}
    }

    private record ContactKey(BodyHandle a,BodyHandle b,long step){}
    private static void contactLoads(ServerLevel level,State state,ContactBatch batch){
        if(ServerPhysics.performance()!=PerformanceMode.ULTRA)return;
        Map<ContactKey,PhysicsContact> strongest=new LinkedHashMap<>();
        for(var contact:batch.contacts()){
            if(!contact.closingSpeedAvailable())continue;
            var a=state.pieces.get(contact.bodyA());var b=state.pieces.get(contact.bodyB());if(a==null&&b==null)continue;
            var key=new ContactKey(contact.bodyA(),contact.bodyB(),contact.step());var previous=strongest.get(key);
            if(previous==null||contactWork(state,contact)>contactWork(state,previous))strongest.put(key,contact);
        }
        int admitted=0;
        for(var contact:strongest.values()){
            if(admitted>=16)break;
            var a=state.pieces.get(contact.bodyA());var b=state.pieces.get(contact.bodyB());
            double energy=contactWork(state,contact)/(a!=null&&b!=null?2:1);
            if(a!=null&&contactLoad(level,state,a,contact.bodyA(),contact.position(),contact.normal(),contact.closingSpeedMps(),energy))admitted++;
            if(admitted<16&&b!=null&&contactLoad(level,state,b,contact.bodyB(),contact.position(),contact.normal().scale(-1),contact.closingSpeedMps(),energy))admitted++;
        }
    }
    private static double contactWork(State state,PhysicsContact contact){
            var a=state.pieces.get(contact.bodyA());var b=state.pieces.get(contact.bodyB());
            double massA=pieceMass(state,a),massB=pieceMass(state,b);
            double restitution=Math.max(pieceRestitution(state,a),pieceRestitution(state,b));
            return CollisionWork.available(contact,massA,massB,restitution);
    }
    private static double pieceMass(State state,PieceOwner owner){if(owner==null)return Double.POSITIVE_INFINITY;
        var target=state.damage.get(owner.key());return target.fragments.get(owner.id()).fragment.topology().volumeM3()*PhysicsMaterials.resolve(target.source.surface()).densityKgM3();}
    private static double pieceRestitution(State state,PieceOwner owner){return owner==null?SurfaceMaterial.DEFAULT.restitution():PhysicsMaterials.resolve(state.damage.get(owner.key()).source.surface()).contact().restitution();}
    private static boolean contactLoad(ServerLevel level,State state,PieceOwner owner,BodyHandle body,Vector3 point,Vector3 direction,double speed,double energy){
        var target=state.damage.get(owner.key());var policy=DestructionProfiles.resolve(target.profile.toString());var settings=policy.loads();
        var piece=target.fragments.get(owner.id());long now=level.getGameTime();
        if(policy.fracture()==null||!settings.collisionFracture()||speed<settings.minimumCollisionSpeedMps()||now-piece.createdTick<2||now-target.lastContact.getOrDefault(owner.id(),Long.MIN_VALUE/2)<10)return false;
        energy*=settings.collisionEnergyFraction();if(energy<Math.max(policy.minDepositedEnergyJ(),policy.fracture().activationEnergyJ()))return false;
        var hit=new RayHit(body,owner.key().part(),PhysicsMaterials.resolve(target.source.surface()),point,direction.scale(-1),0);
        if(!applyLoad(level,hit,energy,direction,Vector3.ZERO,true))return false;
        target.lastContact.put(owner.id(),now);PhyWorks.LOGGER.debug("Queued collision fracture: owner={}, component={}, workBudgetJ={}, closingSpeedMps={}",owner.key(),owner.id(),energy,speed);return true;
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
                var target=entry.getValue();for(var piece:target.fragments.values()){
                    if(piece.body!=null&&world!=null)piece.pose=world.state(piece.body);piece.query.close();
                }
                if(!target.fragments.isEmpty())DamageWorldData.get(level).poses(entry.getKey().position(),target.persistentId,entry.getKey().part(),poses(target));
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
        private final Map<BodyHandle,PieceOwner> pieces=new HashMap<>();
        private final Map<ResourceLocation, Shapes> shapes = new HashMap<>();
        private final Set<UUID> failed = new HashSet<>();
        private final Map<BlockPos, MeshCollisionInstanceRegistry.Instance> pending = new LinkedHashMap<>();
        private final Map<BlockPos,UUID> identities=new HashMap<>();
        private final Map<DamageKey,DamageTarget> damage=new LinkedHashMap<>();
        private final Map<BlockPos,List<TriangleMeshCollider>> damagedColliders=new HashMap<>();
        private long damageBytes;private int poseCursor;
    }

    private AssimpCollisionBridge() { }
}
