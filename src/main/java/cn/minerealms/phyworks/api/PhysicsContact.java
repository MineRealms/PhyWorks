package cn.minerealms.phyworks.api;

import java.util.Objects;

/**
 * A native contact point, copied after a completed fixed substep. Normal points
 * from B to A; impulse is the native normal impulse on A (its opposite acts on B).
 * Closing speed is -(pointVelocityA-pointVelocityB).normal: positive approaches,
 * negative separates. Velocities and centers of mass are sampled before the
 * substep, including angular motion; this is not solver pre-velocity or measured
 * dissipated energy. Resting support impulse alone does not imply impact work.
 * For a pair containing a kinematic body, closingSpeedAvailable is false and
 * speed is zero: a queued target changes native velocity during simulation, and
 * this binding does not expose the contact's solver velocity stream.
 */
public record PhysicsContact(BodyHandle bodyA, String partA, BodyHandle bodyB, String partB,
                             Vector3 position, Vector3 normal, Vector3 impulse,
                             double closingSpeedMps, boolean closingSpeedAvailable, long step) {
    public PhysicsContact(BodyHandle bodyA, String partA, BodyHandle bodyB, String partB,
                          Vector3 position, Vector3 normal, Vector3 impulse, double closingSpeedMps, long step) {
        this(bodyA,partA,bodyB,partB,position,normal,impulse,closingSpeedMps,true,step);
    }

    public PhysicsContact {
        Objects.requireNonNull(bodyA);Objects.requireNonNull(bodyB);
        Objects.requireNonNull(partA);Objects.requireNonNull(partB);
        Objects.requireNonNull(position);Objects.requireNonNull(normal);Objects.requireNonNull(impulse);
        if (!Double.isFinite(closingSpeedMps) || (!closingSpeedAvailable && closingSpeedMps != 0) || step < 1)
            throw new IllegalArgumentException("Invalid contact motion/step");
    }
}
