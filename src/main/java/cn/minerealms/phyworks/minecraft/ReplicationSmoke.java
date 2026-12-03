package cn.minerealms.phyworks.minecraft;

import cn.minerealms.assimploader.collision.MeshCollisionWorldData;
import cn.minerealms.assimploader.collision.ModelInstanceIdentity;
import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.compat.assimploader.AssimpCollisionBridge;
import cn.minerealms.phyworks.compat.tacz.TaczPhysicsBridge;
import cn.minerealms.phyworks.geometry.DamageMeshCodec;
import cn.minerealms.phyworks.network.*;
import com.google.gson.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.fml.loading.FMLPaths;
import java.nio.file.*;
import java.util.*;

/** Real dedicated server verification. No synthetic geometry, pose injection, or test impulses. */
public final class ReplicationSmoke {
    private static final boolean ENABLED=Boolean.getBoolean("phyworks.replicationSmoke");
    private static final BlockPos WOOD=new BlockPos(8,180,8),CAN=WOOD.offset(4,0,0),BOTTLE=WOOD.offset(2,0,0);
    private record PoseKey(BlockPos position,UUID identity,String part,int id){}
    private static final class Track {FragmentPosePacket first,latest;}
    private static final Map<UUID,Map<PoseKey,Track>> SENT=new LinkedHashMap<>();
    private static final Map<UUID,List<ReplicationCheckPacket.DebrisSample>> SENT_DEBRIS=new LinkedHashMap<>();
    private static final Map<Integer,Set<UUID>> ACKS=new LinkedHashMap<>();
    private static final Map<BlockPos,Long> REVISIONS=new HashMap<>(),REVISION_CHANGED=new HashMap<>();
    private static final JsonArray checks=new JsonArray();
    private static List<UUID> participants=List.of();
    private static UUID session;
    private static String woodPart,canPart,bottlePart;
    private static int stage,expectedPhase;
    private static long changed,started,watchingSince;
    private static boolean running;

    public static boolean enabled(){return ENABLED;}

