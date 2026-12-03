package cn.minerealms.phyworks.minecraft;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.ballistics.*;
import cn.minerealms.phyworks.compat.assimploader.AssimpCollisionBridge;
import net.minecraft.server.level.*;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.ModList;
import org.joml.Vector3f;
import java.util.*;

/** Opt-in operator diagnostics. No trace here applies impulse, consumes energy or edits geometry. */
public final class BallisticDebug {
    private static final int MAX_WATCHERS=8,MAX_RECORDS=256,PARTICLES_PER_TICK=128;
    private record Record(UUID shot,String text){}
    private static final class Watch {
        final String dimension;final long expires;final ArrayDeque<Record> records=new ArrayDeque<>();long lastChat=Long.MIN_VALUE;
        Watch(ServerPlayer player){dimension=player.serverLevel().dimension().location().toString();expires=player.serverLevel().getGameTime()+6000;}
    }
    private static final Map<UUID,Watch> WATCHERS=new LinkedHashMap<>();
    private static final Map<ServerLevel,long[]> BUDGETS=new IdentityHashMap<>();
    public static boolean enabled(){return !WATCHERS.isEmpty();}
    public static String trace(ServerPlayer player,boolean enabled){
        if(!enabled){WATCHERS.remove(player.getUUID());return "Ballistic trace OFF";}
        if(WATCHERS.size()>=MAX_WATCHERS&&!WATCHERS.containsKey(player.getUUID()))throw new IllegalStateException("Eight operators are already tracing");
        WATCHERS.put(player.getUUID(),new Watch(player));return "Ballistic trace ON (5 minutes)";
    }
    public static String history(ServerPlayer player){
        var watch=WATCHERS.get(player.getUUID());if(watch==null)return "Ballistic trace OFF";
        return watch.records.stream().skip(Math.max(0,watch.records.size()-6)).map(Record::text).collect(java.util.stream.Collectors.joining("\n"));
    }
    public static String clear(ServerPlayer player){var watch=WATCHERS.get(player.getUUID());if(watch!=null)watch.records.clear();return "Ballistic trace history cleared";}
    public static void flight(ServerLevel level,UUID shot,Vector3 from,Vector3 to){record(level,shot,from,to,Vector3.ZERO,null,0,"");}
    public static void hit(ServerLevel level,UUID shot,Vector3 from,RayHit hit,ImpactSolver.Result result,double thickness){
        record(level,shot,from,hit.position(),hit.normal(),result,thickness,hit.materialId());
    }
    private static void record(ServerLevel level,UUID shot,Vector3 from,Vector3 to,Vector3 normal,ImpactSolver.Result result,double thickness,String material){
        if(WATCHERS.isEmpty())return;
        var iterator=WATCHERS.entrySet().iterator();while(iterator.hasNext()){
            var entry=iterator.next();var watch=entry.getValue();var player=level.getServer().getPlayerList().getPlayer(entry.getKey());
            if(player==null||!player.hasPermissions(2)){iterator.remove();continue;}
            if(!watch.dimension.equals(level.dimension().location().toString()))continue;
            if(level.getGameTime()>watch.expires){iterator.remove();continue;}
            if(player.distanceToSqr(to.x(),to.y(),to.z())>96*96&&player.distanceToSqr(from.x(),from.y(),from.z())>96*96)continue;
            String text=result==null?String.format(Locale.ROOT,"%s FLIGHT %.2fm",shot.toString().substring(0,8),to.subtract(from).length())
                    :String.format(Locale.ROOT,"%s %s %s %.1f -> %.1f J, thickness=%.4fm, outgoing=%.1fm/s",shot.toString().substring(0,8),result.response(),material,result.incomingEnergyJ(),result.remainingEnergyJ(),thickness,result.velocityMps().length());
            if(watch.records.size()>=MAX_RECORDS)watch.records.removeFirst();watch.records.addLast(new Record(shot,text));
            draw(player,from,to,normal,result==null?null:result.response());
            if(result!=null&&(watch.lastChat==Long.MIN_VALUE||level.getGameTime()-watch.lastChat>=10)){player.sendSystemMessage(Component.literal(text));watch.lastChat=level.getGameTime();}
        }
    }
    private static void draw(ServerPlayer player,Vector3 from,Vector3 to,Vector3 normal,ImpactSolver.Response response){
        Vector3f color=response==null?new Vector3f(.65f,.7f,.8f):switch(response){case STOP->new Vector3f(1,.2f,.2f);case PENETRATE->new Vector3f(.2f,1,.4f);case RICOCHET->new Vector3f(1,.75f,.1f);};
        int points=Math.max(2,Math.min(32,(int)Math.ceil(to.subtract(from).length()*4)));
        for(int i=0;i<points;i++)point(player,from.scale(1-i/(double)(points-1)).add(to.scale(i/(double)(points-1))),color);
        if(normal.length()>1e-6)for(int i=1;i<=4;i++)point(player,to.add(normal.scale(i*.1)),new Vector3f(.2f,.8f,1));
    }
    private static void point(ServerPlayer player,Vector3 p,Vector3f color){
        var level=player.serverLevel();long[] budget=BUDGETS.computeIfAbsent(level,k->new long[]{Long.MIN_VALUE,0});
        if(budget[0]!=level.getGameTime()){budget[0]=level.getGameTime();budget[1]=0;}
        if(budget[1]++>=PARTICLES_PER_TICK)return;
        level.sendParticles(player,new DustParticleOptions(color,.7f),false,p.x(),p.y(),p.z(),1,0,0,0,0);
    }
    public static String predict(ServerPlayer player,String ammo,double speed,double range){
        var level=player.serverLevel();var world=ServerPhysics.world(level);var settings=BallisticsData.settings();
        var projectile=BallisticsData.projectile(ammo,ammo);Vec3 eye=player.getEyePosition();
        Vector3 start=new Vector3(eye.x,eye.y,eye.z),velocity=new Vector3(player.getLookAngle().x,player.getLookAngle().y,player.getLookAngle().z).scale(speed);
        StringBuilder out=new StringBuilder("PREDICT ").append(ammo);double remaining=Math.min(range,settings.maxTraceM());
        for(int i=0;i<Math.min(16,settings.maxInteractions())&&remaining>.001;i++){
            Vector3 dir=velocity.scale(1/velocity.length()),end=start.add(dir.scale(remaining));
            var hit=ModList.get().isLoaded("assimploader")?AssimpCollisionBridge.raycast(level,start,end):world.raycast(start,end);
            var vanilla=level.clip(new ClipContext(vec(start),vec(end),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player){
                @Override public net.minecraft.world.phys.shapes.VoxelShape getBlockShape(net.minecraft.world.level.block.state.BlockState state,net.minecraft.world.level.BlockGetter getter,net.minecraft.core.BlockPos pos){
                    if(ModList.get().isLoaded("assimploader")&&AssimpCollisionBridge.attached(level,pos))return net.minecraft.world.phys.shapes.Shapes.empty();
                    return super.getBlockShape(state,getter,pos);
                }
            });
            if(vanilla.getType()!=HitResult.Type.MISS&&(hit.isEmpty()||vanilla.getLocation().distanceTo(vec(start))<hit.get().distance())){
                draw(player,start,new Vector3(vanilla.getLocation().x,vanilla.getLocation().y,vanilla.getLocation().z),Vector3.ZERO,ImpactSolver.Response.STOP);out.append("\nVanilla block ").append(vanilla.getBlockPos());break;
            }
            if(hit.isEmpty()){draw(player,start,end,Vector3.ZERO,null);out.append("\nNo further physics hit");break;}
            var h=hit.get();double thickness=settings.fallbackThicknessM();Vector3 exit=h.position().add(dir.scale(thickness));
            var exact=ModList.get().isLoaded("assimploader")?AssimpCollisionBridge.exit(level,h,dir,settings.maxThicknessM()):null;
            if(exact!=null){exit=exact.point();thickness=exact.thickness();}
            else{var nativeExit=world.materialExit(h,dir,settings.maxThicknessM());if(nativeExit.isPresent()){exit=nativeExit.get();thickness=exit.subtract(h.position()).length();}}
            var result=ImpactSolver.solve(projectile,h.material(),velocity,h.normal(),thickness,settings);
            if(exact!=null&&!exact.found())result=new ImpactSolver.Result(ImpactSolver.Response.STOP,Vector3.ZERO,velocity.scale(projectile.massKg()),result.incomingEnergyJ(),0,result.resistanceJ());
            draw(player,start,h.position(),h.normal(),result.response());
            out.append(String.format(Locale.ROOT,"\n%s %s %.1f -> %.1f J, thickness=%.4fm",result.response(),h.materialId(),result.incomingEnergyJ(),result.remainingEnergyJ(),thickness));
            remaining-=h.position().subtract(start).length();if(result.response()==ImpactSolver.Response.STOP)break;
            if(result.response()==ImpactSolver.Response.RICOCHET){Vector3 normal=h.normal();if(dot(normal,velocity)>0)normal=normal.scale(-1);start=h.position().add(normal.scale(.003));}
            else{remaining-=thickness;start=exit.add(dir.scale(.002));}
            velocity=result.velocityMps();
        }
        return out.toString();
    }
    private static double dot(Vector3 a,Vector3 b){return a.x()*b.x()+a.y()*b.y()+a.z()*b.z();}
    private static Vec3 vec(Vector3 v){return new Vec3(v.x(),v.y(),v.z());}
    public static void reset(){WATCHERS.clear();BUDGETS.clear();}
    private BallisticDebug(){}
}
