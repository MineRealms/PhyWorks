package cn.minerealms.phyworks.compat.tacz;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.ballistics.*;
import cn.minerealms.phyworks.minecraft.BallisticsData;
import cn.minerealms.phyworks.minecraft.ServerPhysics;
import cn.minerealms.phyworks.compat.assimploader.AssimpCollisionBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.fml.ModList;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Optional;

/** Called only by the optional TaCZ mixin. No TaCZ classes escape this adapter. */
public final class TaczPhysicsBridge {
    public static final class Shot {
        private RayHit hit;
        private BodyHandle paidBody;
        private String paidPart;
        private Vector3 paidExit;
        private Vec3 settle;
        private Vec3 segmentStart, segmentEnd, nextStart, nextEnd;
        private double remainingTicks = 1;
        private double nextTicks;
        private boolean continuing;
        private int interactions;
        private float damageScale = 1;
        private final ArrayList<PendingImpact> pending = new ArrayList<>();
    }
    private record PendingImpact(RayHit hit, ImpactSolver.Result result) { }
    private static Method traceMethod;
    private static long hits, stops, penetrations, ricochets;

    public static void beginTick(Shot shot) {
        shot.interactions = 0;
        shot.remainingTicks = 1;
        shot.settle = null;
        shot.pending.clear();
        shot.nextStart = shot.nextEnd = null;
        shot.continuing = false;
    }

    public static Vec3 segmentStart(Shot shot, Vec3 original) { return shot.continuing ? shot.segmentStart : original; }
    public static Vec3 segmentEnd(Shot shot, Vec3 original) { return shot.continuing ? shot.segmentEnd : original; }

    public static boolean nextSegment(Projectile bullet, Shot shot) {
        if (bullet.isRemoved() || shot.nextStart == null || shot.nextTicks <= 1e-7) return false;
        shot.segmentStart = shot.nextStart;
        shot.segmentEnd = shot.nextEnd;
        shot.remainingTicks = shot.nextTicks;
        shot.nextStart = shot.nextEnd = null;
        shot.continuing = true;
        bullet.setPos(shot.segmentStart);
        return true;
    }

    public static void finishSegments(Shot shot) { shot.continuing = false; shot.nextStart = shot.nextEnd = null; }

