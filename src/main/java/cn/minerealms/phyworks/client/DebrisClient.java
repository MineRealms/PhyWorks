package cn.minerealms.phyworks.client;

import cn.minerealms.phyworks.api.Vector3;
import cn.minerealms.phyworks.core.*;
import cn.minerealms.phyworks.network.DebrisBurstPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Server-directed, disposable local fragments. No client-to-server physics or damage messages. */
public final class DebrisClient {
    static final class Visual {
        final DebrisBurstPacket burst;final DebrisDynamics.Particle particle;final long bornTick;
        double accumulator;long lastNanos;
        Visual(DebrisBurstPacket burst,DebrisRecipe.Fragment fragment,long now){this.burst=burst;particle=new DebrisDynamics.Particle(fragment);bornTick=burst.serverTick();lastNanos=now;}
    }
    private record Key(long tick,long seed,Vector3 point){}
    private static final List<Visual> ACTIVE=new ArrayList<>();
    private static final Set<Key> SEEN=new LinkedHashSet<>();
    public record BurstEvidence(long tick,long seed,String kind,int count,int initialStateHash){}
    private static final Deque<BurstEvidence> EVIDENCE=new ArrayDeque<>(128);
    private static ClientLevel world;
    private static int cursor;
    private static long bursts,spawned,steps,movingSteps,drawnFrames,drawnFragments;
    static List<Visual> visuals(){return ACTIVE;}
    public static long bursts(){return bursts;}
    public static long spawned(){return spawned;}
    public static long movingSteps(){return movingSteps;}
    public static long drawnFrames(){return drawnFrames;}
    public static long drawnFragments(){return drawnFragments;}
    static void submittedDraw(int fragments){if(fragments>0){drawnFrames++;drawnFragments+=fragments;}}
    public static int active(){return ACTIVE.size();}
    public static List<BurstEvidence> evidence(){return List.copyOf(EVIDENCE);}

