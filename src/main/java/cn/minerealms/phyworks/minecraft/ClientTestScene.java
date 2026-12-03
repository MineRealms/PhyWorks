package cn.minerealms.phyworks.minecraft;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.ballistics.*;
import cn.minerealms.phyworks.compat.assimploader.AssimpCollisionBridge;
import cn.minerealms.assimploader.collision.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import java.util.*;

/** Opt-in isolated client fixture world. Never used in normal worlds. */
public final class ClientTestScene {
    public static final BlockPos WOOD=new BlockPos(0,100,0);
    public static volatile UUID identity;
    public static volatile String part;
    public static volatile boolean cut,detached,settled;
    private static int shots;
    private static long expected,lastShot,detachedAt;
    private static boolean canFired,readyToFire,prepared;
    private static final Map<Integer,Double> initialHeights=new HashMap<>();
    private static int contactTicks;
    public static void prepare(ServerPlayer player){
        prepared=false;
        ServerLevel level=player.serverLevel();level.setDayTime(6000);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,level.getServer());
        level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false,level.getServer());level.setWeatherParameters(60000,0,false,false);
        for(int z=-16;z<=16;z++)for(int x=-12;x<=24;x++)level.setBlock(new BlockPos(x,99,z),((x+z)&1)==0?Blocks.SMOOTH_STONE.defaultBlockState():Blocks.POLISHED_ANDESITE.defaultBlockState(),3);
        for(int z=-1;z<=6;z++)level.setBlock(new BlockPos(-3,100,z),Blocks.SMOOTH_STONE.defaultBlockState(),3);
        for(int x=-3;x<=2;x++)level.setBlock(new BlockPos(x,100,6),Blocks.SMOOTH_STONE.defaultBlockState(),3);
        String[] names={"wood_column","concrete_column","steel_plate","can","window"};
        for(int i=0;i<names.length;i++){
            var pos=WOOD.offset(i*3,0,0);level.removeBlock(pos,false);
            var block=BuiltInRegistries.BLOCK.get(ResourceLocation.tryParse("assimploader:showcase_physics_"+names[i]));
            if(block==Blocks.AIR)throw new IllegalStateException("Missing test asset "+names[i]);level.setBlock(pos,block.defaultBlockState(),3);
        }
        String[] fine={"street_lamp","drink_can","pine_slat","glass_pane","steel_plate","glass_bottle"};
        for(int i=0;i<fine.length;i++){
            var pos=WOOD.offset(i*2,0,4);level.removeBlock(pos,false);
            var block=BuiltInRegistries.BLOCK.get(ResourceLocation.tryParse("assimploader:showcase_physics_fine_"+fine[i]));
            if(block==Blocks.AIR)throw new IllegalStateException("Missing fine fixture "+fine[i]);level.setBlock(pos,block.defaultBlockState(),3);
        }
        player.setGameMode(GameType.CREATIVE);player.connection.teleport(6,102,-11,0,12);
        player.getAbilities().flying=true;player.onUpdateAbilities();
        shots=0;expected=0;lastShot=level.getGameTime();cut=detached=settled=canFired=readyToFire=false;contactTicks=0;identity=null;part=null;initialHeights.clear();
        prepared=true;
        PhyWorks.LOGGER.info("PHYWORKS_CLIENT_SCENE_READY fixtures=11 wood={} fineRowZ={}",WOOD,WOOD.getZ()+4);
    }
    public static void fire(){readyToFire=true;}
    public static void effect(ServerPlayer player){
        var material=PhysicsMaterials.resolve("phyworks:wood");var p=player.position().add(0,1,2);
        var result=ImpactSolver.solve(ProjectileSpec.DEFAULT,material,new Vector3(500,0,0),new Vector3(-1,0,0),.6,BallisticSettings.DEFAULT);
        ImpactEffects.emit(player.serverLevel(),new Vector3(p.x,p.y,p.z),new Vector3(0,1,0),material,result);
    }
    public static void debrisEffect(ServerPlayer player){
        var material=PhysicsMaterials.resolve("phyworks:wood");var p=player.position().add(0,1,2);
        var entry=new Vector3(p.x,p.y,p.z);var direction=new Vector3(0,0,1);
        var result=new ImpactSolver.Result(ImpactSolver.Response.PENETRATE,direction.scale(500),Vector3.ZERO,100,99,1);
        var plan=new cn.minerealms.phyworks.geometry.LocalImpactModel.Plan(.04,.004,.009,.002,.012,.00005,.005,310,0,true);
        if(!UltraImpactEffects.emit(player.serverLevel(),entry,entry.add(direction.scale(.04)),direction,material,ProjectileSpec.DEFAULT,result,plan))
            throw new IllegalStateException("ULTRA smoke ejecta was not selected");
    }
    public static void tick(ServerLevel level){
        if(!prepared||level!=level.getServer().overworld()||!Boolean.getBoolean("phyworks.clientSmoke")||level.players().isEmpty())return;
        if(!AssimpCollisionBridge.attached(level,WOOD))return;
        if(part==null){
            var asset=MeshCollisionWorldData.get(level).asset(ResourceLocation.tryParse("assimpshowcase:showcase/physics_wood_column"));
            if(asset==null)return;var mesh=asset.physicsMeshes().get(0);part="0:"+mesh.node()+"/"+mesh.mesh();identity=((ModelInstanceIdentity)level.getBlockEntity(WOOD)).modelInstanceId();
        }
        var pose=AssimpCollisionBridge.fragmentState(level,WOOD,part);
        if(pose!=null){
            var states=AssimpCollisionBridge.fragmentStates(level,WOOD,part);
            if(!detached){
                detached=true;detachedAt=level.getGameTime();states.forEach((id,state)->initialHeights.put(id,state.position().y()));
                PhyWorks.LOGGER.info("PHYWORKS_CLIENT_DETACHED realTaCZShots={} pieces={} pose={}",shots,states.size(),pose);
            }
            if(!canFired&&AssimpCollisionBridge.attached(level,WOOD.offset(9,0,0))){
                DynamicsSmoke.shoot(level,new Vector3(9.5,100.17,-2),"50bmg",850);canFired=true;
            }
            if(!settled&&(level.getGameTime()-detachedAt)%100==0)PhyWorks.LOGGER.info("PHYWORKS_CLIENT_FRAGMENT age={} pose={} stats={}",level.getGameTime()-detachedAt,pose,ServerPhysics.world(level).stats());
            boolean contact=states.entrySet().stream().anyMatch(e->{var state=e.getValue();return state.position().y()>=100&&state.position().y()<101
                    &&state.position().y()<initialHeights.getOrDefault(e.getKey(),state.position().y())-.4&&Math.abs(state.velocity().y())<.15
                    &&Math.abs(state.rotation().x())+Math.abs(state.rotation().z())>.4;});
            contactTicks=contact?contactTicks+1:0;
            if(!settled&&level.getGameTime()-detachedAt>=200&&contactTicks>=20){
                if(ServerPhysics.world(level).stats().nativeErrors()!=0)throw new IllegalStateException("Native errors during fragment fall");
                settled=true;PhyWorks.LOGGER.info("PHYWORKS_CLIENT_CONTACT_PASS sleeping={} pose={}",pose.sleeping(),pose);
            }
            return;
        }
        if(!readyToFire)return;
        long revision=AssimpCollisionBridge.damageRevision(level,WOOD,part);
        if(revision<expected||level.getGameTime()-lastShot<3||shots>=2)return;
        long before=cn.minerealms.phyworks.compat.tacz.TaczPhysicsBridge.hits();
        DynamicsSmoke.shoot(level,new Vector3(.5,shots==0?101.2:100.65,-2),shots==0?"9mm":"50bmg",shots==0?400:850);
        shots++;lastShot=level.getGameTime();
        if(cn.minerealms.phyworks.compat.tacz.TaczPhysicsBridge.hits()>before){expected=revision+1;cut=true;}
    }
    private ClientTestScene(){}
}
