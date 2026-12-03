package cn.minerealms.phyworks.client;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.BodyState;
import cn.minerealms.phyworks.network.*;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import org.lwjgl.opengl.GL11;
import java.nio.file.*;
import java.util.*;

/** Checks the normal network receive cache in a separate client process, then leaves it open. */
public final class ReplicationClientSmoke {
    private static final boolean ENABLED=Boolean.getBoolean("phyworks.clientReplicationSmoke");
    private static final JsonArray checks=new JsonArray();
    private static final Set<Integer> completed=new LinkedHashSet<>();
    private static ReplicationCheckPacket expected;
    private static UUID session;
    private static long changed=System.currentTimeMillis(),finishedAt,screenshotStartedAt;
    private static long drawnFramesBaseline,drawnFragmentsBaseline,phaseDrawnFramesBaseline,phaseDrawnFragmentsBaseline;
    private static boolean configured,finished,pending;
    private static String screenshot;
    private static final Map<Integer,String> screenshots=new LinkedHashMap<>();

    public static void receive(ReplicationCheckPacket packet){
        if(!ENABLED)return;
        if(!Objects.equals(session,packet.session())){
            if(packet.phase()!=1){fail(new IllegalStateException("A replication session must begin at phase 1"));return;}
            checks.asList().clear();completed.clear();expected=null;screenshot=null;
            screenshots.clear();
            finished=pending=false;finishedAt=screenshotStartedAt=0;
            DebrisClient.tick();drawnFramesBaseline=DebrisClient.drawnFrames();drawnFragmentsBaseline=DebrisClient.drawnFragments();
        }else if(finished)return;
        session=packet.session();
        if(completed.contains(packet.phase()))return;
        if(expected!=null){
            if(!expected.equals(packet))fail(new IllegalStateException("Overlapping or inconsistent replication expectations"));
            return;
        }
        expected=packet;changed=System.currentTimeMillis();
        phaseDrawnFramesBaseline=DebrisClient.drawnFrames();phaseDrawnFragmentsBaseline=DebrisClient.drawnFragments();
        PhyWorks.LOGGER.info("PHYWORKS_REPLICATION_CLIENT_EXPECT session={} phase={} fixtures={}",session,packet.phase(),packet.fixtures().size());
    }
    public static void tick(){
        if(ENABLED&&finished&&finishedAt>0&&Boolean.getBoolean("phyworks.clientReplicationExit")&&System.currentTimeMillis()-finishedAt>3000){
            finishedAt=0;Minecraft.getInstance().stop();return;
        }
        if(!ENABLED||finished)return;var mc=Minecraft.getInstance();
        try{
            long now=System.currentTimeMillis();
            if(now-changed>(session==null?900_000:300_000))throw new IllegalStateException("Replication client timeout phase="+(expected==null?"waiting-for-server":expected.phase()));
            if(pending){
                if(now-screenshotStartedAt>60_000)throw new IllegalStateException("Replication screenshot timeout phase="+expected.phase());
                return;
            }
            if(!configured){
                configured=true;mc.options.framerateLimit().set(30);mc.options.renderDistance().set(4);mc.options.simulationDistance().set(5);
                mc.options.pauseOnLostFocus=false;mc.options.save();
                PhyWorks.LOGGER.info("PHYWORKS_REPLICATION_CLIENT_START name={} fps=30 renderDistance=4 multiplayerOnly=true",mc.getUser().getName());
            }
            if(mc.screen instanceof AccessibilityOnboardingScreen screen){screen.onClose();return;}
            if(mc.getSingleplayerServer()!=null)throw new IllegalStateException("Replication verification must use a separate dedicated server process");
            if(mc.level==null||mc.player==null||mc.getConnection()==null||expected==null||mc.getConnection().getOnlinePlayers().size()<2)return;
            if(!ClientPerformance.modeLabel().equals("ULTRA"))return;
            JsonArray fixtures=verify(expected);if(fixtures==null)return;
            var receivedDebris=DebrisClient.evidence();
            for(var sample:expected.debris())if(receivedDebris.stream().noneMatch(actual->actual.tick()==sample.tick()&&actual.seed()==sample.seed()
                    &&actual.kind().equals(sample.kind().name())&&actual.count()==sample.count()&&actual.initialStateHash()==sample.initialStateHash()))return;
            if(GL11.glGetError()!=GL11.GL_NO_ERROR)throw new IllegalStateException("OpenGL error while displaying replicated damage");
            boolean shaders=cn.minerealms.assimploader.compat.OculusCompat.isShadersActive();
            if(Boolean.getBoolean("phyworks.expectShaders")&&!shaders)throw new IllegalStateException("Expected active Iris/Oculus pipeline");
            var check=new JsonObject();check.addProperty("phase",expected.phase());check.addProperty("mode","ULTRA");check.addProperty("onlinePlayers",mc.getConnection().getOnlinePlayers().size());
            check.addProperty("glErrors",0);check.addProperty("shaderActive",shaders);check.add("fixtures",fixtures);
            check.add("verifiedServerDebrisRecipes",new Gson().toJsonTree(expected.debris()));
            if(expected.phase()==1){
                checks.add(check);completed.add(expected.phase());
                PhyWorks.LOGGER.info("PHYWORKS_REPLICATION_CLIENT_PHASE_PASS session={} phase={} fixtures={}",session,expected.phase(),fixtures);
                PhysicsNetworking.sendReplicationAck(new ReplicationAckPacket(session,expected.phase(),true,"decoded topology, stable IDs and ordinary pose packets match"));
                expected=null;changed=System.currentTimeMillis();return;
            }
            if(mc.screen!=null||mc.getOverlay()!=null)return;
            if(DebrisClient.bursts()==0||DebrisClient.movingSteps()==0)throw new IllegalStateException("No received moving ULTRA debris from ordinary TaCZ impacts");
            check.addProperty("debrisBursts",DebrisClient.bursts());check.addProperty("debrisMovingSteps",DebrisClient.movingSteps());
            long drawnFrames=DebrisClient.drawnFrames()-drawnFramesBaseline,drawnFragments=DebrisClient.drawnFragments()-drawnFragmentsBaseline;
            if(drawnFrames<=0||drawnFragments<=0)return;
            check.addProperty("debrisDrawnFrames",drawnFrames);check.addProperty("debrisDrawnFragments",drawnFragments);
            check.addProperty("freshDebrisDrawRequired",expected.phase()==2);
            if(expected.phase()==2){
                long freshFrames=DebrisClient.drawnFrames()-phaseDrawnFramesBaseline,freshFragments=DebrisClient.drawnFragments()-phaseDrawnFragmentsBaseline;
                if(freshFrames<=0||freshFragments<=0)return;
                check.addProperty("debrisDrawnFramesAfterReceipt",freshFrames);check.addProperty("debrisDrawnFragmentsAfterReceipt",freshFragments);
            }
            check.add("debrisInitialRecipes",new Gson().toJsonTree(DebrisClient.evidence()));
            var verified=expected;var capturedSession=session;
            String capturedName="phyworks-replication-"+mc.getUser().getName().replaceAll("[^A-Za-z0-9_-]","_")+"-"+session+"-phase"+verified.phase()+".png";
            pending=true;screenshotStartedAt=System.currentTimeMillis();
            Screenshot.grab(mc.gameDirectory,capturedName,mc.getMainRenderTarget(),message->mc.execute(()->{
                if(finished||!pending||!Objects.equals(session,capturedSession)||expected!=verified)return;
                pending=false;screenshotStartedAt=0;
                try{
                    var path=mc.gameDirectory.toPath().resolve("screenshots").resolve(capturedName);
                    if(!Files.isRegularFile(path)||Files.size(path)==0)throw new IllegalStateException("Replication screenshot was not written: "+message.getString());
                    screenshots.put(verified.phase(),"screenshots/"+capturedName);checks.add(check);completed.add(verified.phase());
                    if(verified.phase()==3){screenshot=capturedName;writeResult(true,null);}
                    PhysicsNetworking.sendReplicationAck(new ReplicationAckPacket(session,verified.phase(),true,"received geometry, actual pose packets and server debris recipes verified; screenshot saved"));
                    expected=null;changed=System.currentTimeMillis();
                    if(verified.phase()==3){
                        finished=true;finishedAt=System.currentTimeMillis();
                        PhyWorks.LOGGER.info("PHYWORKS_REPLICATION_CLIENT_PASS session={} player={} phases={} dedicatedConnection=true exactNetworkPoses=true glErrors=0 shaders={} screenshot={}; client left open",session,mc.getUser().getName(),completed,shaders,path);
                    }else PhyWorks.LOGGER.info("PHYWORKS_REPLICATION_CLIENT_PHASE_PASS session={} phase={} screenshot={}",session,verified.phase(),path);
                }catch(Exception|LinkageError failure){fail(failure);}
            }));
        }catch(Exception|LinkageError failure){fail(failure);}
    }
    private static JsonArray verify(ReplicationCheckPacket packet){
        var fixtures=new JsonArray();
        for(var fixture:packet.fixtures()){
            var actual=AssimpDamageClient.debugTopology(fixture.position().asLong(),fixture.identity(),fixture.part());
            if(actual==null||actual.revision()<fixture.revision())return null;
            if(actual.revision()!=fixture.revision()||!actual.fragmentIds().equals(fixture.ids())||!actual.geometry().equals(fixture.geometry()))
                throw new IllegalStateException("Received topology differs at "+fixture.position()+": expected revision="+fixture.revision()+" ids="+fixture.ids()+" geometry="+fixture.geometry()+"; actual="+actual);
            Map<Integer,List<FragmentPosePacket>> received=new LinkedHashMap<>();
            for(var sample:fixture.samples()){
                var pose=AssimpDamageClient.debugPose(fixture.position().asLong(),fixture.identity(),fixture.part(),sample.id(),sample.tick());
                if(pose==null)return null;
                if(pose.revision()!=sample.revision()||!pose.state().equals(sample.state()))
                    throw new IllegalStateException("Received server pose differs: owner="+fixture.position()+" id="+sample.id()+" tick="+sample.tick());
                received.computeIfAbsent(sample.id(),ignored->new ArrayList<>()).add(pose);
            }
            boolean moved=false;
            for(var poses:received.values())if(poses.size()>=2)moved|=moved(poses.get(0).state(),poses.get(poses.size()-1).state());
            if(!fixture.ids().isEmpty()&&(!received.keySet().equals(fixture.ids())||!moved))
                throw new IllegalStateException("No actual moving pose evidence for fractured fixture "+fixture.position());
            var evidence=new JsonObject();evidence.addProperty("position",fixture.position().toShortString());evidence.addProperty("identity",fixture.identity().toString());
            evidence.addProperty("part",fixture.part());evidence.addProperty("revision",actual.revision());evidence.add("fragmentIds",new Gson().toJsonTree(actual.fragmentIds().stream().sorted().toList()));
            evidence.addProperty("triangles",actual.geometry().triangles());evidence.addProperty("geometryHash",actual.geometry().hash());
            evidence.addProperty("ordinaryPoseSamples",fixture.samples().size());evidence.addProperty("actualMotion",moved);evidence.addProperty("maximumPoseErrorM",0);
            evidence.add("samples",new Gson().toJsonTree(fixture.samples()));fixtures.add(evidence);
        }
        return fixtures;
    }
    private static boolean moved(BodyState first,BodyState last){
        var a=first.rotation();var b=last.rotation();double dot=Math.abs(a.x()*b.x()+a.y()*b.y()+a.z()*b.z()+a.w()*b.w());
        return first.position().subtract(last.position()).length()>.01||dot<.999;
    }
    private static void fail(Throwable failure){
        if(finished)return;finished=true;pending=false;screenshotStartedAt=0;PhyWorks.LOGGER.error("PHYWORKS_REPLICATION_CLIENT_FAIL",failure);
        try{writeResult(false,failure.toString());}catch(Exception writeFailure){PhyWorks.LOGGER.error("Cannot write replication client failure result",writeFailure);}
        if(session!=null&&expected!=null&&Minecraft.getInstance().getConnection()!=null)
            PhysicsNetworking.sendReplicationAck(new ReplicationAckPacket(session,expected.phase(),false,failure.toString().substring(0,Math.min(256,failure.toString().length()))));
    }
    private static void writeResult(boolean passed,String failure)throws java.io.IOException{
        var mc=Minecraft.getInstance();var result=new JsonObject();result.addProperty("passed",passed);result.addProperty("session",session==null?"":session.toString());
        result.addProperty("player",mc.getUser().getName());result.addProperty("playerId",mc.player==null?"":mc.player.getUUID().toString());
        result.addProperty("dedicatedConnection",mc.getSingleplayerServer()==null);result.addProperty("mode",ClientPerformance.modeLabel());result.add("checks",checks);
        result.add("screenshots",new Gson().toJsonTree(screenshots));
        if(screenshot!=null)result.addProperty("screenshot","screenshots/"+screenshot);if(failure!=null)result.addProperty("failure",failure);
        Files.writeString(mc.gameDirectory.toPath().resolve("phyworks-replication-client-result.json"),new GsonBuilder().setPrettyPrinting().create().toJson(result));
    }
    private ReplicationClientSmoke(){}
}