    public static void receive(DebrisBurstPacket packet){
        tick();var mc=Minecraft.getInstance();
        if(world==null||mc.player==null||!world.dimension().location().equals(packet.dimension())
                ||packet.serverTick()>world.getGameTime()+40||packet.expired(world.getGameTime())
                ||world.getGameTime()-packet.serverTick()>20||mc.player.distanceToSqr(packet.entry().x(),packet.entry().y(),packet.entry().z())>96*96)return;
        Key key=new Key(packet.serverTick(),packet.seed(),packet.entry());if(!SEEN.add(key))return;
        if(SEEN.size()>256)SEEN.remove(SEEN.iterator().next());bursts++;
        int divisor=divisor(),limit=Math.min(512,ClientPerformance.debrisMaxFragments()/divisor);
        if(ClientPerformance.debrisLifetimeSeconds()<=0||limit==0)return;
        long now=System.nanoTime();var recipe=DebrisRecipe.expand(packet);
        if(EVIDENCE.size()==128)EVIDENCE.removeFirst();
        EVIDENCE.addLast(new BurstEvidence(packet.serverTick(),packet.seed(),packet.kind().name(),packet.count(),recipe.hashCode()));
        if(Boolean.getBoolean("phyworks.clientSmoke")||Boolean.getBoolean("phyworks.clientReplicationSmoke"))
            cn.minerealms.phyworks.PhyWorks.LOGGER.info("PHYWORKS_DEBRIS_RECIPE player={} seed={} tick={} kind={} count={} initialStateHash={}",mc.getUser().getName(),packet.seed(),packet.serverTick(),packet.kind(),packet.count(),recipe.hashCode());
        for(var fragment:recipe)if(fragment.id()%divisor==0&&ACTIVE.size()<limit){
            ACTIVE.add(new Visual(packet,fragment,now));spawned++;
        }
        accents(packet,divisor);
    }
    public static void tick(){
        ClientPerformance.tick();var current=Minecraft.getInstance().level;
        if(current!=world){world=current;ACTIVE.clear();SEEN.clear();EVIDENCE.clear();cursor=0;bursts=spawned=steps=movingSteps=drawnFrames=drawnFragments=0;}
        if(world==null)return;
        long tick=world.getGameTime();int localTicks=(int)Math.ceil(ClientPerformance.debrisLifetimeSeconds()*20);
        var player=Minecraft.getInstance().player;
        ACTIVE.removeIf(v->tick-v.bornTick>=Math.min(localTicks,v.burst.lifetimeTicks())
                ||player==null||player.distanceToSqr(v.particle.position.x(),v.particle.position.y(),v.particle.position.z())>96*96
                ||!world.hasChunkAt(BlockPos.containing(v.particle.position.x(),v.particle.position.y(),v.particle.position.z())));
        int maximum=ClientPerformance.debrisMaxFragments()/divisor();
        if(ACTIVE.size()>maximum)ACTIVE.subList(maximum,ACTIVE.size()).clear();
    }
    static void advance(long nanos){
        tick();if(world==null||ACTIVE.isEmpty())return;
        boolean paused=Minecraft.getInstance().isPaused();
        for(var v:ACTIVE){double elapsed=Math.max(0,Math.min(.1,(nanos-v.lastNanos)*1e-9));v.lastNanos=nanos;
            if(!paused&&!v.particle.sleeping)v.accumulator=Math.min(.1,v.accumulator+elapsed);}
        if(paused)return;
        int budget=ClientPerformance.debrisStepBudget(),idle=0;
        while(budget>0&&!ACTIVE.isEmpty()&&idle<ACTIVE.size()){
            if(cursor>=ACTIVE.size())cursor=0;Visual v=ACTIVE.get(cursor++);
            if(v.accumulator+1e-12<DebrisDynamics.STEP||v.particle.sleeping){idle++;continue;}
            idle=0;v.accumulator-=DebrisDynamics.STEP;Vector3 before=v.particle.position;
            v.particle.step(v.burst.kind(),DebrisClient::trace);steps++;budget--;
            if(v.particle.position.subtract(before).length()>1e-7)movingSteps++;
        }
    }
    private static DebrisDynamics.Hit trace(Vector3 from,Vector3 to){
        if(!world.hasChunkAt(BlockPos.containing(to.x(),to.y(),to.z())))return new DebrisDynamics.Hit(from,new Vector3(0,1,0));
        var hit=world.clip(new ClipContext(new Vec3(from.x(),from.y(),from.z()),new Vec3(to.x(),to.y(),to.z()),
                ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,Minecraft.getInstance().player));
        if(hit.getType()==HitResult.Type.MISS)return null;var p=hit.getLocation();var n=hit.getDirection().getNormal();
        return new DebrisDynamics.Hit(new Vector3(p.x,p.y,p.z),new Vector3(n.getX(),n.getY(),n.getZ()));
    }
    private static int divisor(){return switch(ClientPerformance.effects()){case FULL->1;case REDUCED->4;case MINIMAL->16;};}
    private static void accents(DebrisBurstPacket p,int divisor){
        int count=Math.max(1,Math.min(6,p.count()/4)/divisor);var point=p.entry();
        if(p.kind()==DebrisBurstPacket.Kind.METAL){
            if(p.heatKelvin()<750)return;
            for(int i=0;i<count;i++)world.addParticle(ParticleTypes.CRIT,point.x(),point.y(),point.z(),-p.direction().x()*.05,.04,-p.direction().z()*.05);
            if(p.heatKelvin()>1400&&divisor==1)world.addParticle(ParticleTypes.SMOKE,point.x(),point.y(),point.z(),0,.01,0);
        }else if(p.kind()==DebrisBurstPacket.Kind.WOOD||p.kind()==DebrisBurstPacket.Kind.STONE){
            var state=p.kind()==DebrisBurstPacket.Kind.WOOD?Blocks.OAK_PLANKS.defaultBlockState():Blocks.GRAY_CONCRETE.defaultBlockState();
            for(int i=0;i<count;i++)world.addParticle(new BlockParticleOption(ParticleTypes.BLOCK,state),point.x(),point.y(),point.z(),0,.025,0);
        }
    }
    private DebrisClient(){}
}
