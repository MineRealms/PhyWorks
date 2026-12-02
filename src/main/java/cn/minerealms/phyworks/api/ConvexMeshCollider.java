package cn.minerealms.phyworks.api;

import java.util.Objects;

/** Bounded point cloud cooked once into a convex hull. Concave fragments require multiple hulls. */
public final class ConvexMeshCollider {
    private final String part;
    private final PhysicsMaterial material;
    private final float[] vertices;

    public ConvexMeshCollider(String part, PhysicsMaterial material, float[] vertices) {
        if (part == null || part.isBlank() || part.length() > 256)
            throw new IllegalArgumentException("part must contain 1..256 characters");
        Objects.requireNonNull(vertices, "vertices");
        if (vertices.length < 12 || vertices.length % 3 != 0 || vertices.length > 4096 * 3)
            throw new IllegalArgumentException("Convex hull needs 4..4096 points");
        this.part = part;
        this.material = Objects.requireNonNull(material, "material");
        this.vertices = vertices.clone();
        for (float value : this.vertices) if (!Float.isFinite(value) || Math.abs(value) > 8192)
            throw new IllegalArgumentException("Convex coordinates must be finite and within 8192m");
        validateVolume();
    }

    public String part() { return part; }
    public PhysicsMaterial material() { return material; }
    public float[] vertices() { return vertices.clone(); }
    public int vertexCount() { return vertices.length / 3; }

    private void validateVolume() {
        Vector3 origin = point(0), edge = null, normal = null;
        for (int i = 1; i < vertexCount(); i++) {
            Vector3 delta = point(i).subtract(origin);
            if (edge == null) {
                double length = delta.length();
                if (length > 1e-6) edge = delta.scale(1 / length);
            } else if (normal == null) {
                Vector3 cross = new Vector3(edge.y()*delta.z()-edge.z()*delta.y(),
                        edge.z()*delta.x()-edge.x()*delta.z(), edge.x()*delta.y()-edge.y()*delta.x());
                if (cross.length() > 1e-6) normal = cross.scale(1 / cross.length());
            } else if (Math.abs(normal.x()*delta.x()+normal.y()*delta.y()+normal.z()*delta.z()) > 1e-6) return;
        }
        throw new IllegalArgumentException("Convex point cloud must have nonzero three-dimensional volume");
    }

    private Vector3 point(int i) { return new Vector3(vertices[i*3], vertices[i*3+1], vertices[i*3+2]); }
}
