package cn.minerealms.phyworks.minecraft;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.ballistics.*;
import cn.minerealms.phyworks.geometry.LocalImpactModel;
import cn.minerealms.phyworks.network.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import java.util.*;

/** Server-owned ejecta budgets. These visuals never become server bodies or projectile targets. */
public final class UltraImpactEffects {
    private static final int PER_TICK_FRAGMENTS=384,PER_TICK_BURSTS=24,PER_PLAYER_FRAGMENTS=192;
    private static final Map<ServerLevel,Budget> BUDGETS=new WeakHashMap<>();
    private static long sent;
    private static final class Budget {long tick=Long.MIN_VALUE;int fragments,bursts;final Map<UUID,Integer> players=new HashMap<>();}

    public static boolean emit(ServerLevel level,Vector3 entry,Vector3 exit,Vector3 direction,PhysicsMaterial material,
                               ProjectileSpec projectile,ImpactSolver.Result result,LocalImpactModel.Plan local){
        if(ServerPhysics.performance()!=PerformanceMode.ULTRA)return false;
        if(entry==null||exit==null||Math.abs(entry.x())>30_000_000||Math.abs(entry.z())>30_000_000||Math.abs(entry.y())>100000
                ||Math.abs(exit.x())>30_000_000||Math.abs(exit.z())>30_000_000||Math.abs(exit.y())>100000||entry.subtract(exit).length()>64)return true;
        BlockPos origin=BlockPos.containing(entry.x(),entry.y(),entry.z());
        if(!level.hasChunkAt(origin)||!level.getWorldBorder().isWithinBounds(origin))return true;
        DebrisBurstPacket packet=recipe(level.dimension().location(),level.getGameTime(),level.random.nextLong(),entry,exit,direction,material,projectile,result,local);
        if(packet==null)return false;
        Budget b=BUDGETS.computeIfAbsent(level,key->new Budget());
        if(b.tick!=level.getGameTime()){b.tick=level.getGameTime();b.fragments=b.bursts=0;b.players.clear();}
        if(b.bursts>=PER_TICK_BURSTS||b.fragments+packet.count()>PER_TICK_FRAGMENTS)return true;
        b.bursts++;b.fragments+=packet.count();
        for(var player:level.players()){
            if(player.distanceToSqr(entry.x(),entry.y(),entry.z())>96*96)continue;
            int used=b.players.getOrDefault(player.getUUID(),0);if(used+packet.count()>PER_PLAYER_FRAGMENTS)continue;
            b.players.put(player.getUUID(),used+packet.count());
            if(PhysicsNetworking.sendDebris(player,packet))sent++;
            else{
                var block=switch(packet.kind()){case WOOD->Blocks.OAK_PLANKS;case STONE->Blocks.GRAY_CONCRETE;case GLASS->Blocks.GLASS;case METAL->Blocks.IRON_BLOCK;};
                level.sendParticles(player,new BlockParticleOption(ParticleTypes.BLOCK,block.defaultBlockState()),false,
                        entry.x(),entry.y(),entry.z(),Math.min(6,packet.count()),.015,.015,.015,.04);
            }
        }
        return true;
    }

    /** Pure planning path for tests and adapters. A null result means the ordinary fallback may run. */
    public static DebrisBurstPacket recipe(ResourceLocation dimension,long tick,long seed,Vector3 entry,Vector3 exit,Vector3 direction,
                                           PhysicsMaterial material,ProjectileSpec projectile,ImpactSolver.Result result,LocalImpactModel.Plan local){
        if(local==null||material.impactEffect()==PhysicsMaterial.ImpactEffect.NONE||material.spallFactor()<=0
                ||material.damage().kind()==DamageProperties.Kind.SOFT)return null;
        double mass=Math.min(.25,local.ejectaMassKg()),deposited=result.incomingEnergyJ()-result.remainingEnergyJ();
        double energy=Math.min(Math.min(local.ejectaEnergyJ(),deposited),.5*mass*80*80);
        if(!Double.isFinite(mass)||!Double.isFinite(energy)||mass<1e-12||energy<1e-12||direction==null||direction.length()<1e-8)return null;
        var kind=switch(material.damage().kind()){case WOOD->DebrisBurstPacket.Kind.WOOD;case STONE->DebrisBurstPacket.Kind.STONE;
            case GLASS->DebrisBurstPacket.Kind.GLASS;case METAL->DebrisBurstPacket.Kind.METAL;case SOFT->throw new AssertionError();};
        int count=Math.min(DebrisBurstPacket.MAX_COUNT,Math.max(3,(int)(5+Math.log1p(energy)*3+(kind==DebrisBurstPacket.Kind.GLASS?8:0))));
        mass=Math.min(mass,count*material.densityKgM3()*4.0/3*.01*.01*.01);
        energy=Math.min(energy,.5*mass*80*80);
        boolean through=result.response()==ImpactSolver.Response.PENETRATE&&entry.subtract(exit).length()>.00001;
        int exiting=through?(int)Math.round(count*(kind==DebrisBurstPacket.Kind.METAL?.5:.75)):0;
        double heat=Double.isFinite(local.heatKelvin())?Math.max(0,Math.min(10000,local.heatKelvin())):293;
        return new DebrisBurstPacket(dimension,tick,120,seed,kind,entry,exit,direction.scale(1/direction.length()),count-exiting,exiting,
                mass,energy,material.densityKgM3(),projectile.diameterM(),heat);
    }
    public static long sent(){return sent;}
    public static void clear(){BUDGETS.clear();sent=0;}
    private UltraImpactEffects(){}
}
