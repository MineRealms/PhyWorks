package cn.minerealms.phyworks.geometry;

/** Immutable model-local render/collision snapshot. Optional attributes use empty arrays. */
public record SurfaceMesh(float[] vertices, int[] triangles, float[] normals, float[] texCoords, float[] colors) {
    public SurfaceMesh {
        if (vertices == null || vertices.length % 3 != 0 || vertices.length > 2_250_000
                || triangles == null || triangles.length % 3 != 0 || triangles.length > 750_000
                || (vertices.length == 0) != (triangles.length == 0) || vertices.length != 0 && vertices.length < 9)
            throw new IllegalArgumentException("Surface mesh exceeds its topology budget");
        vertices = vertices.clone(); triangles = triangles.clone();
        for (float value : vertices) if (!Float.isFinite(value) || Math.abs(value) > 8192)
            throw new IllegalArgumentException("Invalid surface coordinate");
        for (int index : triangles) if (index < 0 || index >= vertices.length / 3)
            throw new IllegalArgumentException("Invalid surface index");
        normals = attribute(normals, vertices.length);
        texCoords = attribute(texCoords, vertices.length / 3 * 2);
        colors = attribute(colors, vertices.length / 3 * 4);
    }

    private static float[] attribute(float[] source, int expected) {
        if (source == null || source.length == 0) return new float[0];
        if (source.length != expected) throw new IllegalArgumentException("Invalid surface attribute length");
        float[] copy = source.clone();
        for (float value : copy) if (!Float.isFinite(value)) throw new IllegalArgumentException("Nonfinite surface attribute");
        return copy;
    }

    @Override public float[] vertices() { return vertices.clone(); }
    @Override public int[] triangles() { return triangles.clone(); }
    @Override public float[] normals() { return normals.clone(); }
    @Override public float[] texCoords() { return texCoords.clone(); }
    @Override public float[] colors() { return colors.clone(); }
    public long byteSize() { return 4L * (vertices.length + triangles.length + normals.length + texCoords.length + colors.length); }
    public static SurfaceMesh empty(){return new SurfaceMesh(new float[0],new int[0],null,null,null);}
    public boolean isEmpty(){return triangles.length==0;}
}
