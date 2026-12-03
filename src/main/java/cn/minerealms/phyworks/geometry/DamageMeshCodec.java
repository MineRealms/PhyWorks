package cn.minerealms.phyworks.geometry;

import java.io.*;
import java.util.*;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;
import cn.minerealms.phyworks.api.Vector3;

/** One bounded compressed snapshot shared by persistence and replication. Encode/decode on workers. */
public final class DamageMeshCodec {
    public static final int MAX_ENCODED_BYTES=8*1024*1024;
    public static final int MAX_DECODED_BYTES=64*1024*1024;
    public static final int MAX_FRAGMENTS=32;
    private static final int MAGIC=0x50574431,MAGIC_V2=0x50574432,MAGIC_V3=0x50574433;
    public record Decoded(SolidGeometry.Mesh topology,SurfaceMesh surface,double supportEnergyJ,List<SupportFracture.Fragment> fragments) {
        public Decoded {fragments=validate(topology,surface,supportEnergyJ,fragments);}
        public Decoded(SolidGeometry.Mesh topology,SurfaceMesh surface,double supportEnergyJ,SupportFracture.Fragment fragment){
            this(topology,surface,supportEnergyJ,fragment==null?List.of():List.of(fragment));
        }
        public SupportFracture.Fragment fragment(){return fragments.isEmpty()?null:fragments.get(0);}
    }

    public static final class Encoded {
        private final byte[] bytes;
        public Encoded(byte[] bytes){
            if(bytes==null||bytes.length<1||bytes.length>MAX_ENCODED_BYTES)throw new IllegalArgumentException("Damage snapshot exceeds its compressed byte budget");
            this.bytes=bytes.clone();
        }
        public int size(){return bytes.length;}
        public byte[] bytes(){return bytes.clone();}
        public byte[] slice(int offset,int count){
            if(offset<0||count<0||offset>bytes.length-count)throw new IllegalArgumentException("Invalid snapshot slice");
            return Arrays.copyOfRange(bytes,offset,offset+count);
        }
    }

    public static Encoded encode(SolidGeometry.Mesh topology,SurfaceMesh surface){return encodeFragments(topology,surface,0,List.of());}
    public static Encoded encode(SolidGeometry.Mesh topology,SurfaceMesh surface,double energy,SupportFracture.Fragment fragment){
        return encodeFragments(topology,surface,energy,fragment==null?List.of():List.of(fragment));
    }
    public static Encoded encodeFragments(SolidGeometry.Mesh topology,SurfaceMesh surface,double energy,List<SupportFracture.Fragment> fragments){
        fragments=validate(topology,surface,energy,fragments);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();Deflater deflater=new Deflater(Deflater.BEST_SPEED);
        try{
            OutputStream bounded=new FilterOutputStream(bytes){
                @Override public void write(int value)throws IOException{check(1);out.write(value);}
                @Override public void write(byte[] data,int offset,int count)throws IOException{check(count);out.write(data,offset,count);}
                private void check(int count)throws IOException{if(bytes.size()+(long)count>MAX_ENCODED_BYTES)throw new IOException("Compressed damage byte budget exceeded");}
            };
            try(var output=new DataOutputStream(new BufferedOutputStream(new DeflaterOutputStream(bounded,deflater)))){
                output.writeInt(MAGIC_V3);writeMesh(output,topology,surface);output.writeDouble(energy);output.writeInt(fragments.size());
                for(var fragment:fragments){
                    output.writeInt(fragment.id());output.writeInt(fragment.parentId());output.writeInt(fragment.generation());
                    writeMesh(output,fragment.topology(),fragment.surface());
                    vector(output,fragment.center());vector(output,fragment.contact());vector(output,fragment.impulse());
                }
            }
            return new Encoded(bytes.toByteArray());
        }catch(IOException error){throw new IllegalArgumentException("Cannot encode damage snapshot",error);}
        finally{deflater.end();}
    }

    public static Decoded decode(Encoded encoded){
        try(var input=new DataInputStream(new BufferedInputStream(new InflaterInputStream(new ByteArrayInputStream(encoded.bytes))))){
            int magic=input.readInt();if(magic!=MAGIC&&magic!=MAGIC_V2&&magic!=MAGIC_V3)throw new IOException("Unknown damage snapshot format");
            Budget budget=new Budget();MeshPair anchor=readMesh(input,budget,magic==MAGIC_V3);
            double energy=magic==MAGIC?0:input.readDouble();checkEnergy(energy);
            List<SupportFracture.Fragment> fragments=new ArrayList<>();
            if(magic==MAGIC_V3){
                int count=input.readInt();if(count<0||count>MAX_FRAGMENTS)throw new IOException("Too many saved fragments");
                Set<Integer> ids=new HashSet<>();
                for(int i=0;i<count;i++){
                    int id=input.readInt(),parent=input.readInt(),generation=input.readInt();
                    if(!ids.add(id))throw new IOException("Duplicate saved fragment identity");
                    MeshPair piece=readMesh(input,budget,false);
                    fragments.add(new SupportFracture.Fragment(id,parent,generation,piece.topology(),piece.surface(),vector(input),vector(input),vector(input)));
                }
            }else if(magic==MAGIC_V2&&input.readBoolean()){
                MeshPair piece=readMesh(input,budget,false);
                fragments.add(new SupportFracture.Fragment(piece.topology(),piece.surface(),vector(input),vector(input),vector(input)));
            }
            if(input.read()!=-1)throw new IOException("Trailing damage snapshot data");
            return new Decoded(anchor.topology(),anchor.surface(),energy,fragments);
        }catch(IOException error){throw new IllegalArgumentException("Invalid compressed damage snapshot",error);}
    }