    public static void start(ServerLevel level){
        if(!ENABLED)return;
        if(!level.getServer().isDedicatedServer())throw new IllegalStateException("Replication smoke requires a dedicated server");
        if(!ServerPhysics.available())throw new IllegalStateException(ServerPhysics.status());
        participants=List.of();SENT.clear();SENT_DEBRIS.clear();ACKS.clear();REVISIONS.clear();REVISION_CHANGED.clear();checks.asList().clear();
        session=UUID.randomUUID();stage=expectedPhase=0;woodPart=canPart=bottlePart=null;watchingSince=0;running=true;
        started=changed=System.currentTimeMillis();
        for(int dz=-1;dz<=1;dz++)for(int dx=-1;dx<=1;dx++)level.setChunkForced((WOOD.getX()>>4)+dx,(WOOD.getZ()>>4)+dz,true);
        level.setDayTime(6000);level.setWeatherParameters(60000,0,false,false);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,level.getServer());
        for(int z=-12;z<=12;z++)for(int x=-12;x<=12;x++){
            level.setBlock(WOOD.offset(x,-1,z),((x+z)&1)==0?Blocks.SMOOTH_STONE.defaultBlockState():Blocks.POLISHED_ANDESITE.defaultBlockState(),3);
            for(int y=0;y<=6;y++)level.setBlock(WOOD.offset(x,y,z),Blocks.AIR.defaultBlockState(),3);
        }
        place(level,WOOD,"wood_column");place(level,CAN,"can");place(level,BOTTLE,"fine_glass_bottle");ServerPhysics.performance(PerformanceMode.ULTRA);
        String[] fine={"street_lamp","drink_can","pine_slat","glass_pane","steel_plate","glass_bottle"};
        for(int i=0;i<fine.length;i++)place(level,WOOD.offset(i*2-3,0,4),"fine_"+fine[i]);
        PhyWorks.LOGGER.info("PHYWORKS_REPLICATION_READY session={} wood={} can={} waitingForDistinctClients=2",session,WOOD,CAN);
    }
    private static void place(ServerLevel level,BlockPos pos,String fixture){
        var block=BuiltInRegistries.BLOCK.get(ResourceLocation.tryParse("assimploader:showcase_physics_"+fixture));
        if(block==Blocks.AIR)throw new IllegalStateException("Missing real fixture "+fixture);
        level.removeBlock(pos,false);level.setBlock(pos,block.defaultBlockState(),3);
    }
    private static String part(ServerLevel level,String fixture){
        var asset=MeshCollisionWorldData.get(level).asset(ResourceLocation.tryParse("assimpshowcase:showcase/physics_"+fixture));
        if(asset==null||asset.physicsMeshes().isEmpty())return null;
        var mesh=asset.physicsMeshes().get(0);return "0:"+mesh.node()+"/"+mesh.mesh();
    }
    public static void tick(ServerLevel level){
        if(!ENABLED||!running||level!=level.getServer().overworld())return;
        try{
            long now=System.currentTimeMillis();
            // Shader compilation and a second Gradle client can outlast a gameplay phase.
            if(stage==0?now-started>900_000:now-changed>180_000)
                throw new IllegalStateException("Replication timeout stage="+stage+" clients="+participants.size()+" acknowledgements="+ACKS);
            if(ServerPhysics.performance()!=PerformanceMode.ULTRA)throw new IllegalStateException("Server mode changed during replication verification");
            if(ServerPhysics.world(level).stats().nativeErrors()!=0)throw new IllegalStateException("Native physics error during replication");
            if(stage==0){
                var players=level.players().stream().filter(PhysicsNetworking::supportsDamage).sorted(Comparator.comparing(p->p.getUUID().toString())).limit(2).toList();
                if(players.size()!=2)return;
                participants=players.stream().map(ServerPlayer::getUUID).toList();
                for(int i=0;i<players.size();i++){
                    var player=players.get(i);player.setGameMode(GameType.CREATIVE);
                    player.connection.teleport(10+i,181,1,0,8);player.getAbilities().flying=true;player.onUpdateAbilities();
                    SENT.put(player.getUUID(),new LinkedHashMap<>());SENT_DEBRIS.put(player.getUUID(),new ArrayList<>());PhysicsNetworking.sendPerformance(player,PerformanceMode.ULTRA);
                }
                PhyWorks.LOGGER.info("PHYWORKS_REPLICATION_CLIENTS session={} players={}",session,players.stream().map(p->p.getGameProfile().getName()+":"+p.getUUID()).toList());
                next(1);return;
            }
            var players=players(level);if(players.size()!=2)throw new IllegalStateException("A replication participant disconnected");
            if(!watching(level,players)){watchingSince=0;return;}
            if(watchingSince==0)watchingSince=level.getGameTime();
            if(!AssimpCollisionBridge.attached(level,WOOD)||!AssimpCollisionBridge.attached(level,CAN)||!AssimpCollisionBridge.attached(level,BOTTLE))return;
            if(woodPart==null){woodPart=part(level,"wood_column");canPart=part(level,"can");bottlePart=part(level,"fine_glass_bottle");if(woodPart==null||canPart==null||bottlePart==null)return;}
            observeRevision(level,WOOD,woodPart);observeRevision(level,CAN,canPart);observeRevision(level,BOTTLE,bottlePart);
            switch(stage){
                case 1->{if(level.getGameTime()-watchingSince>=40){shoot(level,WOOD,1.2,"9mm",400);next(2);}}
                case 2->{
                    if(AssimpCollisionBridge.damageRevision(level,WOOD,woodPart)<1)return;
                    if(AssimpCollisionBridge.fragments(level,WOOD,woodPart)!=0)throw new IllegalStateException("9mm unexpectedly fractured the wood fixture");
                    expect(level,players,1,List.of(WOOD));next(3);
                }
                case 3->{if(acknowledged(1)){shoot(level,WOOD,.65,"50bmg",850);next(4);}}
                case 4->{
                    if(AssimpCollisionBridge.fragments(level,WOOD,woodPart)<2||!stableTopology(level,WOOD,20)||!ready(level,WOOD,woodPart))return;
                    expect(level,players,2,List.of(WOOD));next(5);
                }
                case 5->{if(acknowledged(2)){shoot(level,CAN,.17,"50bmg",850);shoot(level,BOTTLE,.08,"50bmg",850);next(6);}}
                case 6->{
                    if(AssimpCollisionBridge.fragments(level,CAN,canPart)<1||AssimpCollisionBridge.damageRevision(level,CAN,canPart)<2
                            ||AssimpCollisionBridge.fragments(level,BOTTLE,bottlePart)<2
                            ||!stableTopology(level,WOOD,60)||!stableTopology(level,CAN,60)||!stableTopology(level,BOTTLE,60)
                            ||!ready(level,WOOD,woodPart)||!ready(level,CAN,canPart)||!ready(level,BOTTLE,bottlePart)
                            ||!resting(level,WOOD,woodPart)||!resting(level,CAN,canPart)||!resting(level,BOTTLE,bottlePart))return;
                    verifyCanPassage(level);
                    expect(level,players,3,List.of(CAN,BOTTLE));next(7);
                }
                case 7->{
                    if(!acknowledged(3))return;
                    running=false;writeResult(true,null);
                    PhyWorks.LOGGER.info("PHYWORKS_REPLICATION_PASS session={} clients=2 realTaCZ=true lowEnergyHole=true woodFracture=true canPenetrationAndMotion=true glassBottleFracture=true stableIds=true exactNetworkPoses=true resting=true nativeErrors=0; server and clients left open",session);
                }
            }
        }catch(Exception|LinkageError failure){fail(failure);}
    }
    private static List<ServerPlayer> players(ServerLevel level){return participants.stream().map(id->level.getServer().getPlayerList().getPlayer(id)).filter(Objects::nonNull).filter(p->p.serverLevel()==level).toList();}
    private static boolean watching(ServerLevel level,List<ServerPlayer> players){
        for(var position:List.of(WOOD,CAN,BOTTLE)){
            var watchers=level.getChunkSource().chunkMap.getPlayers(new ChunkPos(position),false);
            if(!watchers.containsAll(players))return false;
        }
        return true;
    }
    private static void shoot(ServerLevel level,BlockPos pos,double height,String ammo,double speed){
        long before=TaczPhysicsBridge.hits();DynamicsSmoke.shoot(level,new Vector3(pos.getX()+.5,pos.getY()+height,pos.getZ()-2),ammo,speed);
        if(TaczPhysicsBridge.hits()<=before)throw new IllegalStateException("Real TaCZ "+ammo+" did not hit fixture "+pos);
        PhyWorks.LOGGER.info("PHYWORKS_REPLICATION_SHOT session={} ammo={} owner={} height={} actualTaCZHits={}",session,ammo,pos,height,TaczPhysicsBridge.hits()-before);
    }
    private static void observeRevision(ServerLevel level,BlockPos position,String part){
        long revision=AssimpCollisionBridge.damageRevision(level,position,part);
        if(!Objects.equals(REVISIONS.put(position,revision),revision))REVISION_CHANGED.put(position,level.getGameTime());
    }
    private static boolean stableTopology(ServerLevel level,BlockPos position,int ticks){return level.getGameTime()-REVISION_CHANGED.getOrDefault(position,level.getGameTime())>=ticks;}
    private static void verifyCanPassage(ServerLevel level){
        UUID identity=((ModelInstanceIdentity)level.getBlockEntity(CAN)).modelInstanceId();
        var saved=DamageWorldData.get(level).at(CAN,identity).stream().filter(entry->entry.part().equals(canPart)).findFirst().orElseThrow();
        var decoded=DamageMeshCodec.decode(saved.encoded());var pieces=new ArrayList<cn.minerealms.phyworks.geometry.SolidGeometry.Mesh>();
        pieces.add(decoded.topology());decoded.fragments().forEach(piece->pieces.add(piece.topology()));
        for(var piece:pieces)if(piece.triangleCount()>0)try(var query=cn.minerealms.phyworks.geometry.FrozenGeometry.mesh(piece.vertices(),piece.triangles())){
            if(query.raycast(new Vector3(0,.17,-.2),new Vector3(0,0,1),.4).isPresent())
                throw new IllegalStateException("Metal can source-space wall still blocks the real TaCZ passage");
        }
    }
    private static boolean resting(ServerLevel level,BlockPos position,String part){
        var poses=AssimpCollisionBridge.fragmentStates(level,position,part);
        return !poses.isEmpty()&&poses.values().stream().allMatch(p->p.sleeping()||p.velocity().length()<.2&&p.angularVelocity().length()<.5);
    }
    private static boolean ready(ServerLevel level,BlockPos position,String part){
        var owner=(ModelInstanceIdentity)level.getBlockEntity(position);var ids=AssimpCollisionBridge.fragmentStates(level,position,part).keySet();
        long revision=AssimpCollisionBridge.damageRevision(level,position,part);
        for(UUID player:participants){
            boolean moved=false;
            for(int id:ids){
                var track=SENT.get(player).get(new PoseKey(position,owner.modelInstanceId(),part,id));
                if(track==null||track.latest.revision()!=revision||level.getGameTime()-track.latest.tick()>25)return false;
                moved|=moved(track.first.state(),track.latest.state());
            }
            if(!moved)return false;
        }
        return !ids.isEmpty();
    }
    public static boolean moved(BodyState first,BodyState last){
        var a=first.rotation();var b=last.rotation();double dot=Math.abs(a.x()*b.x()+a.y()*b.y()+a.z()*b.z()+a.w()*b.w());
        return first.position().subtract(last.position()).length()>.01||dot<.999;
    }
    /** Observes only packets sent by the ordinary chunk-tracking replication path. */
    public static void sentPose(ServerPlayer player,FragmentPosePacket packet){
        if(!ENABLED||!running)return;var sent=SENT.get(player.getUUID());if(sent==null||!List.of(WOOD,CAN,BOTTLE).contains(packet.owner()))return;
        var key=new PoseKey(packet.owner(),packet.identity(),packet.part(),packet.fragmentId());
        if(!sent.containsKey(key)&&sent.size()>=128)return;
        var track=sent.computeIfAbsent(key,ignored->new Track());if(track.first==null)track.first=packet;track.latest=packet;
    }
    public static void sentDebris(ServerPlayer player,DebrisBurstPacket packet){
        if(!ENABLED||!running)return;
        var samples=SENT_DEBRIS.get(player.getUUID());
        if(samples!=null&&samples.size()<32)samples.add(ReplicationCheckPacket.DebrisSample.of(packet));
    }
    private static void expect(ServerLevel level,List<ServerPlayer> players,int phase,List<BlockPos> positions){
        expectedPhase=phase;ACKS.put(phase,new LinkedHashSet<>());
        for(var player:players){
            List<ReplicationCheckPacket.Fixture> fixtures=new ArrayList<>();
            for(var position:positions){
                String part=position.equals(WOOD)?woodPart:position.equals(CAN)?canPart:bottlePart;UUID identity=((ModelInstanceIdentity)level.getBlockEntity(position)).modelInstanceId();
                var saved=DamageWorldData.get(level).at(position,identity).stream().filter(e->e.part().equals(part)).findFirst().orElseThrow();
                var decoded=DamageMeshCodec.decode(saved.encoded());Set<Integer> ids=new TreeSet<>();List<ReplicationCheckPacket.Sample> samples=new ArrayList<>();
                for(var fragment:decoded.fragments()){
                    ids.add(fragment.id());var track=SENT.get(player.getUUID()).get(new PoseKey(position,identity,part,fragment.id()));
                    if(track==null)throw new IllegalStateException("No ordinary pose sent for expected fragment "+fragment.id());
                    samples.add(ReplicationCheckPacket.Sample.of(track.first));
                    if(track.latest.tick()!=track.first.tick())samples.add(ReplicationCheckPacket.Sample.of(track.latest));
                }
                fixtures.add(new ReplicationCheckPacket.Fixture(position,identity,part,saved.revision(),ids,ReplicationCheckPacket.geometry(decoded.surface(),decoded.fragments()),samples));
            }
            var debris=SENT_DEBRIS.get(player.getUUID());
            if(debris.isEmpty())throw new IllegalStateException("No ordinary debris recipe sent to "+player.getGameProfile().getName());
            var packet=new ReplicationCheckPacket(session,phase,fixtures,debris);PhysicsNetworking.sendReplicationCheck(player,packet);
            var check=new JsonObject();check.addProperty("phase",phase);check.addProperty("player",player.getUUID().toString());
            check.add("expected",new Gson().toJsonTree(packet));checks.add(check);
            PhyWorks.LOGGER.info("PHYWORKS_REPLICATION_EXPECT session={} phase={} player={} fixtures={}",session,phase,player.getGameProfile().getName(),fixtures.stream().map(f->f.position()+" revision="+f.revision()+" ids="+f.ids()+" triangles="+f.geometry().triangles()+" hash="+f.geometry().hash()+" actualSentPoseSamples="+f.samples().size()).toList());
        }
    }
    public static void ack(ServerPlayer player,ReplicationAckPacket packet){
        if(!ENABLED||!running||!Objects.equals(session,packet.session())||packet.phase()!=expectedPhase||!participants.contains(player.getUUID()))return;
        if(!packet.passed()){fail(new IllegalStateException("Client "+player.getGameProfile().getName()+" rejected phase "+packet.phase()+": "+packet.detail()));return;}
        if(ACKS.get(packet.phase()).add(player.getUUID()))PhyWorks.LOGGER.info("PHYWORKS_REPLICATION_ACK session={} phase={} player={} actualClientStateVerified=true detail={}",session,packet.phase(),player.getGameProfile().getName(),packet.detail());
    }
    private static boolean acknowledged(int phase){return ACKS.getOrDefault(phase,Set.of()).containsAll(participants);}
    private static void next(int next){stage=next;changed=System.currentTimeMillis();}
    public static void fail(Throwable failure){
        if(!ENABLED)return;running=false;writeResult(false,failure.toString());PhyWorks.LOGGER.error("PHYWORKS_REPLICATION_FAIL stage="+stage,failure);
    }
    private static void writeResult(boolean passed,String failure){
        var result=new JsonObject();result.addProperty("passed",passed);result.addProperty("session",session==null?"":session.toString());result.addProperty("stage",stage);
        result.addProperty("dedicatedServer",true);result.addProperty("mode","ULTRA");result.add("participants",new Gson().toJsonTree(participants));result.add("checks",checks);
        result.add("acknowledgements",new Gson().toJsonTree(ACKS));if(failure!=null)result.addProperty("failure",failure);
        try{Files.writeString(FMLPaths.GAMEDIR.get().resolve("phyworks-replication-server-result.json"),new GsonBuilder().setPrettyPrinting().create().toJson(result));}
        catch(Exception writeFailure){PhyWorks.LOGGER.error("Cannot write replication server result",writeFailure);}
    }
    private ReplicationSmoke(){}
}
