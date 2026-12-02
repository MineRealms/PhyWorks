package cn.minerealms.phyworks.api;

import java.util.Objects;

/** Local-space box dimensions are half-extents, in meters. */
public record BoxCollider(String part, Vector3 offset, Vector3 halfExtents, PhysicsMaterial material) {
    /** A null material inherits the body's contact material and default impact parameters. */
    public BoxCollider(String part, Vector3 offset, Vector3 halfExtents) {
        this(part, offset, halfExtents, null);
    }

    public BoxCollider {
        Objects.requireNonNull(part, "part");
        Objects.requireNonNull(offset, "offset");
        Objects.requireNonNull(halfExtents, "halfExtents");
        if (part.isBlank() || part.length() > 256 || offset.length() > 256
                || halfExtents.x() < 0.005 || halfExtents.y() < 0.005 || halfExtents.z() < 0.005
                || halfExtents.x() > 128 || halfExtents.y() > 128 || halfExtents.z() > 128) {
            throw new IllegalArgumentException("Collider dimensions or part id exceed supported limits");
        }
    }
}
