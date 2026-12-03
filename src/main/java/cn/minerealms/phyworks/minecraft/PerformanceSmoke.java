package cn.minerealms.phyworks.minecraft;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.*;
import net.minecraft.server.level.ServerLevel;
import java.util.List;

/** Isolated development-world command and restart verification. */
final class PerformanceSmoke {
    private static ServerLevel active;
    private static BodyHandle body;
    private static int ticks;
    static void start(ServerLevel level){
        active=level;ticks=0;String phase=System.getProperty("phyworks.performanceSmoke");
        if("restore".equals(phase)&&ServerPhysics.performance()!=PerformanceMode.ULTRA)throw new IllegalStateException("Saved ULTRA policy did not survive server restart");
        var server=level.getServer();var commands=server.getCommands();
        var restricted=server.createCommandSourceStack().withPermission(1).withSuppressedOutput();
        var prior=ServerPhysics.performance();
        commands.performPrefixedCommand(restricted,"phyworks performance "+(prior==PerformanceMode.NORMAL?"ULTRA":"NORMAL"));
        if(ServerPhysics.performance()!=prior)throw new IllegalStateException("Non-operator changed simulation quality");
        var world=ServerPhysics.world(level);var spawn=level.getSharedSpawnPos();
        body=world.addBody(new BodyDefinition(BodyType.DYNAMIC,new Vector3(spawn.getX(),spawn.getY()+80,spawn.getZ()),Rotation.IDENTITY,
                List.of(new BoxCollider("mode-smoke",Vector3.ZERO,new Vector3(.2,.2,.2))),SurfaceMaterial.DEFAULT,1));
        world.impulse(body,new Vector3(1,0,0));var motion=world.state(body);
        commands.performPrefixedCommand(server.createCommandSourceStack(),"phyworks performance NORMAL");
        if(ServerPhysics.performance()!=PerformanceMode.NORMAL||!world.state(body).equals(motion))throw new IllegalStateException("NORMAL command replaced motion");
        commands.performPrefixedCommand(server.createCommandSourceStack(),"phyworks performance ULTRA");
        if(ServerPhysics.performance()!=PerformanceMode.ULTRA||!world.state(body).equals(motion))throw new IllegalStateException("ULTRA command replaced motion");
    }
    static void tick(ServerLevel level){
        if(active!=level||++ticks<20)return;
        try{
            var world=ServerPhysics.world(level);var state=world.state(body);
            if(world.stats().steps()<120||world.stats().nativeErrors()!=0||state.velocity().x()<=0)throw new IllegalStateException("ULTRA world integration failed");
            PhyWorks.LOGGER.info("PHYWORKS_PERFORMANCE_PASS phase={} operator-only=true persistedMode={} stats={}",System.getProperty("phyworks.performanceSmoke"),ServerPhysics.performance(),world.stats());
        }catch(RuntimeException|LinkageError failure){PhyWorks.LOGGER.error("PHYWORKS_PERFORMANCE_FAIL",failure);}
        finally{active=null;level.getServer().halt(false);}
    }
    private PerformanceSmoke(){}
}
