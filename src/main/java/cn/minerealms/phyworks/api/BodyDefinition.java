package cn.minerealms.phyworks.api;

import java.util.List;
import java.util.Objects;
import java.util.HashSet;

public record BodyDefinition(BodyType type, Vector3 position, Rotation rotation,
                             List<BoxCollider> colliders, List<TriangleMeshCollider> triangleMeshes,
                             List<ConvexMeshCollider> convexMeshes,
                             SurfaceMaterial material, float massKg) {
    public BodyDefinition(BodyType type, Vector3 position, Rotation rotation, List<BoxCollider> colliders,
                         SurfaceMaterial material, float massKg) {
        this(type, position, rotation, colliders, List.of(), List.of(), material, massKg);
    }

    public BodyDefinition(BodyType type, Vector3 position, Rotation rotation, List<BoxCollider> colliders,
                          List<TriangleMeshCollider> triangleMeshes, SurfaceMaterial material, float massKg) {
        this(type, position, rotation, colliders, triangleMeshes, List.of(), material, massKg);
    }

    public BodyDefinition {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(rotation, "rotation");
        Objects.requireNonNull(material, "material");
        colliders = List.copyOf(colliders);
        triangleMeshes = List.copyOf(triangleMeshes);
        convexMeshes = List.copyOf(convexMeshes);
        int shapeCount = colliders.size() + triangleMeshes.size() + convexMeshes.size();
        int shapeLimit = type == BodyType.STATIC ? 4096 : 512;
        if (shapeCount == 0 || shapeCount > shapeLimit || (type != BodyType.STATIC && !triangleMeshes.isEmpty())
                || !Float.isFinite(massKg)
                || massKg < 0.0001f || massKg > 100_000_000f) {
            throw new IllegalArgumentException("Body has an invalid shape count/type or mass");
        }
        HashSet<String> parts = new HashSet<>();
        for (BoxCollider box : colliders) if (!parts.add(box.part())) throw new IllegalArgumentException("Collider part IDs must be unique per body");
        for (TriangleMeshCollider mesh : triangleMeshes) if (!parts.add(mesh.part())) throw new IllegalArgumentException("Collider part IDs must be unique per body");
        for (ConvexMeshCollider mesh : convexMeshes) if (!parts.add(mesh.part())) throw new IllegalArgumentException("Collider part IDs must be unique per body");
    }

    public static BodyDefinition box(BodyType type, Vector3 position, Vector3 halfExtents, float massKg) {
        return new BodyDefinition(type, position, Rotation.IDENTITY,
                List.of(new BoxCollider("body", Vector3.ZERO, halfExtents)), SurfaceMaterial.DEFAULT, massKg);
    }
}
