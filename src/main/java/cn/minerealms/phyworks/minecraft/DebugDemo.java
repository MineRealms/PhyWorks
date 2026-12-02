package cn.minerealms.phyworks.minecraft;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;

/** Disposable diagnostic scene. Terrain is a bounded snapshot, not the production block bridge. */
final class DebugDemo {
    private record Demo(BodyHandle body, List<BodyHandle> terrain, DebugDisplay display, Vector3 center, long expires) { }
    private static final Map<ServerLevel, Demo> DEMOS = new IdentityHashMap<>();

    static String spawn(ServerPlayer player) {
        return spawn(player.serverLevel(), player.blockPosition());
    }

    static String spawn(ServerLevel level, BlockPos base) {
        PhysicsWorld world = ServerPhysics.world(level);
        clear(level, world);
        Vector3 center = new Vector3(base.getX() + 0.5, base.getY(), base.getZ() + 0.5);
        List<BoxCollider> terrain = new ArrayList<>();
        for (BlockPos position : BlockPos.betweenClosed(base.offset(-4, -4, -4), base.offset(4, 4, 4))) {
            if (!level.hasChunkAt(position)) continue;
            int part = 0;
            for (var box : level.getBlockState(position).getCollisionShape(level, position).toAabbs()) {
                if (box.getXsize() < 0.01 || box.getYsize() < 0.01 || box.getZsize() < 0.01) continue;
                Vector3 offset = new Vector3(position.getX() + (box.minX + box.maxX) / 2 - center.x(),
                        position.getY() + (box.minY + box.maxY) / 2 - center.y(),
                        position.getZ() + (box.minZ + box.maxZ) / 2 - center.z());
                terrain.add(new BoxCollider("terrain:" + position.asLong() + "/" + part++, offset,
                        new Vector3(box.getXsize() / 2, box.getYsize() / 2, box.getZsize() / 2)));
                if (terrain.size() > 4096) throw new IllegalStateException("Demo terrain exceeds 4096 shape budget");
            }
        }
        List<BodyHandle> ground = new ArrayList<>();
        BodyHandle box = null;
        DebugDisplay display = null;
        try {
            for (int i = 0; i < terrain.size(); i += 512) {
                ground.add(world.addBody(new BodyDefinition(BodyType.STATIC, center, Rotation.IDENTITY,
                        terrain.subList(i, Math.min(i + 512, terrain.size())), SurfaceMaterial.DEFAULT, 1)));
            }
            Vector3 start = center.add(new Vector3(0, 3, 0));
            box = world.addBody(BodyDefinition.box(BodyType.DYNAMIC, start, new Vector3(0.5, 0.5, 0.5), 2));
            display = new DebugDisplay(level);
            display.update(world.state(box));
            if (!level.addFreshEntity(display)) throw new IllegalStateException("Cannot spawn diagnostic block display");
            DEMOS.put(level, new Demo(box, List.copyOf(ground), display, center, level.getGameTime() + 600));
            PhyWorks.LOGGER.info("Demo created: dimension={}, body={}, terrainShapes={}", level.dimension().location(), box, terrain.size());
            return "PhysX demo spawned above player; body=" + box.sequence() + ", terrainShapes=" + terrain.size();
        } catch (RuntimeException e) {
            if (display != null) display.discard();
            if (box != null) world.removeBody(box);
            ground.forEach(world::removeBody);
            throw e;
        }
    }

    static void tick(ServerLevel level, PhysicsWorld world) {
        Demo demo = DEMOS.get(level);
        if (demo == null) return;
        BodyState state = world.state(demo.body());
        if (level.getGameTime() >= demo.expires() || demo.display().isRemoved()
                || state.position().subtract(demo.center()).length() > 16) {
            clear(level, world);
        } else if (level.getGameTime() % 2 == 0) demo.display().update(state);
    }

    static void clear(ServerLevel level, PhysicsWorld world) {
        Demo demo = DEMOS.remove(level);
        if (demo == null) return;
        demo.display().discard();
        world.removeBody(demo.body());
        demo.terrain().forEach(world::removeBody);
    }

    static BodyState verify(ServerLevel level, PhysicsWorld world) {
        Demo demo = Objects.requireNonNull(DEMOS.get(level), "Diagnostic demo missing");
        BodyState state = world.state(demo.body());
        double displayError = new Vector3(demo.display().getX(), demo.display().getY(), demo.display().getZ())
                .subtract(state.position()).length();
        double height = state.position().y() - demo.center().y();
        if (demo.display().isRemoved() || displayError > 0.1 || Math.abs(height - 0.5) > 0.05
                || Math.abs(state.velocity().y()) > 0.1 || world.stats().nativeErrors() != 0) {
            throw new IllegalStateException("Server demo check failed; height=" + height + ", displayError=" + displayError);
        }
        return state;
    }

    private static final class DebugDisplay extends Display.BlockDisplay {
        DebugDisplay(ServerLevel level) {
            super(EntityType.BLOCK_DISPLAY, level);
            setNoGravity(true);
            setInvulnerable(true);
        }

        void update(BodyState state) {
            Rotation r = state.rotation();
            Vector3f translation = new Vector3f(-0.5f, -0.5f, -0.5f).rotate(new Quaternionf(r.x(), r.y(), r.z(), r.w()));
            CompoundTag transform = new CompoundTag();
            transform.put("translation", floats(translation.x, translation.y, translation.z));
            transform.put("left_rotation", floats(r.x(), r.y(), r.z(), r.w()));
            transform.put("right_rotation", floats(0, 0, 0, 1));
            transform.put("scale", floats(1, 1, 1));
            CompoundTag data = new CompoundTag();
            data.put("transformation", transform);
            data.put("block_state", NbtUtils.writeBlockState(Blocks.GOLD_BLOCK.defaultBlockState()));
            data.putInt("interpolation_duration", 2);
            data.putInt("start_interpolation", 0);
            data.putFloat("width", 2);
            data.putFloat("height", 2);
            readAdditionalSaveData(data);
            setPos(state.position().x(), state.position().y(), state.position().z());
        }

        @Override public boolean shouldBeSaved() { return false; }
        private static ListTag floats(float... values) {
            ListTag list = new ListTag();
            for (float value : values) list.add(FloatTag.valueOf(value));
            return list;
        }
    }
    private DebugDemo() { }
}
