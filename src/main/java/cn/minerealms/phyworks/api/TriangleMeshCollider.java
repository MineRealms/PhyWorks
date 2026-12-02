package cn.minerealms.phyworks.api;

import java.util.Objects;

/** Static triangle-mesh shape. Mesh coordinates are local to the owning rigid body. */
public final class TriangleMeshCollider {
    private final String part;
    private final PhysicsMaterial material;
    private final float[] vertices;
    private final int[] triangles;

    public TriangleMeshCollider(String part, PhysicsMaterial material, float[] vertices, int[] triangles) {
        if (part == null || part.isBlank() || part.length() > 256)
            throw new IllegalArgumentException("part must contain 1..256 characters");
        this.part = part;
        this.material = Objects.requireNonNull(material, "material");
        Objects.requireNonNull(vertices, "vertices");
        Objects.requireNonNull(triangles, "triangles");
        if (vertices.length < 9 || vertices.length % 3 != 0 || vertices.length > 6_000_000
                || triangles.length < 3 || triangles.length % 3 != 0 || triangles.length > 18_000_000)
            throw new IllegalArgumentException("Triangle mesh exceeds its vertex or index limits");
        this.vertices = vertices.clone();
        this.triangles = triangles.clone();
        for (float value : this.vertices) if (!Float.isFinite(value) || Math.abs(value) > 8192)
            throw new IllegalArgumentException("Triangle mesh coordinates must be finite and within 8192m");
        int vertexCount = this.vertices.length / 3;
        for (int index : this.triangles) if (index < 0 || index >= vertexCount)
            throw new IllegalArgumentException("Triangle mesh index is outside the vertex array");
    }

    public TriangleMeshCollider(String part, SurfaceMaterial material, float[] vertices, int[] triangles) {
        this(part, PhysicsMaterial.contactOnly(material), vertices, triangles);
    }

    public String part() { return part; }
    public PhysicsMaterial material() { return material; }
    public float[] vertices() { return vertices.clone(); }
    public int[] triangles() { return triangles.clone(); }
    public int vertexCount() { return vertices.length / 3; }
    public int triangleCount() { return triangles.length / 3; }
}
