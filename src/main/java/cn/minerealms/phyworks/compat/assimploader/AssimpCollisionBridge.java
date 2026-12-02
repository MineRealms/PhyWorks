package cn.minerealms.phyworks.compat.assimploader;

import cn.minerealms.assimploader.collision.*;
import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.api.RayHit;
import cn.minerealms.phyworks.minecraft.PhysicsMaterials;
import cn.minerealms.phyworks.minecraft.ServerPhysics;
import cn.minerealms.phyworks.geometry.FrozenGeometry;
import cn.minerealms.phyworks.geometry.NativeGeometry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.*;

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
                          List<TriangleMeshCollider> meshes, Map<String,FrozenGeometry> queries) implements AutoCloseable {
        @Override public void close() { queries.values().forEach(FrozenGeometry::close); }
    }
    public record Exit(Vector3 point, double thickness, boolean wholeCompound, boolean found) { }
    private record Attached(UUID token, ResourceLocation profile, BodyHandle body) { }
    private static final Map<ServerLevel, State> STATES = new IdentityHashMap<>();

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
            return new Shapes(asset.physicsMode(), List.copyOf(boxes), List.of(),Map.of("*",FrozenGeometry.boxes(bounds)));
        }
        if (asset.physicsMeshes().isEmpty())
            throw new IllegalStateException("Frozen MESH profile has no source triangles; restart with valid source assets");
        List<TriangleMeshCollider> meshes = new ArrayList<>();
        Map<String,FrozenGeometry> queries=new LinkedHashMap<>();
        try { for (var mesh : asset.physicsMeshes()) {
            String name = meshes.size() + ":" + mesh.node() + "/" + mesh.mesh();
            if (name.length() > 256) name = name.substring(0, 256);
            meshes.add(new TriangleMeshCollider(name, PhysicsMaterials.resolve(mesh.surface()), mesh.vertices(), mesh.triangles()));
            queries.put(name,FrozenGeometry.mesh(mesh.vertices(),mesh.triangles()));
        }}catch(RuntimeException|LinkageError error){queries.values().forEach(FrozenGeometry::close);throw error;}
        return new Shapes(asset.physicsMode(), List.of(), List.copyOf(meshes),Map.copyOf(queries));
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
        double distance=query.exit(local,direction,limit);
        return Double.isFinite(distance)?new Exit(start.add(direction.scale(distance)),distance+inset,compound,true)
                :compound?new Exit(hit.position(),limit,true,false):null;
    }

    public static int instances(ServerLevel level) {
        State state = STATES.get(level);
        return state == null ? 0 : state.bodies.size();
    }

    public static String status(ServerLevel level) {
        State state = STATES.get(level);
        return state == null ? "Assimp collision: no loaded profile instances"
                : "Assimp collision: attached=" + state.bodies.size() + ", pending=" + state.pending.size()
                + ", rejected=" + state.failed.size() + ", profiles=" + state.shapes.size();
    }

    /** Scene teardown owns native handles; discard bridge metadata before closing that scene. */
    public static void unload(ServerLevel level) { State state=STATES.remove(level);if(state!=null)state.shapes.values().forEach(Shapes::close); }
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
    }

    private AssimpCollisionBridge() { }
}
