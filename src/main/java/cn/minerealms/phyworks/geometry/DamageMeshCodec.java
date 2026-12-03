package cn.minerealms.phyworks.geometry;

import java.io.*;
import java.util.Arrays;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;
import cn.minerealms.phyworks.api.Vector3;

/** One bounded compressed snapshot shared by persistence and replication. Encode/decode on workers. */
public final class DamageMeshCodec {
    public static final int MAX_ENCODED_BYTES = 8 * 1024 * 1024;
    private static final int MAGIC = 0x50574431;
    private static final int MAGIC_V2=0x50574432;
    public record Decoded(SolidGeometry.Mesh topology, SurfaceMesh surface,double supportEnergyJ,SupportFracture.Fragment fragment) { }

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
        return encode(topology,surface,0,null);
    }
    public static Encoded encode(SolidGeometry.Mesh topology,SurfaceMesh surface,double supportEnergyJ,SupportFracture.Fragment fragment){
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
                output.writeInt(MAGIC_V2); output.writeDouble(topology.volumeM3());
                write(output, topology.vertices()); write(output, topology.triangles());
                write(output, surface.vertices()); write(output, surface.triangles());
                write(output, surface.normals()); write(output, surface.texCoords()); write(output, surface.colors());
                output.writeDouble(supportEnergyJ);output.writeBoolean(fragment!=null);
                if(fragment!=null){
                    var t=fragment.topology();var s=fragment.surface();output.writeDouble(t.volumeM3());
                    write(output,t.vertices());write(output,t.triangles());write(output,s.vertices());write(output,s.triangles());
                    write(output,s.normals());write(output,s.texCoords());write(output,s.colors());
                    vector(output,fragment.center());vector(output,fragment.contact());vector(output,fragment.impulse());
                }
            }
            return new Encoded(bytes.toByteArray());
        } catch (IOException error) { throw new IllegalArgumentException("Cannot encode damage snapshot", error); }
        finally { deflater.end(); }
    }

    public static Decoded decode(Encoded encoded) {
        try (var input = new DataInputStream(new BufferedInputStream(new InflaterInputStream(new ByteArrayInputStream(encoded.bytes))))) {
            int magic=input.readInt();if (magic != MAGIC&&magic!=MAGIC_V2) throw new IOException("Unknown damage snapshot format");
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
            double energy=magic==MAGIC?0:input.readDouble();
            if(!Double.isFinite(energy)||energy<0||energy>1e12)throw new IOException("Invalid accumulated support energy");
            SupportFracture.Fragment fragment=null;
            if(magic==MAGIC_V2&&input.readBoolean()){
                double fragmentVolume=input.readDouble();
                if(!Double.isFinite(fragmentVolume)||fragmentVolume<=0||fragmentVolume>1e12)throw new IOException("Invalid fragment volume");
                float[] fv=floats(input,2_250_000);int[] ft=indices(input);new SurfaceMesh(fv,ft,null,null,null);
                float[] sv=floats(input,2_250_000);int[] st=indices(input);int n=sv.length/3;
                var fs=new SurfaceMesh(sv,st,attribute(input,n*3),attribute(input,n*2),attribute(input,n*4));
                fragment=new SupportFracture.Fragment(new SolidGeometry.Mesh(fv,ft,fragmentVolume),fs,vector(input),vector(input),vector(input));
            }
            if (input.read() != -1) throw new IOException("Trailing damage snapshot data");
            return new Decoded(topology, surface,energy,fragment);
        } catch (IOException error) { throw new IllegalArgumentException("Invalid compressed damage snapshot", error); }
    }

    private static void write(DataOutputStream output, float[] values) throws IOException {
        output.writeInt(values.length); for (float value : values) output.writeFloat(value);
    }
    private static void vector(DataOutputStream output,Vector3 value)throws IOException{output.writeDouble(value.x());output.writeDouble(value.y());output.writeDouble(value.z());}
    private static Vector3 vector(DataInputStream input)throws IOException{return new Vector3(input.readDouble(),input.readDouble(),input.readDouble());}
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
