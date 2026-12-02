package cn.minerealms.phyworks.api;

import java.util.Optional;

/** Thread-confined world. All methods must run on the creating thread. SI units throughout. */
public interface PhysicsWorld extends AutoCloseable {
    BodyHandle addBody(BodyDefinition definition);
    void removeBody(BodyHandle handle);
    BodyState state(BodyHandle handle);
    void impulse(BodyHandle handle, Vector3 impulseNewtonSeconds);
    void kinematicTarget(BodyHandle handle, Vector3 position, Rotation rotation);
    Optional<RayHit> raycast(Vector3 start, Vector3 end);
    int advance(double elapsedSeconds);
    WorldStats stats();
    @Override void close();
}
