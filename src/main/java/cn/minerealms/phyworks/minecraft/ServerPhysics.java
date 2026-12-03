package cn.minerealms.phyworks.minecraft;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.backend.physx.PhysXBackend;
import cn.minerealms.phyworks.compat.assimploader.AssimpCollisionBridge;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.fml.ModList;

import java.util.IdentityHashMap;
import java.util.Map;

/** Server-only entry point. World ownership and mutation remain on the server thread. */
public final class ServerPhysics {
    private static final PhysicsBackend BACKEND = new PhysXBackend();
    private static final Map<ServerLevel, PhysicsWorld> WORLDS = new IdentityHashMap<>();
    private static final Map<ServerLevel, String> FAILED = new IdentityHashMap<>();
    private static MinecraftServer server;
    private static String unavailable = "Server has not started";
    private static boolean debug;
    private static PerformanceMode performance=PerformanceMode.NORMAL;

    public static void start(MinecraftServer activeServer) {
        server = activeServer;
        performance=PerformanceWorldData.get(activeServer).mode();
        BallisticDebug.reset();
        cn.minerealms.phyworks.network.PhysicsNetworking.reset();
        PhyWorks.LOGGER.info("PhyWorks geometry: {}",cn.minerealms.phyworks.geometry.NativeGeometry.status());
        PhysicsMaterials.start(activeServer);
        BallisticsData.start(activeServer);
        DestructionProfiles.start(activeServer);
        cn.minerealms.phyworks.compat.tacz.TaczPhysicsBridge.reset();
        if (ModList.get().isLoaded("physicsmod")) {
            unavailable = "PhysicsMod detected; sharing its PhysX SDK is not yet supported";
            PhyWorks.LOGGER.error("PhyWorks simulation disabled: {}", unavailable);
            return;
        }
        try (PhysicsWorld probe = BACKEND.createWorld(WorldSettings.defaults())) {
            probe.stats();
            unavailable = null;
            PhyWorks.LOGGER.info("Server physics ready: backend={}, performance={}, solverHz={}", BACKEND.id(),performance,performance.hz());
        } catch (RuntimeException | LinkageError e) {
            unavailable = "Native initialization failed: " + e.getClass().getSimpleName();
            PhyWorks.LOGGER.error("PhysX initialization failed on {}/{}; simulation disabled",
                    System.getProperty("os.name"), System.getProperty("os.arch"), e);
        }
    }

    public static PhysicsWorld world(ServerLevel level) {
        checkThread(level);
        if (unavailable != null) throw new IllegalStateException(unavailable);
        if (FAILED.containsKey(level)) throw new IllegalStateException(FAILED.get(level));
        return WORLDS.computeIfAbsent(level, key -> {
            var spawn = key.getSharedSpawnPos();
            WorldSettings d = WorldSettings.defaults();
            PhysicsWorld world=BACKEND.createWorld(new WorldSettings(new Vector3(spawn.getX(), spawn.getY(), spawn.getZ()),
                    d.gravity(), d.fixedStepSeconds(), d.maxSubsteps(), d.maxBodies(), d.maxShapes()));
            try{configurePerformance(world,performance);return world;}
            catch(RuntimeException|LinkageError failure){world.close();throw failure;}
        });
    }

    static void tick(ServerLevel level) {
        if (!available() || FAILED.containsKey(level)) return;
        if (ModList.get().isLoaded("assimploader")) {
            try { AssimpCollisionBridge.tick(level); }
            catch (RuntimeException | LinkageError e) {
                PhyWorks.LOGGER.error("AssimpLoader collision bridge failed in {}", level.dimension().location(), e);
                if (Boolean.getBoolean("phyworks.assimpBridgeSmoke")) {
                    PhyWorks.LOGGER.error("PHYWORKS_ASSIMP_BRIDGE_FAIL", e);
                    level.getServer().halt(false);
                }
            }
        }
        PhysicsWorld world = WORLDS.get(level);
        if (world == null) return;
        try {
            world.advance(0.05);
            if(ModList.get().isLoaded("assimploader"))AssimpCollisionBridge.afterStep(level,world);
            DebugDemo.tick(level, world);
            if (debug && level.getGameTime() % 200 == 0) {
                PhyWorks.LOGGER.info("world={} stats={}", level.dimension().location(), world.stats());
            }
        } catch (RuntimeException | LinkageError e) {
            FAILED.put(level, "Physics scene disabled after simulation failure; restart world to retry");
            PhyWorks.LOGGER.error("Physics scene failed: dimension={}", level.dimension().location(), e);
            unload(level);
        }
    }

