package cn.minerealms.phyworks.geometry;

import cn.minerealms.phyworks.api.Vector3;
import java.util.List;
import java.util.Objects;

/** One authored support bond. C++ splits the remaining solid; cap area measures remaining load-bearing material. */
public final class SupportFracture {
    public record Bond(Vector3 normal,double offsetM,double toughnessJm2,double minimumEnergyJ,double influenceM,double minVolumeM3) {
        public Bond {
            Objects.requireNonNull(normal);
            if(Math.abs(normal.length()-1)>1e-6||!Double.isFinite(offsetM)||Math.abs(offsetM)>64
                    ||!Double.isFinite(toughnessJm2)||toughnessJm2<=0||toughnessJm2>1e9
                    ||!Double.isFinite(minimumEnergyJ)||minimumEnergyJ<0||minimumEnergyJ>1e9
                    ||!Double.isFinite(influenceM)||influenceM<=0||influenceM>64
                    ||!Double.isFinite(minVolumeM3)||minVolumeM3<1e-8||minVolumeM3>100)
                throw new IllegalArgumentException("Invalid support bond");
        }
        public boolean includes(Vector3 point){return Math.abs(dot(normal,point)-offsetM)<=influenceM;}
    }
    public record Load(Bond bond,double depositedJ,Vector3 contact,Vector3 impulse) {
        public Load {Objects.requireNonNull(bond);Objects.requireNonNull(contact);Objects.requireNonNull(impulse);
            if(!Double.isFinite(depositedJ)||depositedJ<0||depositedJ>1e12||impulse.length()>1e8)throw new IllegalArgumentException("Invalid support load");}
    }
    public record Fragment(int id,int parentId,int generation,SolidGeometry.Mesh topology,SurfaceMesh surface,Vector3 center,Vector3 contact,Vector3 impulse) {
        public Fragment(SolidGeometry.Mesh topology,SurfaceMesh surface,Vector3 center,Vector3 contact,Vector3 impulse){
            this(1,0,1,topology,surface,center,contact,impulse);
        }
        public Fragment {
            Objects.requireNonNull(topology);Objects.requireNonNull(surface);Objects.requireNonNull(center);Objects.requireNonNull(contact);Objects.requireNonNull(impulse);
            if(id<=0||id>1_000_000||parentId<0||parentId>1_000_000||id==parentId||generation<1||generation>8
                    ||!Double.isFinite(topology.volumeM3())||topology.volumeM3()<=0||topology.volumeM3()>1e12
                    ||topology.vertexCount()<3||surface.vertices().length<9||center.length()>16384||contact.length()>16384||impulse.length()>1e8)
                throw new IllegalArgumentException("Invalid fragment identity or geometry");
        }
        public long byteSize(){return topology.byteSize()+surface.byteSize();}
    }
    public record Split(SolidGeometry anchored,Fragment fragment,double supportAreaM2) implements AutoCloseable {
        @Override public void close(){anchored.close();}
    }
    public static Split tryBreak(SolidGeometry damaged,SurfaceProjector projector,Load load,double accumulatedJ){
        Bond bond=load.bond();
        if(accumulatedJ<bond.minimumEnergyJ())return null;
        List<SolidGeometry> halves=damaged.splitByPlane(bond.normal(),bond.offsetM());
        SolidGeometry anchored=null;
        try {
            SolidGeometry.Mesh a=halves.get(0).snapshot(),b=halves.get(1).snapshot();
            boolean firstPositive=dot(center(a),bond.normal())>bond.offsetM();
            var detached=firstPositive?a:b;var retained=firstPositive?b:a;
            double area=capArea(retained,bond.normal(),bond.offsetM());
            if(area<=1e-9||detached.volumeM3()<bond.minVolumeM3()||retained.volumeM3()<bond.minVolumeM3()
                    ||accumulatedJ<Math.max(bond.minimumEnergyJ(),area*bond.toughnessJm2()))return null;
            anchored=halves.get(firstPositive?1:0).copy();
            return new Split(anchored,new Fragment(detached,projector.transfer(detached),center(detached),load.contact(),load.impulse()),area);
        }finally{halves.forEach(SolidGeometry::close);}
    }
    public static double capArea(SolidGeometry.Mesh mesh,Vector3 normal,double offset){
        float[] v=mesh.vertices();int[] t=mesh.triangles();double sum=0;
        for(int i=0;i<t.length;i+=3){Vector3 a=point(v,t[i]),b=point(v,t[i+1]),c=point(v,t[i+2]);
            if(Math.abs(dot(a,normal)-offset)<1e-5&&Math.abs(dot(b,normal)-offset)<1e-5&&Math.abs(dot(c,normal)-offset)<1e-5)
                sum+=cross(b.subtract(a),c.subtract(a)).length()*.5;
        }return sum;
    }
    public static Vector3 center(SolidGeometry.Mesh mesh){
        float[] v=mesh.vertices();int[] t=mesh.triangles();Vector3 weighted=Vector3.ZERO;double volume6=0;
        for(int i=0;i<t.length;i+=3){Vector3 a=point(v,t[i]),b=point(v,t[i+1]),c=point(v,t[i+2]);double w=dot(a,cross(b,c));
            volume6+=w;weighted=weighted.add(a.add(b).add(c).scale(w*.25));}
        if(Math.abs(volume6)<1e-12)throw new IllegalArgumentException("Fragment has no oriented volume");
        return weighted.scale(1/volume6);
    }
    public static float[] convexPoints(Fragment fragment){
        return ConservativeConvexPoints.centered(fragment.topology().vertices(),fragment.center());
    }
    private static Vector3 point(float[] v,int i){return new Vector3(v[i*3],v[i*3+1],v[i*3+2]);}
    private static double dot(Vector3 a,Vector3 b){return a.x()*b.x()+a.y()*b.y()+a.z()*b.z();}
    private static Vector3 cross(Vector3 a,Vector3 b){return new Vector3(a.y()*b.z()-a.z()*b.y(),a.z()*b.x()-a.x()*b.z(),a.x()*b.y()-a.y()*b.x());}
    private SupportFracture(){}
}
