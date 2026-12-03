package cn.minerealms.phyworks.geometry;

import cn.minerealms.phyworks.api.Vector3;

import java.lang.ref.Cleaner;
import java.util.Arrays;
import java.util.List;

/** Resident C++ solid. Topology operations are explicit, bounded, and preserve the previous solid on failure. */
public final class SolidGeometry implements AutoCloseable {
    private static final Cleaner CLEANER = Cleaner.create();
    private final long handle;
    private final Cleaner.Cleanable cleanable;
    private boolean closed;

    public record Mesh(float[] vertices, int[] triangles, double volumeM3) {
        public Mesh {
            vertices = vertices.clone();
            triangles = triangles.clone();
        }
        @Override public float[] vertices() { return vertices.clone(); }
        @Override public int[] triangles() { return triangles.clone(); }
        public int vertexCount() { return vertices.length / 3; }
        public int triangleCount() { return triangles.length / 3; }
        public long byteSize() { return 4L * (vertices.length + triangles.length); }
    }

    private SolidGeometry(long handle) {
        if (handle == 0) throw new IllegalStateException("Native solid was not created");
        this.handle = handle;
        cleanable = CLEANER.register(this, () -> NativeGeometry.destroySolid(handle));
    }

    public static SolidGeometry mesh(float[] vertices, int[] triangles) {
        if (!NativeGeometry.available()) throw new IllegalStateException("Solid destruction requires the PhyWorks C++ geometry library");
        return new SolidGeometry(NativeGeometry.createSolid(vertices, triangles));
    }

    public synchronized double volumeM3() {
        checkOpen();
        return NativeGeometry.solidVolume(handle);
    }

    /** Cheap native copy-on-write candidate for a damage transaction; this solid remains unchanged. */
    public synchronized SolidGeometry copy() {
        checkOpen();
        return new SolidGeometry(NativeGeometry.copySolid(handle));
    }

    /** Radii are in metres. Entry/exit point order defines the cone's orientation. */
    public synchronized double cutTunnel(Vector3 entry, Vector3 exit, double entryRadiusM, double exitRadiusM, int segments) {
        checkOpen();
        return NativeGeometry.cutTunnel(handle, new double[]{entry.x(), entry.y(), entry.z(), exit.x(), exit.y(), exit.z(),
                entryRadiusM, exitRadiusM, segments});
    }
    public synchronized double raiseRim(Vector3 center,Vector3 outward,double radius,double height,double volumeBudget,int segments){
        checkOpen();
        return NativeGeometry.raiseRim(handle,new double[]{center.x(),center.y(),center.z(),outward.x(),outward.y(),outward.z(),radius,height,volumeBudget,segments});
    }

    /** Returns two independently owned fragments. The original solid stays intact. */
    public synchronized List<SolidGeometry> splitByPlane(Vector3 normal, double offsetM) {
        checkOpen();
        long[] fragments = NativeGeometry.splitByPlane(handle, new double[]{normal.x(), normal.y(), normal.z(), offsetM});
        try {
            return List.of(new SolidGeometry(fragments[0]), new SolidGeometry(fragments[1]));
        } catch (RuntimeException | Error failure) {
            for (long fragment : fragments) NativeGeometry.destroySolid(fragment);
            throw failure;
        }
    }

    public synchronized Mesh snapshot() {
        checkOpen();
        float[] packed = NativeGeometry.exportSolid(handle);
        int vertexCount = (int) packed[0], indexCount = (int) packed[1];
        int offset = 3 + vertexCount * 3;
        if (vertexCount < 0 || vertexCount > 750_000 || indexCount < 0 || indexCount > 750_000
                || packed.length != offset + indexCount) throw new IllegalStateException("Malformed native mesh snapshot");
        int[] triangles = new int[indexCount];
        for (int i = 0; i < indexCount; i++) triangles[i] = (int) packed[offset + i];
        return new Mesh(Arrays.copyOfRange(packed, 3, offset), triangles, NativeGeometry.solidVolume(handle));
    }

    private void checkOpen() { if (closed) throw new IllegalStateException("Solid geometry is closed"); }
    @Override public synchronized void close() { if (!closed) { closed = true; cleanable.clean(); } }
}