    static void unload(ServerLevel level) {
        if (ModList.get().isLoaded("assimploader")) AssimpCollisionBridge.unload(level);
        PhysicsWorld world = WORLDS.remove(level);
        if (world != null) {
            try { DebugDemo.clear(level, world); }
            finally { world.close(); }
            PhyWorks.LOGGER.info("Closed physics scene: {}", level.dimension().location());
        }
    }

    static void stop() {
        try {
            for (ServerLevel level : WORLDS.keySet().toArray(ServerLevel[]::new)) {
                try { unload(level); }
                catch (RuntimeException e) { PhyWorks.LOGGER.error("Failed closing scene {}", level.dimension().location(), e); }
            }
        } finally {
            FAILED.clear();
            if (ModList.get().isLoaded("assimploader")) AssimpCollisionBridge.stop();
            PhysicsMaterials.stop();
            BallisticsData.stop();
            DestructionProfiles.stop();
            ImpactEffects.clear();
            BallisticDebug.reset();
            debug = false;
            server = null;
            unavailable = "Server has stopped";
        }
    }

    private static void checkThread(ServerLevel level) {
        if (server == null || level.getServer() != server || !server.isSameThread()) {
            throw new IllegalStateException("Server physics must be called from the active server thread");
        }
    }

    public static String status() { return (unavailable == null ? "PhysX 5.2.1 ready; scenes=" + WORLDS.size() : unavailable)
            + "; performance="+performance+"; solverHz="+performance.hz()
            + "; geometry="+cn.minerealms.phyworks.geometry.NativeGeometry.status(); }
    public static boolean available() { return unavailable == null; }
    public static PerformanceMode performance(){return performance;}
    static String performance(PerformanceMode mode){
        if(server==null||!server.isSameThread())throw new IllegalStateException("Performance changes require the server thread");
        PerformanceMode previous=performance;
        try{for(var world:WORLDS.values())configurePerformance(world,mode);}
        catch(RuntimeException|LinkageError failure){
            for(var world:WORLDS.values())try{configurePerformance(world,previous);}catch(RuntimeException|LinkageError rollback){failure.addSuppressed(rollback);}
            throw failure;
        }
        performance=mode;PerformanceWorldData.get(server).mode(mode);
        for(var player:server.getPlayerList().getPlayers())cn.minerealms.phyworks.network.PhysicsNetworking.sendPerformance(player,mode);
        PhyWorks.LOGGER.info("Server performance changed: {} -> {}, solverHz={}",previous,mode,mode.hz());
        return "PhyWorks performance="+mode+", solver="+mode.hz()+" Hz (saved for all dimensions)";
    }
    private static void configurePerformance(PhysicsWorld world,PerformanceMode mode){
        world.performance(mode);
        world.contactReporting(mode==PerformanceMode.ULTRA);
    }
    public static PhysicsWorld existingWorld(ServerLevel level) { checkThread(level); return WORLDS.get(level); }
    static String models(ServerLevel level) {
        return ModList.get().isLoaded("assimploader") ? AssimpCollisionBridge.status(level) : "AssimpLoader is not installed";
    }
    static String source(ServerLevel level, BodyHandle handle) {
        return ModList.get().isLoaded("assimploader") ? AssimpCollisionBridge.source(level, handle) : "unmanaged";
    }
    static void debug(boolean enabled) { debug = enabled; }

    private ServerPhysics() { }
}
