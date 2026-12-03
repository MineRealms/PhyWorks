package cn.minerealms.phyworks.client;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.minecraft.ClientTestScene;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.world.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import java.nio.file.*;

/** Opt-in observable client integration test. Leaves the resulting world open. */
final class ClientSmoke {
    private static final boolean ENABLED=Boolean.getBoolean("phyworks.clientSmoke");
    private static int stage;private static long changed=System.currentTimeMillis(),packets,particles,debris,motion,topologyRevision;private static boolean pending;
    private static double previousLifetime;
    static void tick(){
        if(!ENABLED||stage==99||pending)return;var mc=Minecraft.getInstance();
        try{
            if(System.currentTimeMillis()-changed>180000)throw new IllegalStateException("Client test timeout at stage "+stage);
            if(stage==0){
                if(mc.screen instanceof AccessibilityOnboardingScreen screen){screen.onClose();return;}
                if(!(mc.screen instanceof TitleScreen))return;
                mc.options.framerateLimit().set(60);mc.options.renderDistance().set(6);mc.options.pauseOnLostFocus=false;
                String world="PhyWorksLab";stage=1;changed=System.currentTimeMillis();
                if(!mc.getLevelSource().levelExists(world)){
                    var settings=new LevelSettings(world,GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT);
                    //? if forge {
                    mc.createWorldOpenFlows().createFreshLevel(world,settings,WorldOptions.defaultWithRandomSeed(),WorldPresets::createNormalWorldDimensions);
                    //?}
                    //? if neoforge {
                    /*mc.createWorldOpenFlows().createFreshLevel(world,settings,WorldOptions.defaultWithRandomSeed(),WorldPresets::createNormalWorldDimensions,new TitleScreen());*///?}
                }else{
                    //? if forge {
                    mc.createWorldOpenFlows().loadLevel(new TitleScreen(),world);
                    //?}
                    //? if neoforge {
                    /*mc.createWorldOpenFlows().openWorld(world,()->{});*///?}
                }return;
            }
            if(stage==6){
                if(!(mc.screen instanceof PhyWorksWorkspaceScreen)||System.currentTimeMillis()-changed<2000)return;
                if(cn.minerealms.assimploader.client.ui.LookDevNavigation.pages("phyworks").size()!=5)throw new IllegalStateException("Missing PhyWorks workspace pages");
                pending=true;Screenshot.grab(mc.gameDirectory,"phyworks-lookdev.png",mc.getMainRenderTarget(),message->mc.execute(()->{
                    pending=false;cn.minerealms.assimploader.client.ui.LookDevNavigation.close(null);stage=99;
                    try{Files.writeString(mc.gameDirectory.toPath().resolve("phyworks-client-result.json"),"{\"passed\":true,\"modeSync\":true,\"effectReduction\":true,\"ultraDebrisMotion\":true,\"debrisLifetimeReduction\":true,\"realTaCZFracture\":true,\"ownLookDev\":true,\"shaderActive\":"+cn.minerealms.assimploader.compat.OculusCompat.isShadersActive()+"}");}
                    catch(Exception failure){PhyWorks.LOGGER.error("Cannot write client result",failure);}
                    PhyWorks.LOGGER.info("PHYWORKS_CLIENT_PASS modeSync=true effects=FULL/MINIMAL ultraDebrisMotion=true debrisLifetimeReduction=true damageSnapshot=true realTaCZFracture=true lookdev=true shaders={}; world left open",cn.minerealms.assimploader.compat.OculusCompat.isShadersActive());
                }));return;
            }
            if(mc.level==null||mc.player==null||mc.getSingleplayerServer()==null||mc.screen!=null||mc.getOverlay()!=null)return;
            var server=mc.getSingleplayerServer();
            if(stage==1){
                if(ClientPerformance.modeLabel().equals("Unavailable"))return;
                server.execute(()->{ClientTestScene.prepare(server.getPlayerList().getPlayer(mc.player.getUUID()));server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"phyworks performance ULTRA");});
                stage=2;changed=System.currentTimeMillis();return;
            }
            if(stage==2){
                if(!ClientPerformance.modeLabel().equals("ULTRA")||System.currentTimeMillis()-changed<2000)return;
                ClientPerformance.effects("FULL");packets=ClientPerformance.effectPackets();particles=ClientPerformance.particles();
                server.execute(()->ClientTestScene.effect(server.getPlayerList().getPlayer(mc.player.getUUID())));stage=3;changed=System.currentTimeMillis();return;
            }
            if(stage==3){
                if(ClientPerformance.effectPackets()==packets)return;
                long full=ClientPerformance.particles()-particles;if(full<=1)throw new IllegalStateException("FULL did not render impact particles");
                PhyWorks.LOGGER.info("PHYWORKS_CLIENT_EFFECT_FULL particles={}",full);
                ClientPerformance.effects("MINIMAL");packets=ClientPerformance.effectPackets();particles=ClientPerformance.particles();
                server.execute(()->ClientTestScene.effect(server.getPlayerList().getPlayer(mc.player.getUUID())));stage=4;changed=System.currentTimeMillis();return;
            }
            if(stage==4){
                if(ClientPerformance.effectPackets()==packets)return;
                if(ClientPerformance.particles()-particles!=1)throw new IllegalStateException("MINIMAL did not reduce local particle work");
                ClientPerformance.effects("REDUCED");server.execute(()->{
                    server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"phyworks performance NORMAL");ClientTestScene.fire();
                });stage=5;changed=System.currentTimeMillis();return;
            }
            if(stage==5){
                if(!ClientPerformance.modeLabel().equals("NORMAL")||!ClientTestScene.detached||!ClientTestScene.settled||System.currentTimeMillis()-changed<10000)return;
                if(ClientTestScene.identity==null||!AssimpDamageClient.contains(ClientTestScene.WOOD.asLong(),ClientTestScene.identity,ClientTestScene.part))return;
                if(Boolean.getBoolean("phyworks.expectShaders")&&!cn.minerealms.assimploader.compat.OculusCompat.isShadersActive())throw new IllegalStateException("Expected active Iris/Oculus pipeline");
                if(org.lwjgl.opengl.GL11.glGetError()!=org.lwjgl.opengl.GL11.GL_NO_ERROR)throw new IllegalStateException("OpenGL error after rendered damage");
                previousLifetime=ClientPerformance.debrisLifetimeSeconds();ClientPerformance.debrisLifetimeSeconds(4);ClientPerformance.effects("FULL");
                debris=DebrisClient.bursts();motion=DebrisClient.movingSteps();
                var topology=AssimpDamageClient.debugTopology(ClientTestScene.WOOD.asLong(),ClientTestScene.identity,ClientTestScene.part);
                if(topology==null)throw new IllegalStateException("Missing topology before local debris test");topologyRevision=topology.revision();
                server.execute(()->{server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"phyworks performance ULTRA");ClientTestScene.debrisEffect(server.getPlayerList().getPlayer(mc.player.getUUID()));});
                stage=7;changed=System.currentTimeMillis();return;
            }
            if(stage==7){
                if(DebrisClient.bursts()<=debris||DebrisClient.movingSteps()<=motion||DebrisClient.active()==0)return;
                ClientPerformance.debrisLifetimeSeconds(0);DebrisClient.tick();stage=8;changed=System.currentTimeMillis();return;
            }
            if(stage==8){
                if(DebrisClient.active()!=0)throw new IllegalStateException("Local lifetime zero did not retire debris");
                var topology=AssimpDamageClient.debugTopology(ClientTestScene.WOOD.asLong(),ClientTestScene.identity,ClientTestScene.part);
                if(topology==null||topology.revision()!=topologyRevision)throw new IllegalStateException("Cosmetic lifetime changed authoritative topology");
                ClientPerformance.debrisLifetimeSeconds(previousLifetime);ClientPerformance.effects("REDUCED");
                PhyWorks.LOGGER.info("PHYWORKS_CLIENT_DEBRIS_PASS received={} movingSteps={} retired=true topologyRevision={}",DebrisClient.bursts()-debris,DebrisClient.movingSteps()-motion,topologyRevision);
                pending=true;Screenshot.grab(mc.gameDirectory,"phyworks-client-scene.png",mc.getMainRenderTarget(),message->mc.execute(()->{
                    pending=false;stage=6;changed=System.currentTimeMillis();
                    cn.minerealms.assimploader.client.ui.LookDevNavigation.open(PhyWorksWorkspace.DEBUG);
                }));
            }
        }catch(Exception|LinkageError failure){
            if(stage==7||stage==8)ClientPerformance.debrisLifetimeSeconds(previousLifetime);
            int failedStage=stage;stage=99;PhyWorks.LOGGER.error("PHYWORKS_CLIENT_FAIL stage={}",failedStage,failure);
            try{Files.writeString(mc.gameDirectory.toPath().resolve("phyworks-client-result.json"),"{\"passed\":false,\"stage\":"+failedStage+"}");}
            catch(Exception writeFailure){PhyWorks.LOGGER.error("Cannot write client failure result",writeFailure);}
        }
    }
    private ClientSmoke(){}
}
