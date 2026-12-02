package cn.minerealms.phyworks.core;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.backend.physx.PhysXBackend;

/** Bounded native check, also callable inside a real dedicated server. */
public final class NativeSmoke {
    public record Result(double restHeight, double upwardVelocity, long steps, long nanos) { }

    public static void main(String[] args) {
        System.out.println("PHYWORKS_RELEASE_NATIVE_PASS " + run());
        try(var geometry=cn.minerealms.phyworks.geometry.FrozenGeometry.boxes(new float[]{0,0,0,1,1,1,1,0,0,2,1,1})) {
            double distance=geometry.exit(new Vector3(.001,.5,.5),new Vector3(1,0,0),4);
            if(Math.abs(distance-1.999)>1e-6)throw new IllegalStateException("Packaged geometry query failed");
            System.out.println("PHYWORKS_RELEASE_GEOMETRY_PASS "+cn.minerealms.phyworks.geometry.NativeGeometry.status());
        }
    }

    public static Result run() {
        long start = System.nanoTime();
        try (PhysicsWorld world = new PhysXBackend().createWorld(WorldSettings.defaults())) {
            world.addBody(BodyDefinition.box(BodyType.STATIC, new Vector3(0, -0.5, 0), new Vector3(4, 0.5, 4), 1));
            BodyHandle box = world.addBody(BodyDefinition.box(BodyType.DYNAMIC, new Vector3(0, 3, 0), new Vector3(0.5, 0.5, 0.5), 2));
            for (int i = 0; i < 80; i++) world.advance(0.05);
            double height = world.state(box).position().y();
            RayHit hit = world.raycast(new Vector3(0, 3, 0), new Vector3(0, -2, 0)).orElseThrow();
            if (Math.abs(height - 0.5) > 0.03 || !hit.body().equals(box)) {
                throw new IllegalStateException("Native contact/query check failed; height=" + height);
            }
            world.impulse(box, new Vector3(0, 8, 0));
            world.advance(0.05);
            double velocity = world.state(box).velocity().y();
            if (velocity <= 3 || world.stats().nativeErrors() != 0) {
                throw new IllegalStateException("Native impulse/error check failed; velocity=" + velocity);
            }
            return new Result(height, velocity, world.stats().steps(), System.nanoTime() - start);
        }
    }

    private NativeSmoke() { }
}
