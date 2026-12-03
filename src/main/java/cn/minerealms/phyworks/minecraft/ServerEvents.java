package cn.minerealms.phyworks.minecraft;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.core.NativeSmoke;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public final class ServerEvents {
    private static ServerLevel smokeLevel;
    private static int smokeTicks;

    @SubscribeEvent public static void started(ServerStartedEvent event) {
        smokeLevel = null;
        smokeTicks = 0;
        if(System.getProperty("phyworks.damageSmoke")!=null)cn.minerealms.phyworks.compat.assimploader.DamageSmoke.configure();
        if(Boolean.getBoolean("phyworks.dynamicsSmoke")||Boolean.getBoolean("phyworks.replicationSmoke")||Boolean.getBoolean("phyworks.fineSmoke"))BallisticsData.register("phyworks:settings","{\"logHits\":true}");
        ServerPhysics.start(event.getServer());
        if(Boolean.getBoolean("phyworks.fineSmoke"))FineScaleSmoke.start(event.getServer().overworld());
        if(Boolean.getBoolean("phyworks.replicationSmoke")){
            try{ReplicationSmoke.start(event.getServer().overworld());}
            catch(RuntimeException|LinkageError failure){ReplicationSmoke.fail(failure);}
        }
        if(Boolean.getBoolean("phyworks.dynamicsSmoke")){
            try{DynamicsSmoke.start(event.getServer().overworld());}
            catch(RuntimeException|LinkageError failure){PhyWorks.LOGGER.error("PHYWORKS_DYNAMICS_FAIL startup",failure);event.getServer().halt(false);}
        }
        if(System.getProperty("phyworks.performanceSmoke")!=null){
            try{PerformanceSmoke.start(event.getServer().overworld());}
            catch(RuntimeException|LinkageError failure){PhyWorks.LOGGER.error("PHYWORKS_PERFORMANCE_FAIL startup",failure);event.getServer().halt(false);}
        }
        if(System.getProperty("phyworks.damageSmoke")!=null){
            try{cn.minerealms.phyworks.compat.assimploader.DamageSmoke.start(event.getServer().overworld());}
            catch(RuntimeException|LinkageError failure){PhyWorks.LOGGER.error("PHYWORKS_DAMAGE_FAIL startup",failure);event.getServer().halt(false);}
        }
        if(Boolean.getBoolean("phyworks.taczSmoke")) {
            try {
                if(!net.minecraftforge.fml.ModList.get().isLoaded("tacz"))throw new IllegalStateException("TaCZ missing");
                cn.minerealms.phyworks.compat.tacz.TaczSmoke.run(event.getServer().overworld());
            }catch(Exception|LinkageError error){PhyWorks.LOGGER.error("PHYWORKS_TACZ_FAIL",error);}
            event.getServer().halt(false);
        }
        if (Boolean.getBoolean("phyworks.assimpBridgeSmoke") && (!ServerPhysics.available()
                || !net.minecraftforge.fml.ModList.get().isLoaded("assimploader")
                || !net.minecraftforge.fml.ModList.get().isLoaded("assimpshowcase"))) {
            PhyWorks.LOGGER.error("PHYWORKS_ASSIMP_BRIDGE_FAIL Missing physics backend or AssimpLoader/Showcase");
            event.getServer().halt(false);
        }
        if (Boolean.getBoolean("phyworks.serverSmoke")) {
            try {
                if (!ServerPhysics.available()) throw new IllegalStateException(ServerPhysics.status());
                PhyWorks.LOGGER.info("PHYWORKS_SMOKE_PASS {}", NativeSmoke.run());
                smokeLevel = event.getServer().overworld();
                DebugDemo.spawn(smokeLevel, smokeLevel.getSharedSpawnPos());
            } catch (RuntimeException | LinkageError e) {
                PhyWorks.LOGGER.error("PHYWORKS_SMOKE_FAIL", e);
                event.getServer().halt(false);
            }
        }
    }

    //? if forge {
    @SubscribeEvent public static void tick(net.minecraftforge.event.TickEvent.LevelTickEvent event) {
        if (event.phase == net.minecraftforge.event.TickEvent.Phase.END && event.level instanceof ServerLevel level) {
            tickLevel(level);
        }
    }
    //?}
    //? if neoforge {
    /*
    @SubscribeEvent public static void tick(net.neoforged.neoforge.event.tick.LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) tickLevel(level);
    }
    *///?}

    @SubscribeEvent public static void unloaded(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) ServerPhysics.unload(level);
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent event) {
        smokeLevel = null;
        ServerPhysics.stop();
    }
    @SubscribeEvent public static void commands(RegisterCommandsEvent event) { PhysicsCommands.register(event.getDispatcher()); }
    @SubscribeEvent public static void exploded(net.minecraftforge.event.level.ExplosionEvent.Detonate event){
        if(!(event.getLevel() instanceof ServerLevel level)||!ServerPhysics.available()||!net.minecraftforge.fml.ModList.get().isLoaded("assimploader"))return;
        var explosion=event.getExplosion();
        try{
        //? if forge {
        var point=explosion.getPosition();
        // Forge 1.20.1 has no public radius getter; this helper maps its stable SRG field in dev and production.
        float radius=net.minecraftforge.fml.util.ObfuscationReflectionHelper.getPrivateValue(net.minecraft.world.level.Explosion.class,explosion,"f_46017_");
        //?}
        //? if neoforge {
        /*var point=explosion.center();float radius=explosion.radius();*///?}
            cn.minerealms.phyworks.compat.assimploader.AssimpCollisionBridge.blast(level,new cn.minerealms.phyworks.api.Vector3(point.x,point.y,point.z),
                    radius);
            event.getAffectedBlocks().removeIf(pos->cn.minerealms.phyworks.compat.assimploader.AssimpCollisionBridge.managesBlast(level,pos));
        }catch(RuntimeException|LinkageError failure){PhyWorks.LOGGER.error("Physics explosion adapter failed; original explosion continues",failure);}
    }
    @SubscribeEvent public static void joined(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event){
        if(event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)
            cn.minerealms.phyworks.network.PhysicsNetworking.sendPerformance(player,ServerPhysics.performance());
    }

    private static void tickLevel(ServerLevel level) {
        ServerPhysics.tick(level);
        if(Boolean.getBoolean("phyworks.fineSmoke"))FineScaleSmoke.tick(level);
        if(Boolean.getBoolean("phyworks.replicationSmoke"))ReplicationSmoke.tick(level);
        if(Boolean.getBoolean("phyworks.dynamicsSmoke"))DynamicsSmoke.tick(level);
        if(Boolean.getBoolean("phyworks.clientSmoke"))ClientTestScene.tick(level);
        if(System.getProperty("phyworks.performanceSmoke")!=null)PerformanceSmoke.tick(level);
        if(System.getProperty("phyworks.damageSmoke")!=null)cn.minerealms.phyworks.compat.assimploader.DamageSmoke.tick(level);
        if (level == smokeLevel && ++smokeTicks >= 80) {
            try {
                var world = ServerPhysics.world(level);
                if (world.stats().steps() < ServerPhysics.performance().hz()*4L) throw new IllegalStateException("Missing server physics ticks");
                PhyWorks.LOGGER.info("PHYWORKS_SERVER_TICK_PASS state={} stats={}", DebugDemo.verify(level, world), world.stats());
            } catch (RuntimeException | LinkageError e) {
                PhyWorks.LOGGER.error("PHYWORKS_SMOKE_FAIL", e);
            } finally {
                smokeLevel = null;
                level.getServer().halt(false);
            }
        }
    }
    private ServerEvents() { }
}
