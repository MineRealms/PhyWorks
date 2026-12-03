package cn.minerealms.phyworks.minecraft;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.compat.assimploader.AssimpCollisionBridge;
import cn.minerealms.assimploader.collision.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import java.util.*;

/** Isolated metric-fixture integration checks using real TaCZ projectile ticks. */
public final class FineScaleSmoke {
    private record Target(String name,String ammo,double speed,double height,int minimumPieces){}
    private static final Target[] TARGETS={new Target("drink_can","9mm",400,.061,1),
            new Target("pine_slat","556x45",920,.5,2),new Target("glass_pane","9mm",400,.175,2),
            new Target("steel_plate","50bmg",850,.125,1),new Target("glass_bottle","50bmg",850,.08,2)};
    private static final BlockPos BASE=new BlockPos(8,160,8);
    private static long started,shotAt;private static int index=-1;private static boolean placed,fired;
    private static String part;private static final List<String> results=new ArrayList<>();
    private static boolean stopPlaced,stopShot,stopPassed;private static String stopPart;private static Vector3 stopFrom;private static double stopDistance;
    public static void start(ServerLevel level){
        started=level.getGameTime();index=0;placed=fired=false;part=null;results.clear();
        stopPlaced=stopShot=stopPassed=false;stopPart=null;
        ServerPhysics.performance(PerformanceMode.NORMAL);
        for(int z=-1;z<=1;z++)for(int x=-1;x<=1;x++)level.setChunkForced(x,z,true);
        for(int z=3;z<=13;z++)for(int x=3;x<=28;x++)level.setBlock(new BlockPos(x,159,z),Blocks.SMOOTH_STONE.defaultBlockState(),3);
        PhyWorks.LOGGER.info("PHYWORKS_FINE_START metric=true base={}",BASE);
    }
    public static void tick(ServerLevel level){
        if(index<0||level!=level.getServer().overworld())return;
        try{
            if(level.getGameTime()-started>1200)throw new IllegalStateException("Fine fixture timeout index="+index+" part="+part);
            if(level.getGameTime()-started<20)return;
            if(!stopPassed){verifyNormalStop(level);return;}
            var t=TARGETS[index];var pos=BASE.offset(index*4,0,0);
            if(!placed){
                var block=BuiltInRegistries.BLOCK.get(ResourceLocation.tryParse("assimploader:showcase_physics_fine_"+t.name()));
                if(block==Blocks.AIR)throw new IllegalStateException("Missing fine fixture "+t.name());
                level.removeBlock(pos,false);level.setBlock(pos,block.defaultBlockState(),3);placed=true;return;
            }
            if(!AssimpCollisionBridge.attached(level,pos))return;
            if(part==null){
                var asset=MeshCollisionWorldData.get(level).asset(ResourceLocation.tryParse("assimpshowcase:showcase/physics_fine_"+t.name()));
                if(asset==null)return;var mesh=asset.physicsMeshes().get(0);part="0:"+mesh.node()+"/"+mesh.mesh();
            }
            if(!fired){
                long before=cn.minerealms.phyworks.compat.tacz.TaczPhysicsBridge.hits();
                DynamicsSmoke.shoot(level,new Vector3(pos.getX()+.5,pos.getY()+t.height(),pos.getZ()-2),t.ammo(),t.speed());
                if(cn.minerealms.phyworks.compat.tacz.TaczPhysicsBridge.hits()==before)throw new IllegalStateException("Real TaCZ missed fine fixture "+t.name());
                shotAt=level.getGameTime();fired=true;return;
            }
            if(AssimpCollisionBridge.damageRevision(level,pos,part)==0||level.getGameTime()-shotAt<30)return;
            if(t.name().equals("drink_can")&&AssimpCollisionBridge.damageRevision(level,pos,part)<2)
                throw new IllegalStateException("Queued second can wall was lost when the first wall released the body");
            if(t.name().equals("drink_can"))verifyCanPassage(level,pos,t.height());
            var poses=AssimpCollisionBridge.fragmentStates(level,pos,part);
            if(poses.size()<t.minimumPieces())throw new IllegalStateException("Fine fixture "+t.name()+" expected >="+t.minimumPieces()+" pieces, got "+poses.size());
            for(var pose:poses.values())if(pose.velocity().length()>200||pose.angularVelocity().length()>10000)
                throw new IllegalStateException("Unbounded fine-fixture motion "+t.name()+": "+pose);
            String result=t.name()+": pieces="+poses.size()+", revision="+AssimpCollisionBridge.damageRevision(level,pos,part);
            results.add(result);PhyWorks.LOGGER.info("PHYWORKS_FINE_CASE_PASS {}",result);
            if(++index==TARGETS.length){
                if(ServerPhysics.world(level).stats().nativeErrors()!=0)throw new IllegalStateException("Native errors in metric fixtures");
                PhyWorks.LOGGER.info("PHYWORKS_FINE_PASS realTaCZ=true cases={} nativeErrors=0 results={}",results.size(),results);index=-1;level.getServer().halt(false);
            }else{placed=fired=false;part=null;}
        }catch(RuntimeException|LinkageError failure){index=-1;PhyWorks.LOGGER.error("PHYWORKS_FINE_FAIL",failure);level.getServer().halt(false);}
    }
    private static void verifyCanPassage(ServerLevel level,BlockPos pos,double height){
        UUID identity=((ModelInstanceIdentity)level.getBlockEntity(pos)).modelInstanceId();
        var saved=DamageWorldData.get(level).at(pos,identity).stream().filter(entry->entry.part().equals(part)).findFirst().orElseThrow();
        var decoded=cn.minerealms.phyworks.geometry.DamageMeshCodec.decode(saved.encoded());
        List<cn.minerealms.phyworks.geometry.SolidGeometry.Mesh> pieces=new ArrayList<>();pieces.add(decoded.topology());
        decoded.fragments().forEach(piece->pieces.add(piece.topology()));
        for(var piece:pieces)if(piece.triangleCount()>0)try(var query=cn.minerealms.phyworks.geometry.FrozenGeometry.mesh(piece.vertices(),piece.triangles())){
            if(query.raycast(new Vector3(0,height,-.1),new Vector3(0,0,1),.2).isPresent())
                throw new IllegalStateException("Can revision changed but an original-space wall still blocks the bullet passage");
        }
    }
    private static void verifyNormalStop(ServerLevel level){
        var pos=BASE.offset(-4,0,0);
        if(!stopPlaced){
            var block=BuiltInRegistries.BLOCK.get(ResourceLocation.tryParse("assimploader:showcase_physics_steel_plate"));
            if(block==Blocks.AIR)throw new IllegalStateException("Missing steel stop fixture");
            level.removeBlock(pos,false);level.setBlock(pos,block.defaultBlockState(),3);stopPlaced=true;return;
        }
        if(!AssimpCollisionBridge.attached(level,pos))return;
        if(stopPart==null){
            var asset=MeshCollisionWorldData.get(level).asset(ResourceLocation.tryParse("assimpshowcase:showcase/physics_steel_plate"));
            if(asset==null)return;var mesh=asset.physicsMeshes().get(0);stopPart="0:"+mesh.node()+"/"+mesh.mesh();
        }
        if(!stopShot){
            stopFrom=new Vector3(pos.getX()+.5,pos.getY()+.8,pos.getZ()-2);
            var hit=AssimpCollisionBridge.raycast(level,stopFrom,stopFrom.add(new Vector3(0,0,4))).orElseThrow();stopDistance=hit.distance();
            var exit=AssimpCollisionBridge.exit(level,hit,new Vector3(0,0,1),4);
            var response=cn.minerealms.phyworks.ballistics.ImpactSolver.solve(BallisticsData.projectile("tacz:9mm",""),hit.material(),
                    new Vector3(0,0,200),hit.normal(),exit.thickness(),BallisticsData.settings());
            if(response.response()!=cn.minerealms.phyworks.ballistics.ImpactSolver.Response.STOP)throw new IllegalStateException("NORMAL stop fixture was not thick enough for the configured projectile");
            long before=cn.minerealms.phyworks.compat.tacz.TaczPhysicsBridge.hits();DynamicsSmoke.shoot(level,stopFrom,"9mm",200);
            if(cn.minerealms.phyworks.compat.tacz.TaczPhysicsBridge.hits()==before)throw new IllegalStateException("Real TaCZ missed the NORMAL steel fixture");
            stopShot=true;return;
        }
        if(AssimpCollisionBridge.damageRevision(level,pos,stopPart)==0)return;
        var remaining=AssimpCollisionBridge.raycast(level,stopFrom,stopFrom.add(new Vector3(0,0,4))).orElseThrow(()->new IllegalStateException("NORMAL stopped 9mm carved a through hole"));
        if(!pos.equals(AssimpCollisionBridge.position(level,remaining.body()))||remaining.distance()<=stopDistance+1e-7){
            UUID identity=((ModelInstanceIdentity)level.getBlockEntity(pos)).modelInstanceId();
            var saved=DamageWorldData.get(level).at(pos,identity).stream().filter(entry->entry.part().equals(stopPart)).findFirst().orElseThrow();
            var decoded=cn.minerealms.phyworks.geometry.DamageMeshCodec.decode(saved.encoded());
            try(var query=cn.minerealms.phyworks.geometry.FrozenGeometry.mesh(decoded.topology().vertices(),decoded.topology().triangles())){
                var exact=query.raycast(stopFrom.subtract(new Vector3(pos.getX()+.5,pos.getY(),pos.getZ()+.5)),new Vector3(0,0,1),4);
                throw new IllegalStateException("NORMAL stop crater: before="+stopDistance+", PhysX="+remaining+", exact="+exact);
            }
        }
        stopPassed=true;ServerPhysics.performance(PerformanceMode.ULTRA);
        PhyWorks.LOGGER.info("PHYWORKS_NORMAL_STOP_PASS realTaCZ=true shallowCraterM={} remainingSteel=true",remaining.distance()-stopDistance);
    }
    private FineScaleSmoke(){}
}
