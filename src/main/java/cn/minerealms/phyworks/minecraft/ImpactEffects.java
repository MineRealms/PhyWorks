package cn.minerealms.phyworks.minecraft;

import cn.minerealms.phyworks.api.PhysicsMaterial;
import cn.minerealms.phyworks.api.Vector3;
import cn.minerealms.phyworks.ballistics.ImpactSolver;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

import java.util.Map;
import java.util.WeakHashMap;

/** Cosmetic budget is independent of authoritative damage; vanilla particles are shared with nearby players. */
public final class ImpactEffects {
    private static final int PER_TICK = 256;
    private static final Map<ServerLevel, Budget> BUDGETS = new WeakHashMap<>();
    private static final class Budget { long tick = Long.MIN_VALUE; int used; }

    public static void emit(ServerLevel level, Vector3 point, Vector3 normal, PhysicsMaterial material, ImpactSolver.Result result) {
        if (material.impactEffect() == PhysicsMaterial.ImpactEffect.NONE) return;
        Budget budget = BUDGETS.computeIfAbsent(level, key -> new Budget());
        if (budget.tick != level.getGameTime()) { budget.tick = level.getGameTime(); budget.used = 0; }
        double deposited = Math.max(0, result.incomingEnergyJ()-result.remainingEnergyJ());
        int count = Math.min(PER_TICK-budget.used, Math.min(16, 1+(int)(Math.log1p(deposited)*1.5)));
        if (count <= 0) return;
        budget.used += count;
        ParticleOptions particle = switch (material.impactEffect()) {
            case WOOD -> new BlockParticleOption(ParticleTypes.BLOCK, Blocks.OAK_PLANKS.defaultBlockState());
            case STONE -> new BlockParticleOption(ParticleTypes.BLOCK, Blocks.GRAY_CONCRETE.defaultBlockState());
            case GLASS -> new BlockParticleOption(ParticleTypes.BLOCK, Blocks.GLASS.defaultBlockState());
            case SPARKS -> ParticleTypes.CRIT;
            default -> ParticleTypes.SMOKE;
        };
        Vector3 location = point.add(normal.scale(.015));
        level.sendParticles(particle, location.x(),location.y(),location.z(),count,.025,.025,.025,
                Math.min(.12,.015+Math.sqrt(deposited)*.001));
    }

    public static void clear() { BUDGETS.clear(); }
    private ImpactEffects() { }
}
