package cn.minerealms.phyworks.geometry;

import java.io.*;
import java.util.Arrays;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/** One bounded compressed snapshot shared by persistence and replication. Encode/decode on workers. */
public final class DamageMeshCodec {
    public static final int MAX_ENCODED_BYTES = 8 * 1024 * 1024;
    private static final int MAGIC = 0x50574431;
    public record Decoded(SolidGeometry.Mesh topology, SurfaceMesh surface) { }

    public static final class Encoded {
        private final byte[] bytes;
        public Encoded(byte[] bytes) {
            if (bytes == null || bytes.length < 1 || bytes.length > MAX_ENCODED_BYTES)
                throw new IllegalArgumentException("Damage snapshot exceeds its compressed byte budget");
            this.bytes = bytes.clone();
        }
        public int size() { return bytes.length; }
        public byte[] bytes() { return bytes.clone(); }
        public byte[] slice(int offset, int count) {
            if (offset < 0 || count < 0 || offset > bytes.length - count) throw new IllegalArgumentException("Invalid snapshot slice");
            return Arrays.copyOfRange(bytes, offset, offset + count);
        }
    }

    public static Encoded encode(SolidGeometry.Mesh topology, SurfaceMesh surface) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try {
            OutputStream bounded = new FilterOutputStream(bytes) {
                @Override public void write(int value) throws IOException { check(1); out.write(value); }
                @Override public void write(byte[] data, int offset, int count) throws IOException { check(count); out.write(data, offset, count); }
                private void check(int count) throws IOException {
                    if (bytes.size() + (long) count > MAX_ENCODED_BYTES) throw new IOException("Compressed damage byte budget exceeded");
                }
            };
            try (var output = new DataOutputStream(new BufferedOutputStream(new DeflaterOutputStream(bounded, deflater)))) {
                output.writeInt(MAGIC); output.writeDouble(topology.volumeM3());
                write(output, topology.vertices()); write(output, topology.triangles());
                write(output, surface.vertices()); write(output, surface.triangles());
                write(output, surface.normals()); write(output, surface.texCoords()); write(output, surface.colors());
            }
            return new Encoded(bytes.toByteArray());
        } catch (IOException error) { throw new IllegalArgumentException("Cannot encode damage snapshot", error); }
        finally { deflater.end(); }
    }

    public static Decoded decode(Encoded encoded) {
        try (var input = new DataInputStream(new BufferedInputStream(new InflaterInputStream(new ByteArrayInputStream(encoded.bytes))))) {
            if (input.readInt() != MAGIC) throw new IOException("Unknown damage snapshot format");
            double volume = input.readDouble();
            if (!Double.isFinite(volume) || volume <= 0 || volume > 1e12) throw new IOException("Invalid saved solid volume");
            float[] positions = floats(input, 2_250_000); int[] triangles = indices(input);
            // Validate topology before accepting a second potentially large geometry allocation.
            new SurfaceMesh(positions, triangles, null, null, null);
            SolidGeometry.Mesh topology = new SolidGeometry.Mesh(positions, triangles, volume);
            float[] surfacePositions = floats(input, 2_250_000); int[] surfaceTriangles = indices(input);
            int vertices = surfacePositions.length / 3;
            float[] normals = attribute(input, vertices * 3), uv = attribute(input, vertices * 2), colors = attribute(input, vertices * 4);
            SurfaceMesh surface = new SurfaceMesh(surfacePositions, surfaceTriangles, normals, uv, colors);
            if (input.read() != -1) throw new IOException("Trailing damage snapshot data");
            return new Decoded(topology, surface);
        } catch (IOException error) { throw new IllegalArgumentException("Invalid compressed damage snapshot", error); }
    }

    private static void write(DataOutputStream output, float[] values) throws IOException {
        output.writeInt(values.length); for (float value : values) output.writeFloat(value);
    }
    private static void write(DataOutputStream output, int[] values) throws IOException {
        output.writeInt(values.length); for (int value : values) output.writeInt(value);
    }
    private static float[] floats(DataInputStream input, int max) throws IOException {
        int count = input.readInt();
        if (count < 0 || count > max) throw new IOException("Damage float array budget exceeded");
        float[] values = new float[count]; for (int i = 0; i < count; i++) values[i] = input.readFloat(); return values;
    }
    private static float[] attribute(DataInputStream input, int expected) throws IOException {
        int count = input.readInt();
        if (count != 0 && count != expected) throw new IOException("Invalid saved attribute size");
        float[] values = new float[count]; for (int i = 0; i < count; i++) values[i] = input.readFloat(); return values;
    }
    private static int[] indices(DataInputStream input) throws IOException {
        int count = input.readInt();
        if (count < 3 || count % 3 != 0 || count > 750_000) throw new IOException("Damage index budget exceeded");
        int[] values = new int[count]; for (int i = 0; i < count; i++) values[i] = input.readInt(); return values;
    }
    private DamageMeshCodec() { }
}