    private record MeshPair(SolidGeometry.Mesh topology,SurfaceMesh surface){}
    private static List<SupportFracture.Fragment> validate(SolidGeometry.Mesh topology,SurfaceMesh surface,double energy,List<SupportFracture.Fragment> fragments){
        Objects.requireNonNull(topology);Objects.requireNonNull(surface);checkEnergy(energy);fragments=List.copyOf(fragments);
        if(fragments.size()>MAX_FRAGMENTS)throw new IllegalArgumentException("Too many fragments");
        boolean empty=topology.vertexCount()==0&&topology.triangleCount()==0;
        if(empty!=surface.isEmpty()||!Double.isFinite(topology.volumeM3())||empty&&topology.volumeM3()!=0||!empty&&topology.volumeM3()<=0)
            throw new IllegalArgumentException("Invalid anchored damage mesh");
        long bytes=topology.byteSize()+surface.byteSize();Set<Integer> ids=new HashSet<>();
        for(var piece:fragments){if(!ids.add(piece.id()))throw new IllegalArgumentException("Duplicate fragment identity");bytes+=piece.byteSize();}
        if(bytes>MAX_DECODED_BYTES)throw new IllegalArgumentException("Combined damage geometry budget exceeded");
        return fragments;
    }
    private static void checkEnergy(double energy){if(!Double.isFinite(energy)||energy<0||energy>1e12)throw new IllegalArgumentException("Invalid accumulated fracture energy");}
    private static void writeMesh(DataOutputStream output,SolidGeometry.Mesh topology,SurfaceMesh surface)throws IOException{
        output.writeDouble(topology.volumeM3());write(output,topology.vertices());write(output,topology.triangles());
        write(output,surface.vertices());write(output,surface.triangles());write(output,surface.normals());write(output,surface.texCoords());write(output,surface.colors());
    }
    private static MeshPair readMesh(DataInputStream input,Budget budget,boolean allowEmpty)throws IOException{
        double volume=input.readDouble();if(!Double.isFinite(volume)||volume<0||volume>1e12||!allowEmpty&&volume==0)throw new IOException("Invalid saved solid volume");
        float[] v=floats(input,budget,2_250_000);int[] t=indices(input,budget,allowEmpty);
        new SurfaceMesh(v,t,null,null,null);boolean empty=v.length==0&&t.length==0;
        if(empty!=(volume==0)||empty&&!allowEmpty)throw new IOException("Empty solid metadata mismatch");
        float[] sv=floats(input,budget,2_250_000);int[] st=indices(input,budget,allowEmpty);int n=sv.length/3;
        SurfaceMesh surface=new SurfaceMesh(sv,st,attribute(input,budget,n*3),attribute(input,budget,n*2),attribute(input,budget,n*4));
        if(surface.isEmpty()!=empty)throw new IOException("Render and collision emptiness mismatch");
        return new MeshPair(new SolidGeometry.Mesh(v,t,volume),surface);
    }
    private static final class Budget{
        long remaining=MAX_DECODED_BYTES;
        void take(int count)throws IOException{long bytes=4L*count;if(count<0||bytes>remaining)throw new IOException("Combined damage allocation budget exceeded");remaining-=bytes;}
    }
    private static void write(DataOutputStream output,float[] values)throws IOException{output.writeInt(values.length);for(float value:values)output.writeFloat(value);}
    private static void write(DataOutputStream output,int[] values)throws IOException{output.writeInt(values.length);for(int value:values)output.writeInt(value);}
    private static void vector(DataOutputStream output,Vector3 value)throws IOException{output.writeDouble(value.x());output.writeDouble(value.y());output.writeDouble(value.z());}
    private static Vector3 vector(DataInputStream input)throws IOException{return new Vector3(input.readDouble(),input.readDouble(),input.readDouble());}
    private static float[] floats(DataInputStream input,Budget budget,int max)throws IOException{
        int count=input.readInt();if(count<0||count>max)throw new IOException("Damage float array budget exceeded");budget.take(count);
        float[] values=new float[count];for(int i=0;i<count;i++)values[i]=input.readFloat();return values;
    }
    private static float[] attribute(DataInputStream input,Budget budget,int expected)throws IOException{
        int count=input.readInt();if(count!=0&&count!=expected)throw new IOException("Invalid saved attribute size");budget.take(count);
        float[] values=new float[count];for(int i=0;i<count;i++)values[i]=input.readFloat();return values;
    }
    private static int[] indices(DataInputStream input,Budget budget,boolean allowEmpty)throws IOException{
        int count=input.readInt();if(count<0||count%3!=0||count>750_000||!allowEmpty&&count<3)throw new IOException("Damage index budget exceeded");budget.take(count);
        int[] values=new int[count];for(int i=0;i<count;i++)values[i]=input.readInt();return values;
    }
    private DamageMeshCodec(){}
}
