package cn.minerealms.phyworks.api;

import java.util.Optional;

/** Thread-confined world. All methods must run on the creating thread. SI units throughout. */
public interface PhysicsWorld extends AutoCloseable {
    BodyHandle addBody(BodyDefinition definition);
    void removeBody(BodyHandle handle);
    BodyState state(BodyHandle handle);
    void impulse(BodyHandle handle, Vector3 impulseNewtonSeconds);
    void impulseAt(BodyHandle handle, Vector3 worldPosition, Vector3 impulseNewtonSeconds);
    /** Apply a scaled impulse whose rigid kinetic increase fits this work budget; returns work spent. */
    double impulseAtLimited(BodyHandle handle,Vector3 worldPosition,Vector3 impulseNewtonSeconds,double availableJ);
    /** Restore authoritative motion after world load; angular velocity is radians/second. */
    void velocity(BodyHandle handle,Vector3 linear,Vector3 angular,boolean sleeping);
    void kinematicTarget(BodyHandle handle, Vector3 position, Rotation rotation);
    Optional<RayHit> raycast(Vector3 start, Vector3 end);
    /** Nonzero bit mask, initially 1. Affects ray selection only; physical collision filtering remains unchanged. */
    void queryLayer(BodyHandle body,int layerMask);
    /** Select bodies sharing any mask bit; zero selects none. The two-argument overload includes every layer. */
    Optional<RayHit> raycast(Vector3 start,Vector3 end,int layerMask);
    /** Exact local material exit when this backend owns the shape; empty means use the caller's open-surface policy. */
    default Optional<Vector3> materialExit(RayHit entry, Vector3 direction, double limitM) { return Optional.empty(); }
    /** Change integration quality without replacing bodies or resetting their motion. */
    void performance(PerformanceMode mode);
    /** Opt in to bounded native contact reports. Disabled by default; changing this clears pending reports. */
    void contactReporting(boolean enabled);
    int advance(double elapsedSeconds);
    /**
     * Consume contacts from the last advance, once, on the owner thread. A new
     * advance discards an undrained batch. Points whose body was removed are
     * omitted. Topology/body mutation must happen after advance returns.
     */
    ContactBatch drainContacts();
    WorldStats stats();
    @Override void close();
}
