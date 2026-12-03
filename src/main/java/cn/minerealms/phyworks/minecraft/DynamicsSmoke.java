package cn.minerealms.phyworks.minecraft;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.compat.assimploader.AssimpCollisionBridge;
import cn.minerealms.assimploader.collision.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.block.Blocks;
import java.util.*;

/** Opt-in real TaCZ-to-native-dynamics integration gate in an isolated server world. */
public final class DynamicsSmoke {
    private static BlockPos wood,can,blastWood,fallingWindow;private static String woodPart,canPart,glassPart;
    private static long started,changed,revision;private static int stage,initialPieces;private static Vector3 initialWood;
    private static final Map<Integer,BodyState> restoredPoses=new LinkedHashMap<>();
    public static void start(ServerLevel level){
        var p=level.getSharedSpawnPos();wood=new BlockPos(p.getX()+4,150,p.getZ()+4);can=wood.offset(4,0,0);
        started=changed=level.getGameTime();stage=0;
        for(int dz=-1;dz<=1;dz++)for(int dx=-1;dx<=1;dx++)level.setChunkForced((wood.getX()>>4)+dx,(wood.getZ()>>4)+dz,true);
        if("restore".equals(System.getProperty("phyworks.dynamicsSmokePhase"))){
            var owner=level.getBlockEntity(can);
            if(!(owner instanceof ModelInstanceIdentity identity))throw new IllegalStateException("No saved can owner");
            var entries=DamageWorldData.get(level).at(can,identity.modelInstanceId());
            if(entries.size()!=1||entries.get(0).fragmentPoses().size()<2)throw new IllegalStateException("No saved multiple fragment poses");
            restoredPoses.clear();restoredPoses.putAll(entries.get(0).fragmentPoses());revision=entries.get(0).revision();stage=10;
            PhyWorks.LOGGER.info("PHYWORKS_DYNAMICS_RESTORE_START poses={} revision={}",restoredPoses.size(),revision);return;
        }
        for(int z=-12;z<=12;z++)for(int x=-12;x<=12;x++)level.setBlock(wood.offset(x,-1,z),Blocks.STONE.defaultBlockState(),3);
        // Let loaded block entities finish registration before replacing an earlier test scene.
        stage=-1;
        ServerPhysics.performance(PerformanceMode.ULTRA);
        PhyWorks.LOGGER.info("PHYWORKS_DYNAMICS_START wood={} can={}",wood,can);
    }
    private static void place(ServerLevel level,BlockPos pos,String name){
        var block=BuiltInRegistries.BLOCK.get(ResourceLocation.tryParse("assimploader:showcase_physics_"+name));
        if(block==Blocks.AIR)throw new IllegalStateException("Missing physics fixture "+name);
        level.removeBlock(pos,false);level.setBlock(pos,block.defaultBlockState(),3);
    }
    private static String part(ServerLevel level,String name){
        var asset=MeshCollisionWorldData.get(level).asset(ResourceLocation.tryParse("assimpshowcase:showcase/physics_"+name));
        if(asset==null)return null;var mesh=asset.physicsMeshes().get(0);return "0:"+mesh.node()+"/"+mesh.mesh();
    }
    public static void tick(ServerLevel level){
        if(wood==null||level!=level.getServer().overworld())return;
        try{
            if(level.getGameTime()-started>1600)throw new IllegalStateException("Dynamics timeout stage "+stage+" fragments="+AssimpCollisionBridge.fragments(level,can,canPart));
            if(stage==-1){
                if(level.getGameTime()-started<20)return;
                place(level,wood,"wood_column");place(level,can,"can");stage=0;return;
            }
            if(!AssimpCollisionBridge.attached(level,wood)||!AssimpCollisionBridge.attached(level,can))return;
            if(woodPart==null){woodPart=part(level,"wood_column");canPart=part(level,"can");if(woodPart==null||canPart==null)return;}
            switch(stage){
                case 10->{
                    if(AssimpCollisionBridge.damageRevision(level,can,canPart)!=revision)return;
                    var poses=AssimpCollisionBridge.fragmentStates(level,can,canPart);
                    if(!poses.keySet().equals(restoredPoses.keySet()))throw new IllegalStateException("Saved component IDs changed");
                    for(var entry:poses.entrySet())if(entry.getValue().position().subtract(restoredPoses.get(entry.getKey()).position()).length()>.5)
                        throw new IllegalStateException("Restored component position changed unexpectedly: "+entry.getKey());
                    if(ServerPhysics.world(level).stats().nativeErrors()!=0)throw new IllegalStateException("Native errors on restore");
                    PhyWorks.LOGGER.info("PHYWORKS_DYNAMICS_RESTORE_PASS revision={} poses={} stableIds=true savedMotion=true nativeErrors=0",revision,poses.size());
                    wood=null;level.getServer().halt(false);
                }
                case 0->{shoot(level,wood,1.2,"9mm",400);next(level,1);}
                case 1->{
                    if(AssimpCollisionBridge.damageRevision(level,wood,woodPart)<1)return;
                    if(AssimpCollisionBridge.fragments(level,wood,woodPart)!=0)throw new IllegalStateException("Low energy wood shot fractured too early");
                    shoot(level,wood,1.4,"50bmg",850);next(level,2);
                }
                case 2->{
                    var pose=AssimpCollisionBridge.fragmentState(level,wood,woodPart);if(pose==null)return;
                    initialWood=pose.position();shoot(level,can,.17,"50bmg",850);next(level,3);
                }
                case 3->{
                    initialPieces=AssimpCollisionBridge.fragments(level,can,canPart);if(initialPieces<2)return;
                    revision=AssimpCollisionBridge.damageRevision(level,can,canPart);
                    PhyWorks.LOGGER.info("PHYWORKS_DYNAMICS_CAN_PASS .50BMG pieces={} revision={}",initialPieces,revision);next(level,4);
                }
                case 4->{
                    var states=AssimpCollisionBridge.fragmentStates(level,can,canPart);if(states.isEmpty())return;
                    // A hollow fragment's mass center can be empty. Aim at an actual triangle.
                    Vector3 origin=null;double bestEnergy=0;
                    for(var pose:states.values())for(int y=-5;y<=5;y++)for(int x=-5;x<=5;x++){
                        var center=pose.position();var from=center.add(new Vector3(x*.03,y*.04,-2));
                        var hit=AssimpCollisionBridge.raycast(level,from,from.add(new Vector3(0,0,4)));
                        if(hit.isEmpty()||!can.equals(AssimpCollisionBridge.position(level,hit.get().body())))continue;
                        var exact=AssimpCollisionBridge.exit(level,hit.get(),new Vector3(0,0,1),4);
                        if(exact==null||!exact.found())continue;
                        var result=cn.minerealms.phyworks.ballistics.ImpactSolver.solve(BallisticsData.projectile("tacz:50bmg",""),hit.get().material(),
                                new Vector3(0,0,850),hit.get().normal(),exact.thickness(),BallisticsData.settings());
                        double deposited=result.incomingEnergyJ()-result.remainingEnergyJ();
                        if(result.response()!=cn.minerealms.phyworks.ballistics.ImpactSolver.Response.RICOCHET&&deposited>bestEnergy){origin=from;bestEnergy=deposited;}
                    }
                    if(origin==null)return;
                    PhyWorks.LOGGER.info("PHYWORKS_DYNAMICS_RECURSIVE_TARGET depositedJ={}",bestEnergy);
                    long before=cn.minerealms.phyworks.compat.tacz.TaczPhysicsBridge.hits();
                    shoot(level,origin,"50bmg",850);
                    if(cn.minerealms.phyworks.compat.tacz.TaczPhysicsBridge.hits()<=before)throw new IllegalStateException("Exact moving triangle query and TaCZ trace disagree");
                    next(level,5);
                }
                case 5->{
                    if(level.getGameTime()-changed<40)return;
                    if(AssimpCollisionBridge.damageRevision(level,can,canPart)<=revision)throw new IllegalStateException("Moving fragments did not accept a subsequent real TaCZ shot");
                    if(AssimpCollisionBridge.fragments(level,can,canPart)<=initialPieces)throw new IllegalStateException("ULTRA subsequent hit did not fracture the moving piece");
                    next(level,6);
                }
                case 6->{
                    if(level.getGameTime()-changed<300)return;
                    var pose=AssimpCollisionBridge.fragmentState(level,wood,woodPart);
                    if(pose==null||pose.position().subtract(initialWood).length()<.1)throw new IllegalStateException("Wood fractured but did not move under gravity and actual bullet impulse: "+pose);
                    var world=ServerPhysics.world(level);if(world.stats().nativeErrors()!=0)throw new IllegalStateException("Native scene errors");
                    var identity=((ModelInstanceIdentity)level.getBlockEntity(can)).modelInstanceId();var saved=DamageWorldData.get(level).at(can,identity);
                    if(saved.isEmpty()||saved.get(0).fragmentPoses().size()<2)throw new IllegalStateException("Missing persistent multiple poses");
                    PhyWorks.LOGGER.info("PHYWORKS_DYNAMICS_PROJECTILE_PASS realTaCZ=true lowEnergyHole=true highEnergyFracture=true recursiveHit=true gravity=true poses={} stats={}",saved.get(0).fragmentPoses().size(),world.stats());
                    blastWood=wood.offset(8,0,0);place(level,blastWood,"wood_column");next(level,7);
                }
                case 7->{
                    if(!AssimpCollisionBridge.attached(level,blastWood))return;
                    level.explode(null,blastWood.getX()+.5,blastWood.getY()+.65,blastWood.getZ()-.2,4,net.minecraft.world.level.Level.ExplosionInteraction.NONE);
                    next(level,8);
                }
                case 8->{
                    int pieces=AssimpCollisionBridge.fragments(level,blastWood,woodPart);if(pieces<2)return;
                    PhyWorks.LOGGER.info("PHYWORKS_DYNAMICS_BLAST_PASS vanillaExplosion=true rigidPieces={}",pieces);
                    fallingWindow=wood.offset(8,5,8);place(level,fallingWindow,"window");next(level,20);
                }
                case 20->{
                    if(!AssimpCollisionBridge.attached(level,fallingWindow))return;
                    glassPart=part(level,"window");if(glassPart==null)return;
                    var from=new Vector3(fallingWindow.getX()+.5,fallingWindow.getY()+.8,fallingWindow.getZ()-2);
                    var hit=AssimpCollisionBridge.raycast(level,from,from.add(new Vector3(0,0,4))).orElseThrow();
                    if(!hit.part().equals(glassPart)||!AssimpCollisionBridge.applyLoad(level,hit,1,new Vector3(0,0,1),Vector3.ZERO,true))throw new IllegalStateException("Falling glass release failed");
                    next(level,21);
                }
                case 21->{
                    int pieces=AssimpCollisionBridge.fragments(level,fallingWindow,glassPart);if(pieces<2)return;
                    if(ServerPhysics.world(level).stats().nativeErrors()!=0)throw new IllegalStateException("Native errors during contact fracture");
                    PhyWorks.LOGGER.info("PHYWORKS_DYNAMICS_CONTACT_PASS releasedWithZeroImpulse=true gravityDrop=true collisionPieces={}",pieces);
                    PhyWorks.LOGGER.info("PHYWORKS_DYNAMICS_PASS realTaCZ=true recursiveHit=true gravity=true blast=true contactFracture=true nativeErrors=0 stats={}",ServerPhysics.world(level).stats());
                    wood=null;level.getServer().halt(false);
                }
            }
        }catch(Exception|LinkageError failure){PhyWorks.LOGGER.error("PHYWORKS_DYNAMICS_FAIL",failure);wood=null;level.getServer().halt(false);}
    }
    private static void next(ServerLevel level,int next){stage=next;changed=level.getGameTime();}
    private static void shoot(ServerLevel level,BlockPos pos,double y,String ammo,double speed){shoot(level,new Vector3(pos.getX()+.5,pos.getY()+y,pos.getZ()-2),ammo,speed);}
    static void shoot(ServerLevel level,Vector3 from,String ammo,double speed){
        var entity=BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.tryParse("tacz:bullet")).create(level);
        if(!(entity instanceof Projectile bullet))throw new IllegalStateException("Missing real TaCZ bullet");
        try{var field=entity.getClass().getDeclaredField("ammoId");field.setAccessible(true);field.set(entity,ResourceLocation.tryParse("tacz:"+ammo));}
        catch(ReflectiveOperationException failure){throw new IllegalStateException("TaCZ ammo test field changed",failure);}
        bullet.setPos(from.x(),from.y(),from.z());bullet.setDeltaMovement(0,0,speed/20);bullet.tick();bullet.discard();
    }
    private DynamicsSmoke(){}
}
