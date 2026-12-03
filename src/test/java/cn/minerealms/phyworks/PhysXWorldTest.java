package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.backend.physx.PhysXBackend;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class PhysXWorldTest {
    private static final PhysXBackend BACKEND = new PhysXBackend();

    @Test void convexFragmentRotatesFallsAndSettlesOnTerrain() {
        float[] points = {-.4f,-1,-.4f, .4f,-1,-.4f, .4f,-1,.4f, -.4f,-1,.4f,
                -.4f,1,-.4f, .4f,1,-.4f, .4f,1,.4f, -.4f,1,.4f};
        ConvexMeshCollider hull = new ConvexMeshCollider("wood_fragment", PhysicsMaterial.DEFAULT, points);
        try (PhysicsWorld world = BACKEND.createWorld(WorldSettings.defaults())) {
            world.addBody(BodyDefinition.box(BodyType.STATIC, new Vector3(0,-.5,0), new Vector3(20,.5,20), 1));
            BodyHandle body = world.addBody(new BodyDefinition(BodyType.DYNAMIC, new Vector3(0,3,0), Rotation.IDENTITY,
                    List.of(), List.of(), List.of(hull), SurfaceMaterial.DEFAULT, 3));
            world.impulseAt(body, new Vector3(0,3.8,0), new Vector3(2,0,0));
            world.advance(.05);
            assertTrue(Math.abs(world.state(body).rotation().z()) > .001);
            for (int i=0; i<400; i++) world.advance(.05);
            BodyState settled = world.state(body);
            assertTrue(settled.sleeping());
            assertTrue(settled.position().y() > .35 && settled.position().y() < 1.1);
            assertEquals(0, world.stats().nativeErrors());
        }
    }

    @Test void offCenterImpulseTransfersMomentumAndRotatesAroundCenterOfMass() {
        WorldSettings d = WorldSettings.defaults();
        try (PhysicsWorld world = BACKEND.createWorld(new WorldSettings(d.origin(), Vector3.ZERO,
                d.fixedStepSeconds(), d.maxSubsteps(), d.maxBodies(), d.maxShapes()))) {
            BodyHandle body = world.addBody(BodyDefinition.box(BodyType.DYNAMIC, new Vector3(0, 3, 0),
                    new Vector3(.25, 1, .25), 2));
            world.impulseAt(body, new Vector3(0, 4, 0), new Vector3(2, 0, 0));
            world.advance(.05);
            BodyState state = world.state(body);
            assertEquals(1, state.velocity().x(), .02);
            assertTrue(Math.abs(state.rotation().z()) > .01, "Off-center impulse must produce rotation");
            assertThrows(IllegalArgumentException.class,
                    () -> world.impulseAt(body, new Vector3(0, 500, 0), new Vector3(1, 0, 0)));
            assertEquals(0, world.stats().nativeErrors());
        }
    }

    @Test void staticTriangleMeshesKeepGeometryMaterialsAndReuseCookedData() {
        SurfaceMaterial glass = new SurfaceMaterial("test:glass", .5f, .4f, .05f);
        SurfaceMaterial steel = new SurfaceMaterial("test:steel", .6f, .4f, .15f);
        TriangleMeshCollider left = new TriangleMeshCollider("glass", glass,
                new float[]{-3,0,-1, -3,0,1, -1,0,1, -1,0,-1}, new int[]{0,1,2, 0,2,3});
        TriangleMeshCollider right = new TriangleMeshCollider("steel", steel,
                new float[]{1,0,-1, 1,0,1, 3,0,1, 3,0,-1}, new int[]{0,1,2, 0,2,3});
        try (PhysicsWorld world = BACKEND.createWorld(WorldSettings.defaults())) {
            BodyHandle body = world.addBody(new BodyDefinition(BodyType.STATIC, Vector3.ZERO, Rotation.IDENTITY,
                    List.of(), List.of(left, right), SurfaceMaterial.DEFAULT, 1));
            assertTrue(world.raycast(new Vector3(0,2,0), new Vector3(0,-2,0)).isEmpty());
            RayHit leftHit = world.raycast(new Vector3(-2,2,0), new Vector3(-2,-2,0)).orElseThrow();
            assertEquals(body, leftHit.body());
            assertEquals("glass", leftHit.part());
            assertEquals(glass.id(), leftHit.materialId());
            assertEquals(steel.id(), world.raycast(new Vector3(2,2,0), new Vector3(2,-2,0)).orElseThrow().materialId());
            assertEquals(2, world.stats().cookedMeshes());
            BodyHandle shared = world.addBody(new BodyDefinition(BodyType.STATIC, new Vector3(0,0,10), Rotation.IDENTITY,
                    List.of(), List.of(left, right), SurfaceMaterial.DEFAULT, 1));
            assertEquals(2, world.stats().cookedMeshes());
            assertEquals(4, world.stats().cookedTriangles());
            BodyHandle falling = world.addBody(BodyDefinition.box(BodyType.DYNAMIC, new Vector3(2,3,0),
                    new Vector3(.25,.25,.25), 1));
            for (int i=0; i<100; i++) world.advance(.05);
            assertEquals(.25, world.state(falling).position().y(), .04);
            assertEquals(0, world.stats().nativeErrors());
            world.removeBody(body);
            assertEquals(2, world.stats().cookedMeshes());
            assertTrue(world.raycast(new Vector3(-2,2,0), new Vector3(-2,-2,0)).isEmpty());
            world.removeBody(shared);
            assertEquals(0, world.stats().cookedMeshes());
            assertEquals(0, world.stats().cookedTriangles());
        }
        assertThrows(IllegalArgumentException.class, () -> new BodyDefinition(BodyType.DYNAMIC, Vector3.ZERO,
                Rotation.IDENTITY, List.of(), List.of(left), SurfaceMaterial.DEFAULT, 1));
    }

    @Test void boxImpactParametersSurviveNativeRayQuery() {
        PhysicsMaterial material = new PhysicsMaterial("test:wood", new SurfaceMaterial("test:wood", .7f,.55f,.08f),
                700,20,10,.35f,10,.12f,90);
        try (PhysicsWorld world = BACKEND.createWorld(WorldSettings.defaults())) {
            world.addBody(new BodyDefinition(BodyType.STATIC, Vector3.ZERO, Rotation.IDENTITY,
                    List.of(new BoxCollider("wood", Vector3.ZERO, new Vector3(.5,.5,.5), material)), SurfaceMaterial.DEFAULT, 1));
            assertEquals(material, world.raycast(new Vector3(0,2,0),new Vector3(0,-2,0)).orElseThrow().material());
            RayHit entry = world.raycast(new Vector3(0,2,0),new Vector3(0,-2,0)).orElseThrow();
            assertEquals(-.5, world.materialExit(entry,new Vector3(0,-1,0),2).orElseThrow().y(),1e-6);
            assertTrue(world.materialExit(entry,new Vector3(0,-1,0),.1).isEmpty());
            assertEquals(0, world.stats().nativeErrors());
        }
    }

    @Test void triangleMeshesCopyInputAndRejectUnsafeGeometry() {
        float[] vertices = {0,0,0, 1,0,0, 0,0,1};
        int[] triangles = {0,1,2};
        TriangleMeshCollider mesh = new TriangleMeshCollider("part", SurfaceMaterial.DEFAULT, vertices, triangles);
        vertices[0] = 8;
        triangles[0] = 100;
        mesh.vertices()[0] = 9;
        mesh.triangles()[0] = 100;
        assertEquals(0, mesh.vertices()[0]);
        assertEquals(0, mesh.triangles()[0]);
        assertThrows(IllegalArgumentException.class, () -> new TriangleMeshCollider("bad", SurfaceMaterial.DEFAULT,
                vertices, triangles));
    }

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

    @Test void limitedOffCenterImpulseAccountsForRotationAndRepeatedHitsInTheSameTick(){
        try(PhysicsWorld world=BACKEND.createWorld(WorldSettings.defaults())){
            double mass=.014,hx=.033,hy=.061,hz=.033;
            var body=world.addBody(BodyDefinition.box(BodyType.DYNAMIC,Vector3.ZERO,new Vector3(hx,hy,hz),(float)mass));
            for(int hit=0;hit<3;hit++){
                var before=world.state(body);double e0=energy(before,mass,hx,hy,hz);
                double spent=world.impulseAtLimited(body,new Vector3(0,.05,0),new Vector3(.5,0,0),.05);
                var after=world.state(body);double delta=energy(after,mass,hx,hy,hz)-e0;
                assertTrue(delta<=.05001,"rigid work="+delta);assertEquals(spent,delta,1e-5);
                assertTrue(after.angularVelocity().length()>0);
            }
            assertEquals(0,world.stats().nativeErrors());
        }
    }
    private static double energy(BodyState s,double m,double x,double y,double z){
        var v=s.velocity();var w=s.angularVelocity();
        return .5*m*v.length()*v.length()+m/6*((y*y+z*z)*w.x()*w.x()+(x*x+z*z)*w.y()*w.y()+(x*x+y*y)*w.z()*w.z());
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
