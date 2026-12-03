package cn.minerealms.phyworks.geometry;

import cn.minerealms.phyworks.api.Vector3;
import java.lang.ref.Cleaner;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** One upload per frozen mesh/compound, shared by instances; explicit close at world teardown. */
public final class FrozenGeometry implements AutoCloseable {
    public record Contact(Vector3 position,Vector3 normal,double distance){}
    private static final Cleaner CLEANER = Cleaner.create();
    private static final double EPSILON = 1e-7;
    private final float[] values;
    private final int[] indices;
    private final Cleaner.Cleanable cleanable;
    private final long handle;
    private boolean closed;

    private FrozenGeometry(float[] values, int[] indices) {
        this.values = values.clone(); this.indices = indices == null ? null : indices.clone();
        validate();
        handle = NativeGeometry.available() ? indices == null ? NativeGeometry.createBoxes(this.values)
                : NativeGeometry.createMesh(this.values, this.indices) : 0;
        long ownedHandle = handle;
        cleanable = CLEANER.register(this, () -> { if (ownedHandle != 0) NativeGeometry.destroy(ownedHandle); });
    }

    public static FrozenGeometry mesh(float[] vertices, int[] indices) { return new FrozenGeometry(vertices, indices); }
    public static FrozenGeometry boxes(float[] bounds) { return new FrozenGeometry(bounds, null); }

    /** Each ray is start XYZ, normalized direction XYZ, maximum distance; result is +infinity if no exit. */
    public synchronized double[] exits(double[] rays) {
        if (closed) throw new IllegalStateException("Geometry is closed");
        if (rays.length % 7 != 0 || rays.length > 8192 * 7) throw new IllegalArgumentException("Invalid thickness batch");
        for (int i = 0; i < rays.length; i += 7) {
            for (int j = 0; j < 7; j++) if (!Double.isFinite(rays[i+j])) throw new IllegalArgumentException("Nonfinite ray");
            double norm=rays[i+3]*rays[i+3]+rays[i+4]*rays[i+4]+rays[i+5]*rays[i+5];
            if (Math.abs(norm-1)>1e-5 || rays[i+6]<=0 || rays[i+6]>64) throw new IllegalArgumentException("Invalid thickness ray");
        }
        double[] result = new double[rays.length/7];
        if (handle != 0) NativeGeometry.query(handle, rays, result);
        else for (int i=0;i<result.length;i++) result[i]=javaExit(rays,i*7);
        return result;
    }

    public double exit(Vector3 from, Vector3 direction, double limit) {
        return exits(new double[]{from.x(),from.y(),from.z(),direction.x(),direction.y(),direction.z(),limit})[0];
    }

    /** Exact nearest front-facing triangle, in mesh-local coordinates. Box compounds use exit() instead. */
    public Optional<Contact> raycast(Vector3 start,Vector3 normalizedDirection,double limitM){
        return raycasts(new double[]{start.x(),start.y(),start.z(),normalizedDirection.x(),normalizedDirection.y(),normalizedDirection.z(),limitM}).get(0);
    }

    /** Up to 8192 rays, each start XYZ, normalized direction XYZ, limit. One JNI transfer per batch. */
    public synchronized List<Optional<Contact>> raycasts(double[] rays){
        if(closed)throw new IllegalStateException("Geometry is closed");
        if(indices==null)throw new IllegalStateException("Exact surface raycast requires triangle geometry");
        if(rays==null||rays.length%7!=0||rays.length>8192*7)throw new IllegalArgumentException("Invalid surface ray batch");
        for(int i=0;i<rays.length;i+=7){
            for(int j=0;j<7;j++)if(!Double.isFinite(rays[i+j]))throw new IllegalArgumentException("Nonfinite surface ray");
            double norm=rays[i+3]*rays[i+3]+rays[i+4]*rays[i+4]+rays[i+5]*rays[i+5];
            if(Math.abs(norm-1)>1e-5||rays[i+6]<=0||rays[i+6]>64
                    ||Math.max(Math.abs(rays[i]),Math.max(Math.abs(rays[i+1]),Math.abs(rays[i+2])))>1_000_000)
                throw new IllegalArgumentException("Invalid surface ray");
        }
        var result=new ArrayList<Optional<Contact>>(rays.length/7);
        if(handle!=0){
            double[] output=new double[rays.length];NativeGeometry.raycast(handle,rays,output);
            for(int i=0;i<output.length;i+=7)result.add(Double.isInfinite(output[i])?Optional.empty():Optional.of(new Contact(
                    new Vector3(output[i+1],output[i+2],output[i+3]),new Vector3(output[i+4],output[i+5],output[i+6]),output[i])));
        }else for(int i=0;i<rays.length;i+=7)result.add(javaRaycast(rays,i));
        return List.copyOf(result);
    }