    public static BlockHitResult trace(Projectile bullet, ClipContext context, Shot shot) {
        shot.hit = null;
        if (!(bullet.level() instanceof ServerLevel level) || !ServerPhysics.available()
                || !BallisticsData.settings().enabled()) return original(bullet.level(), context);
        PhysicsWorld world = ServerPhysics.existingWorld(level);
        if (world == null) return original(level, context);
        Vec3 from = context.getFrom(), to = context.getTo();
        shot.segmentStart = from;
        shot.segmentEnd = to;
        double length = to.subtract(from).length();
        if (length == 0 || length > BallisticsData.settings().maxTraceM()) return original(level, context);
        ClipContext filtered = new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, bullet) {
            @Override public VoxelShape getBlockShape(BlockState state, BlockGetter getter, BlockPos pos) {
                if (ModList.get().isLoaded("assimploader") && AssimpCollisionBridge.attached(level, pos)) return Shapes.empty();
                return context.getBlockShape(state, getter, pos);
            }
        };
        BlockHitResult vanilla = original(level, filtered);
        Vector3 start = vector(from), end = vector(to);
        Vector3 dir = end.subtract(start).scale(1 / length);
        Optional<RayHit> nativeHit;
        try {
            nativeHit = ModList.get().isLoaded("assimploader")?AssimpCollisionBridge.raycast(level,start,end):world.raycast(start,end);
            if (nativeHit.isPresent() && nativeHit.get().body().equals(shot.paidBody)
                    && ("*".equals(shot.paidPart)||nativeHit.get().part().equals(shot.paidPart)) && shot.paidExit != null) {
                double exitDistance = dot(shot.paidExit.subtract(start), dir);
                if (exitDistance >= length - .001) nativeHit = Optional.empty();
                else {
                    Vector3 resume = exitDistance > 0 ? shot.paidExit.add(dir.scale(.002)) : start;
                    shot.paidBody = null; shot.paidPart = null; shot.paidExit = null;
                    nativeHit = ModList.get().isLoaded("assimploader")?AssimpCollisionBridge.raycast(level,resume,end):world.raycast(resume,end);
                }
            }
        } catch (IllegalArgumentException outsideScene) { return original(level, context); }
        if (nativeHit.isEmpty()) {
            cn.minerealms.phyworks.minecraft.BallisticDebug.flight(level,bullet.getUUID(),start,vanilla.getType()==HitResult.Type.MISS?end:vector(vanilla.getLocation()));return vanilla;
        }
        RayHit hit = nativeHit.get();
        if (vanilla.getType() != HitResult.Type.MISS
                && from.distanceToSqr(vanilla.getLocation()) <= from.distanceToSqr(vec(hit.position()))) {
            cn.minerealms.phyworks.minecraft.BallisticDebug.flight(level,bullet.getUUID(),start,vector(vanilla.getLocation()));return vanilla;
        }
        shot.hit = hit;
        BlockPos anchor = ModList.get().isLoaded("assimploader") ? AssimpCollisionBridge.position(level, hit.body()) : null;
        if (anchor == null) anchor = BlockPos.containing(vec(hit.position()));
        Vector3 n = hit.normal();
        return new BlockHitResult(vec(hit.position()), Direction.getNearest(n.x(), n.y(), n.z()), anchor, false);
    }

    /** Returns the cumulative multiplier; -1 delegates to the original TaCZ hit path. */
    public static float hit(Projectile bullet, BlockHitResult blockHit, Shot shot, String ammoId, String gunId, boolean explosive) {
        RayHit hit = shot.hit;
        shot.hit = null;
        if (!(bullet.level() instanceof ServerLevel level) || bullet.isRemoved() || hit == null || explosive
                || vec(hit.position()).distanceToSqr(blockHit.getLocation()) > 1e-6) return -1;
        PhysicsWorld world = ServerPhysics.existingWorld(level);
        var settings = BallisticsData.settings();
        if (world == null || !settings.enabled()) return -1;
        Vector3 incoming = vector(bullet.getDeltaMovement()).scale(20);
        if (incoming.length() < 1e-8) { bullet.discard(); return shot.damageScale; }
        Vector3 direction = incoming.scale(1 / incoming.length());
        Vector3 entry = hit.position();
        Vector3 probe = entry.add(direction.scale(.00001));
        double thickness = settings.fallbackThicknessM();
        Vector3 exitPoint = probe.add(direction.scale(thickness));
        boolean wholeCompound=false;
        var exact=ModList.get().isLoaded("assimploader")?AssimpCollisionBridge.exit(level,hit,direction,settings.maxThicknessM()):null;
        Optional<RayHit> exit=Optional.empty();
        if(exact!=null) {
            exitPoint=exact.point();thickness=exact.thickness();wholeCompound=exact.wholeCompound();
        } else try {
            var nativeExit=world.materialExit(hit,direction,settings.maxThicknessM());
            if(nativeExit.isPresent()) { exitPoint=nativeExit.get();thickness=exitPoint.subtract(entry).length(); }
            else exit=world.raycast(probe,probe.add(direction.scale(settings.maxThicknessM())));
        }
        catch(IllegalArgumentException outsideScene) { /* Open mesh or scene boundary: use the configured fallback. */ }
        if (exact==null&&exit.isPresent() && exit.get().body().equals(hit.body()) && exit.get().part().equals(hit.part())
                && dot(exit.get().normal(), direction) > 0) {
            exitPoint = exit.get().position(); thickness = exitPoint.subtract(entry).length();
        }
        ProjectileSpec spec = BallisticsData.projectile(ammoId, gunId);
        var contact=new cn.minerealms.phyworks.ballistics.ImpactHooks.Contact(level,bullet.getUUID(),ammoId,gunId,hit,incoming,thickness,.5*spec.massKg()*incoming.length()*incoming.length());
        var hook=cn.minerealms.phyworks.ballistics.ImpactHooks.before(contact);
        var result = ImpactSolver.solve(spec, hit.material(), incoming, hit.normal(), thickness, hook.settings(settings));
        if (++shot.interactions > settings.maxInteractions()||exact!=null&&!exact.found()) {
            result = new ImpactSolver.Result(ImpactSolver.Response.STOP, Vector3.ZERO,
                    incoming.scale(spec.massKg()), result.incomingEnergyJ(), 0, result.resistanceJ());
        }
        if(hook.impulseScale()!=1)result=new ImpactSolver.Result(result.response(),result.velocityMps(),result.impulseNs().scale(hook.impulseScale()),
                result.incomingEnergyJ(),result.remainingEnergyJ(),result.resistanceJ());
        hits++;
        double rigidWork=0;
        if (settings.impulse()) {
            try { rigidWork=world.impulseAtLimited(hit.body(), entry, result.impulseNs(),Math.max(0,result.incomingEnergyJ()-result.remainingEnergyJ())); }
            catch (IllegalArgumentException staticOrKinematic) { /* Static surfaces absorb impulse. */ }
        }
        switch (result.response()) {
            case STOP -> { stops++; bullet.discard(); shot.settle = vec(entry); }
            case PENETRATE -> {
                penetrations++; shot.paidBody = hit.body(); shot.paidPart = wholeCompound?"*":hit.part(); shot.paidExit = exitPoint;
                Vec3 outgoing = vec(result.velocityMps().scale(.05));
                bullet.setDeltaMovement(outgoing);
                double remaining = remainingAtHit(shot, entry, incoming.length() / 20);
                double traversal = thickness / ((incoming.length() + result.velocityMps().length()) / 40);
                if (traversal < remaining) {
                    shot.paidBody = null; shot.paidPart = null; shot.paidExit = null;
                    continueFrom(shot, vec(exitPoint.add(direction.scale(.002))), outgoing, remaining - traversal);
                } else shot.settle = vec(entry.add(direction.scale(Math.min(thickness, outgoing.length() * remaining))));
            }
            case RICOCHET -> {
                ricochets++; shot.paidBody = null; shot.paidExit = null;
                Vector3 normal = hit.normal();
                if (dot(normal, incoming) > 0) normal = normal.scale(-1);
                Vec3 outgoing = vec(result.velocityMps().scale(.05));
                bullet.setDeltaMovement(outgoing);
                continueFrom(shot, vec(entry.add(normal.scale(.003))), outgoing, remainingAtHit(shot, entry, incoming.length() / 20));
            }
        }
        shot.damageScale *= (float) result.damageScale();
        shot.pending.add(new PendingImpact(hit, result));
        var localPlan=cn.minerealms.phyworks.geometry.ImpactPlans.solve(hit.material(),spec,result,direction,hit.normal(),thickness,rigidWork);
        if(cn.minerealms.phyworks.minecraft.BallisticDebug.enabled())cn.minerealms.phyworks.minecraft.BallisticDebug.hit(level,bullet.getUUID(),vector(shot.segmentStart),hit,result,thickness);
        boolean queued=false;
        if(hook.destruction()&&ModList.get().isLoaded("assimploader") && exact!=null && exact.found())
            queued=AssimpCollisionBridge.impact(level,hit,exitPoint,spec,result,localPlan);
        cn.minerealms.phyworks.ballistics.ImpactHooks.after(new cn.minerealms.phyworks.ballistics.ImpactHooks.After(contact,result,queued));
        // Enhanced ejecta is emitted only after the solid commit confirms the removed mass.
        if (settings.particles()&&!(queued&&localPlan!=null))
            cn.minerealms.phyworks.minecraft.ImpactEffects.emit(level, entry, hit.normal(), hit.material(), result);
        if (settings.logHits()) PhyWorks.LOGGER.info("TACZ impact: ammo={}, gun={}, part={}, material={}, response={}, E={}J -> {}J, path={}m, destructionQueued={}",
                ammoId, gunId, hit.part(), hit.materialId(), result.response(), result.incomingEnergyJ(), result.remainingEnergyJ(), thickness,queued);
        if(settings.logHits())PhyWorks.LOGGER.info("Local impact work J: rigid={}, geometry={}, cohesive={}, ejecta={}, heat={}, structural={}, depthM={}, spallRadiusM={}",
                rigidWork,localPlan.geometryWorkJ(),localPlan.cohesiveWorkJ(),localPlan.ejectaEnergyJ(),localPlan.heatEnergyJ(),localPlan.structuralEnergyJ(),localPlan.penetrationDepthM(),localPlan.exitRadiusM());
        return shot.damageScale;
    }

    private static double remainingAtHit(Shot shot, Vector3 contact, double speedPerTick) {
        return Math.max(0, shot.remainingTicks - vec(contact).distanceTo(shot.segmentStart) / speedPerTick);
    }

    private static void continueFrom(Shot shot, Vec3 from, Vec3 velocity, double remaining) {
        shot.nextStart = from;
        shot.nextEnd = from.add(velocity.scale(remaining));
        shot.nextTicks = remaining;
        shot.settle = shot.nextEnd;
    }

    /** TaCZ applies movement after onBulletTick; settle at the result of the bounded remaining-time trace. */
    public static void afterTick(Projectile bullet, Shot shot) {
        if (shot.settle != null) { bullet.setPos(shot.settle); shot.settle = null; bullet.hasImpulse = true; }
        if(bullet.level() instanceof ServerLevel level) for (PendingImpact pending : shot.pending) {
            var hit=pending.hit();var result=pending.result();
            cn.minerealms.phyworks.network.PhysicsNetworking.broadcast(level,new cn.minerealms.phyworks.network.ImpactPacket(
                    level.dimension().location(),bullet.getId(),bullet.getUUID(),vector(bullet.position()),vector(bullet.getDeltaMovement()),
                    hit.position(),hit.normal(),hit.materialId(),result.response().ordinal(),result.incomingEnergyJ(),result.remainingEnergyJ()));
        }
        shot.pending.clear();
    }

    public static String status() { return "TACZ impacts=" + hits + ", stopped=" + stops + ", penetrated=" + penetrations + ", ricochet=" + ricochets; }
    public static long hits() { return hits; }
    public static long stops() { return stops; }
    public static long penetrations() { return penetrations; }
    public static long ricochets() { return ricochets; }
    public static void reset() { hits = stops = penetrations = ricochets = 0; }

    private static BlockHitResult original(Level level, ClipContext context) {
        try {
            if (traceMethod == null) traceMethod = Class.forName("com.tacz.guns.util.block.BlockRayTrace")
                    .getMethod("rayTraceBlocks", Level.class, ClipContext.class);
            return (BlockHitResult) traceMethod.invoke(null, level, context);
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException("Unsupported TACZ block ray API", failure); }
    }
    private static Vector3 vector(Vec3 value) { return new Vector3(value.x, value.y, value.z); }
    private static Vec3 vec(Vector3 value) { return new Vec3(value.x(), value.y(), value.z()); }
    private static double dot(Vector3 a, Vector3 b) { return a.x()*b.x()+a.y()*b.y()+a.z()*b.z(); }
    private TaczPhysicsBridge() { }
}
