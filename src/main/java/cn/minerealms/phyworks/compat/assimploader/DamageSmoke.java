package cn.minerealms.phyworks.compat.assimploader;

import cn.minerealms.assimploader.collision.*;
import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.Vector3;
import cn.minerealms.phyworks.compat.tacz.TaczPhysicsBridge;
import cn.minerealms.phyworks.minecraft.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.Projectile;

/** Two real server runs: actual TaCZ cut/save, then restart restoration and a shot through the saved hole. */
public final class DamageSmoke {
    private static final ResourceLocation PROFILE=ResourceLocation.tryParse("assimpshowcase:showcase/pbr_probe");
    private static BlockPos position;private static String part;private static Vector3 from,to,adjacentFrom,adjacentTo;
    private static long started,firstPenetrations;private static int stage;private static boolean active;
    public static void configure(){DestructionProfiles.register(PROFILE.toString(),"{\"enabled\":true,\"entryScale\":4,\"exitScale\":8,\"maxRadiusM\":0.15}");}
    public static void start(ServerLevel level){
        active=true;stage=0;position=level.getSharedSpawnPos().offset(16,80,16);started=level.getGameTime();
        String phase=System.getProperty("phyworks.damageSmoke");
        if(!phase.equals("create")&&!phase.equals("restore"))throw new IllegalArgumentException("damageSmokePhase must be create or restore");
        if(phase.equals("create")){
            level.removeBlock(position,false);
            level.setBlock(position,BuiltInRegistries.BLOCK.get(ResourceLocation.tryParse("assimploader:showcase_pbr_probe")).defaultBlockState(),3);
        }
        PhyWorks.LOGGER.info("Starting Mesh damage smoke: phase={}, position={}",phase,position);
    }
    public static void tick(ServerLevel level){
        if(!active||level!=level.getServer().overworld())return;
        try{
            if(level.getGameTime()-started>600)throw new IllegalStateException("Damage smoke timed out at stage "+stage);
            if(!AssimpCollisionBridge.attached(level,position))return;
            if(stage==0){
                var asset=MeshCollisionWorldData.get(level).asset(PROFILE);if(asset==null)return;
                var mesh=asset.physicsMeshes().get(0);float[] vertices=mesh.vertices();
                double minX=1e10,minY=1e10,minZ=1e10,maxX=-1e10,maxY=-1e10,maxZ=-1e10;
                for(int i=0;i<vertices.length;i+=3){minX=Math.min(minX,vertices[i]);maxX=Math.max(maxX,vertices[i]);
                    minY=Math.min(minY,vertices[i+1]);maxY=Math.max(maxY,vertices[i+1]);minZ=Math.min(minZ,vertices[i+2]);maxZ=Math.max(maxZ,vertices[i+2]);}
                double x=position.getX()+.5+(minX+maxX)*.5,z=position.getZ()+.5+(minZ+maxZ)*.5;
                from=new Vector3(x,position.getY()+maxY+1,z);to=new Vector3(x,position.getY()+minY-1,z);
                adjacentFrom=from.add(new Vector3((maxX-minX)*.25,0,0));adjacentTo=to.add(new Vector3((maxX-minX)*.25,0,0));
                part="0:"+mesh.node()+"/"+mesh.mesh();if(part.length()>256)part=part.substring(0,256);
                if(System.getProperty("phyworks.damageSmoke").equals("restore")){stage=3;return;}
                if(ServerPhysics.world(level).raycast(from,to).isEmpty())throw new IllegalStateException("Fresh source has no material at the test ray");
                firstPenetrations=TaczPhysicsBridge.penetrations();fire(level,from);
                if(TaczPhysicsBridge.penetrations()!=firstPenetrations+1)throw new IllegalStateException("Actual TaCZ projectile did not penetrate source Mesh");
                stage=1;
            }else if(stage==1 && AssimpCollisionBridge.damageRevision(level,position,part)==1){
                verifyHole(level);fire(level,adjacentFrom);stage=2;
            }else if(stage==2 && AssimpCollisionBridge.damageRevision(level,position,part)==2){
                verifyHole(level);
                if(ServerPhysics.world(level).raycast(adjacentFrom,adjacentTo).isPresent())throw new IllegalStateException("Second cut did not open a second path");
                var identity=((ModelInstanceIdentity)level.getBlockEntity(position)).modelInstanceId();
                var entries=DamageWorldData.get(level).at(position,identity);
                if(entries.size()!=1||entries.get(0).revision()!=2)throw new IllegalStateException("Damage save did not retain latest revision");
                PhyWorks.LOGGER.info("PHYWORKS_DAMAGE_CREATE_PASS actualTaCZ=true revision=2 realOpenings=2 instance={} compressedBytes={}",identity,entries.get(0).encoded().size());
                active=false;level.getServer().halt(false);
            }else if(stage==3 && AssimpCollisionBridge.damageRevision(level,position,part)==2){
                verifyHole(level);
                if(ServerPhysics.world(level).raycast(adjacentFrom,adjacentTo).isPresent())throw new IllegalStateException("Saved second hole did not restore");
                PhyWorks.LOGGER.info("PHYWORKS_DAMAGE_RESTORE_PASS revision=2 openings=2 sourceFingerprintAndInstanceIdMatch=true");
                active=false;level.getServer().halt(false);
            }
        }catch(RuntimeException|LinkageError error){PhyWorks.LOGGER.error("PHYWORKS_DAMAGE_FAIL stage="+stage,error);active=false;level.getServer().halt(false);}
    }
    private static void verifyHole(ServerLevel level){
        if(ServerPhysics.world(level).raycast(from,to).isPresent())throw new IllegalStateException("Ray is blocked by already removed material");
        long before=TaczPhysicsBridge.hits();fire(level,from);
        if(TaczPhysicsBridge.hits()!=before)throw new IllegalStateException("TaCZ charged energy again for a saved hole");
    }
    private static void fire(ServerLevel level,Vector3 origin){
        var entity=BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.tryParse("tacz:bullet")).create(level);
        if(!(entity instanceof Projectile bullet))throw new IllegalStateException("TaCZ bullet type missing");
        bullet.setPos(origin.x(),origin.y(),origin.z());bullet.setDeltaMovement(0,-50,0);bullet.tick();bullet.discard();
    }
    private DamageSmoke(){ }
}
