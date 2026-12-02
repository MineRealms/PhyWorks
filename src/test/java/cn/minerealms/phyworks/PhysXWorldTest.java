package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.backend.physx.PhysXBackend;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class PhysXWorldTest {
    private static final PhysXBackend BACKEND = new PhysXBackend();

    @Test void gravityContactImpulseAndRaycastUseRealNativeScene() {
        try (PhysicsWorld world = BACKEND.createWorld(WorldSettings.defaults())) {
            BodyHandle floor = world.addBody(BodyDefinition.box(BodyType.STATIC,
                    new Vector3(0, -0.5, 0), new Vector3(10, 0.5, 10), 1));
            BodyHandle box = world.addBody(BodyDefinition.box(BodyType.DYNAMIC,
                    new Vector3(0, 4, 0), new Vector3(0.5, 0.5, 0.5), 2));
            for (int tick = 0; tick < 100; tick++) assertEquals(3, world.advance(0.05));
            assertEquals(0.5, world.state(box).position().y(), 0.03);
            RayHit hit = world.raycast(new Vector3(0, 3, 0), new Vector3(0, -2, 0)).orElseThrow();
            assertEquals(box, hit.body());
            assertEquals("body", hit.part());
            assertEquals("phyworks:default", hit.materialId());
            assertEquals(2, hit.distance(), 0.04);
            assertTrue(world.raycast(new Vector3(8, 3, 0), new Vector3(8, 2, 0)).isEmpty());
            world.impulse(box, new Vector3(0, 8, 0));
            world.advance(0.05);
            assertTrue(world.state(box).velocity().y() > 3);
            assertThrows(IllegalArgumentException.class, () -> world.impulse(floor, new Vector3(1, 0, 0)));
            assertEquals(0, world.stats().nativeErrors());
        }
    }

    @Test void compoundColliderKeepsPartIdentityAndGap() {
        try (PhysicsWorld world = BACKEND.createWorld(WorldSettings.defaults())) {
            BodyHandle body = world.addBody(new BodyDefinition(BodyType.STATIC, Vector3.ZERO, Rotation.IDENTITY,
                    List.of(new BoxCollider("left", new Vector3(-2, 0, 0), new Vector3(0.5, 0.5, 0.5)),
                            new BoxCollider("right", new Vector3(2, 0, 0), new Vector3(0.5, 0.5, 0.5))),
                    SurfaceMaterial.DEFAULT, 1));
            assertTrue(world.raycast(new Vector3(0, 3, 0), new Vector3(0, -3, 0)).isEmpty());
            RayHit hit = world.raycast(new Vector3(2, 3, 0), new Vector3(2, -3, 0)).orElseThrow();
            assertEquals(body, hit.body());
            assertEquals("right", hit.part());
            assertEquals(2, world.stats().shapes());
            world.removeBody(body);
            assertTrue(world.raycast(new Vector3(2, 3, 0), new Vector3(2, -3, 0)).isEmpty());
            assertThrows(IllegalArgumentException.class, () -> world.state(body));
        }
    }

    @Test void sceneLeasesUnloadIndependentlyAndRejectCrossWorldHandles() {
        PhysicsWorld first = BACKEND.createWorld(WorldSettings.defaults());
        try (PhysicsWorld second = BACKEND.createWorld(WorldSettings.defaults())) {
            try {
                BodyHandle handle = first.addBody(BodyDefinition.box(BodyType.DYNAMIC,
                        new Vector3(0, 5, 0), new Vector3(0.5, 0.5, 0.5), 1));
                assertThrows(IllegalArgumentException.class, () -> second.state(handle));
                AtomicReference<Throwable> failure = new AtomicReference<>();
                Thread other = new Thread(() -> {
                    try { first.state(handle); } catch (Throwable e) { failure.set(e); }
                });
                other.start();
                other.join();
                assertInstanceOf(IllegalStateException.class, failure.get());
            } catch (InterruptedException e) { throw new AssertionError(e); }
            finally { first.close(); }
            first.close();
            assertThrows(IllegalStateException.class, first::stats);
            BodyHandle surviving = second.addBody(BodyDefinition.box(BodyType.DYNAMIC,
                    new Vector3(0, 5, 0), new Vector3(0.5, 0.5, 0.5), 1));
            second.advance(0.05);
            assertTrue(second.state(surviving).position().y() < 5);
            assertEquals(0, second.stats().nativeErrors());
        } finally { first.close(); }
    }

    @Test void kinematicTargetAndLocalOriginWorkAtFarWorldCoordinates() {
        WorldSettings defaults = WorldSettings.defaults();
        Vector3 origin = new Vector3(29_000_000, 100, -29_000_000);
        WorldSettings settings = new WorldSettings(origin, defaults.gravity(), defaults.fixedStepSeconds(), 4, 2, 2);
        try (PhysicsWorld world = BACKEND.createWorld(settings)) {
            BodyHandle handle = world.addBody(BodyDefinition.box(BodyType.KINEMATIC,
                    origin, new Vector3(0.5, 0.5, 0.5), 1));
            world.kinematicTarget(handle, origin.add(new Vector3(2, 0, 0)), Rotation.IDENTITY);
            world.advance(1.0 / 60);
            assertEquals(origin.x() + 2, world.state(handle).position().x(), 0.001);
            assertThrows(IllegalArgumentException.class, () -> world.addBody(BodyDefinition.box(BodyType.STATIC,
                    Vector3.ZERO, new Vector3(0.5, 0.5, 0.5), 1)));
            assertEquals(0, world.stats().nativeErrors());
        }
    }

    @Test void budgetsRejectCreationBeforeAllocatingNativeActors() {
        WorldSettings d = WorldSettings.defaults();
        try (PhysicsWorld world = BACKEND.createWorld(new WorldSettings(d.origin(), d.gravity(), d.fixedStepSeconds(), 4, 1, 1))) {
            BodyDefinition body = BodyDefinition.box(BodyType.STATIC, Vector3.ZERO, new Vector3(1, 1, 1), 1);
            world.addBody(body);
            assertThrows(IllegalStateException.class, () -> world.addBody(body));
            assertEquals(1, world.stats().bodies());
            assertEquals(0, world.stats().nativeErrors());
        }
    }

    @Test void rayAlwaysReturnsNearestAcrossMoreThanBufferCapacity() {
        try (PhysicsWorld world = BACKEND.createWorld(WorldSettings.defaults())) {
            BodyHandle nearest = null;
            for (int i = 20; i >= 1; i--) {
                nearest = world.addBody(BodyDefinition.box(BodyType.STATIC,
                        new Vector3(i * 2, 0, 0), new Vector3(0.25, 0.25, 0.25), 1));
            }
            RayHit hit = world.raycast(Vector3.ZERO, new Vector3(50, 0, 0)).orElseThrow();
            assertEquals(nearest, hit.body());
            assertEquals(1.75, hit.distance(), 0.001);
            world.removeBody(nearest);
            assertEquals(3.75, world.raycast(Vector3.ZERO, new Vector3(50, 0, 0)).orElseThrow().distance(), 0.001);
        }
    }
}
