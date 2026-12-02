package cn.minerealms.phyworks.api;

import java.util.List;
import java.util.Objects;

public record BodyDefinition(BodyType type, Vector3 position, Rotation rotation,
                             List<BoxCollider> colliders, SurfaceMaterial material, float massKg) {
    public BodyDefinition {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(rotation, "rotation");
        Objects.requireNonNull(material, "material");
        colliders = List.copyOf(colliders);
        if (colliders.isEmpty() || colliders.size() > 512 || !Float.isFinite(massKg)
                || massKg < 0.0001f || massKg > 100_000_000f) {
            throw new IllegalArgumentException("Body requires 1..512 colliders and a bounded positive mass");
        }
    }

    public static BodyDefinition box(BodyType type, Vector3 position, Vector3 halfExtents, float massKg) {
        return new BodyDefinition(type, position, Rotation.IDENTITY,
                List.of(new BoxCollider("body", Vector3.ZERO, halfExtents)), SurfaceMaterial.DEFAULT, massKg);
    }
}