    private Optional<Contact> javaRaycast(double[] ray,int r){
        Vector3 start=new Vector3(ray[r],ray[r+1],ray[r+2]),dir=new Vector3(ray[r+3],ray[r+4],ray[r+5]);
        double best=Double.POSITIVE_INFINITY;Vector3 normal=null;
        for(int i=0;i<indices.length;i+=3){
            Vector3 a=vertex(indices[i]),e1=vertex(indices[i+1]).subtract(a),e2=vertex(indices[i+2]).subtract(a),n=cross(e1,e2);
            if(dot(n,dir)>=-1e-14)continue;
            Vector3 p=cross(dir,e2);double determinant=dot(e1,p);
            if(Math.abs(determinant)<1e-14)continue;
            Vector3 t=start.subtract(a);double u=dot(t,p)/determinant;
            if(u < -EPSILON||u>1+EPSILON)continue;
            Vector3 q=cross(t,e1);double v=dot(dir,q)/determinant;
            if(v < -EPSILON||u+v>1+EPSILON)continue;
            double distance=dot(e2,q)/determinant;
            if(distance>=0&&distance<=ray[r+6]&&distance<best){best=distance;normal=n.scale(1/n.length());}
        }
        return normal==null?Optional.empty():Optional.of(new Contact(start.add(dir.scale(best)),normal,best));
    }

    private double javaExit(double[] ray, int r) {
        if (indices != null) {
            double best=Double.POSITIVE_INFINITY;
            Vector3 start=new Vector3(ray[r],ray[r+1],ray[r+2]),dir=new Vector3(ray[r+3],ray[r+4],ray[r+5]);
            for(int i=0;i<indices.length;i+=3) {
                Vector3 a=vertex(indices[i]),e1=vertex(indices[i+1]).subtract(a),e2=vertex(indices[i+2]).subtract(a);
                if(dot(cross(e1,e2),dir)<=1e-14)continue;
                Vector3 p=cross(dir,e2);double determinant=dot(e1,p);
                if(Math.abs(determinant)<1e-14)continue;
                Vector3 t=start.subtract(a);double u=dot(t,p)/determinant;
                if(u < -EPSILON || u>1+EPSILON)continue;
                Vector3 q=cross(t,e1);double v=dot(dir,q)/determinant;
                if(v < -EPSILON || u+v>1+EPSILON)continue;
                double distance=dot(e2,q)/determinant;
                if(distance>EPSILON&&distance<=ray[r+6])best=Math.min(best,distance);
            }
            return best;
        }
        var intervals=new ArrayList<double[]>();
        for(int i=0;i<values.length;i+=6) {
            double low=0,high=ray[r+6];boolean hit=true;
            for(int a=0;a<3;a++) {
                double origin=ray[r+a],dir=ray[r+3+a];
                if(Math.abs(dir)<1e-12){if(origin<values[i+a]-EPSILON||origin>values[i+3+a]+EPSILON){hit=false;break;}}
                else {
                    double x=(values[i+a]-origin)/dir,y=(values[i+3+a]-origin)/dir;
                    low=Math.max(low,Math.min(x,y));high=Math.min(high,Math.max(x,y));
                    if(low>high+EPSILON){hit=false;break;}
                }
            }
            if(hit&&high>=0)intervals.add(new double[]{low,high});
        }
        intervals.sort(Comparator.comparingDouble(v->v[0]));
        if(intervals.isEmpty()||intervals.get(0)[0]>EPSILON)return Double.POSITIVE_INFINITY;
        double end=intervals.get(0)[1];
        for(int i=1;i<intervals.size()&&intervals.get(i)[0]<=end+EPSILON;i++)end=Math.max(end,intervals.get(i)[1]);
        return end<ray[r+6]-EPSILON&&end>EPSILON?end:Double.POSITIVE_INFINITY;
    }

    private void validate() {
        if (values.length == 0 || values.length > 6_000_000) throw new IllegalArgumentException("Geometry budget exceeded");
        for(float v:values)if(!Float.isFinite(v)||Math.abs(v)>1_000_000)throw new IllegalArgumentException("Invalid coordinate");
        if(indices==null) {
            if(values.length%6!=0||values.length>4096*6)throw new IllegalArgumentException("Invalid compound bounds");
            for(int i=0;i<values.length;i+=6)for(int a=0;a<3;a++)if(values[i+a]>=values[i+a+3])throw new IllegalArgumentException("Empty box");
        } else {
            if(values.length<9||values.length%3!=0||indices.length==0||indices.length%3!=0||indices.length>6_000_000)
                throw new IllegalArgumentException("Invalid triangles");
            for(int i:indices)if(i<0||i>=values.length/3)throw new IllegalArgumentException("Invalid vertex index");
        }
    }

    private Vector3 vertex(int i){return new Vector3(values[i*3],values[i*3+1],values[i*3+2]);}
    private static double dot(Vector3 a,Vector3 b){return a.x()*b.x()+a.y()*b.y()+a.z()*b.z();}
    private static Vector3 cross(Vector3 a,Vector3 b){return new Vector3(a.y()*b.z()-a.z()*b.y(),a.z()*b.x()-a.x()*b.z(),a.x()*b.y()-a.y()*b.x());}
    @Override public synchronized void close(){if(!closed){closed=true;cleanable.clean();}}
}
