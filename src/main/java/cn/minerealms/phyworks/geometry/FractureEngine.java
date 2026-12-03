package cn.minerealms.phyworks.geometry;

import cn.minerealms.phyworks.api.Vector3;
import java.util.*;

/** Bounded native cut-plane fracture. The caller owns the returned anchor; the input is never changed. */
public final class FractureEngine {
    public record Result(SolidGeometry anchored,List<SupportFracture.Fragment> fragments,double remainingEnergyJ,boolean changed) {
        public Result {fragments=List.copyOf(fragments);}
    }
    private record Plane(Vector3 normal,double offset){}
    private record Pair(SolidGeometry a,SolidGeometry b,double cost){}
    private static final Vector3 UP=new Vector3(0,1,0);

    public static Result fracture(SolidGeometry damaged,SurfaceProjector projector,FractureLoad load,double accumulatedJ,
                                   int parentId,int generation,int nextId,int maxNewPieces) {
        Objects.requireNonNull(damaged);Objects.requireNonNull(projector);Objects.requireNonNull(load);
        if(!Double.isFinite(accumulatedJ)||accumulatedJ<0||accumulatedJ>1e12||parentId<0||generation<1
                ||generation>8||nextId<=0||maxNewPieces<1||maxNewPieces>32)throw new IllegalArgumentException("Invalid fracture transaction");
        FractureSettings settings=load.settings();
        boolean anchored=settings.anchored()&&parentId==0;
        if(!load.failureAllowed()&&(anchored||parentId>0))return new Result(null,List.of(),accumulatedJ,false);
        if(generation>settings.maxGeneration()||(anchored||parentId>0)&&accumulatedJ<settings.activationEnergyJ())
            return new Result(null,List.of(),accumulatedJ,false);
        int limit=Math.min(maxNewPieces,Math.min(settings.maxPieces(),load.pieceBudget()));
        double energy=accumulatedJ;boolean splitAny=false,transferred=false;
        SolidGeometry retained=null;
        List<SolidGeometry> pieces=new ArrayList<>();
        try {
            if(anchored){
                // A horizontal fracture remates as a stable pedestal. Approximate incident shear by
                // an oblique failure plane; gravity can then slide and topple the released material.
                Vector3 horizontal=new Vector3(load.direction().x(),0,load.direction().z());
                Vector3 failureNormal=UP.add(horizontal.scale(.85));failureNormal=failureNormal.scale(1/failureNormal.length());
                Plane plane=nearImpact(damaged.snapshot(),failureNormal,load.contact(),.06);
                Pair split=split(damaged,plane,settings,energy);
                if(split==null)return new Result(null,List.of(),accumulatedJ,false);
                SolidGeometry.Mesh a=split.a().snapshot(),b=split.b().snapshot();
                if(SupportFracture.center(a).y()<SupportFracture.center(b).y()){
                    retained=split.a();pieces.add(split.b());
                }else{retained=split.b();pieces.add(split.a());}
                energy-=split.cost();splitAny=true;
            }else pieces.add(damaged.copy());

            Random random=new Random(load.seed());int failed=0;
            while(load.failureAllowed()&&pieces.size()<limit&&failed<8&&energy>=settings.minimumEnergyJ()){
                int largest=0;
                for(int i=1;i<pieces.size();i++)if(pieces.get(i).volumeM3()>pieces.get(largest).volumeM3())largest=i;
                SolidGeometry source=pieces.get(largest);SolidGeometry.Mesh mesh=source.snapshot();
                Vector3 normal;
                if(!splitAny)normal=initialNormal(mesh,load.direction());
                else{
                    normal=new Vector3(random.nextDouble()*2-1,random.nextDouble()*2-1,random.nextDouble()*2-1);
                    if(normal.length()<.05){failed++;continue;}normal=normal.scale(1/normal.length());
                }
                Vector3 center=SupportFracture.center(mesh);
                Vector3 point=splitAny?center.add(load.contact().subtract(center).scale(.15)):load.contact();
                Pair pair=split(source,nearImpact(mesh,normal,point,.12),settings,energy);
                if(pair==null){failed++;continue;}
                energy-=pair.cost();pieces.set(largest,pair.a());pieces.add(pair.b());source.close();splitAny=true;failed=0;
            }
            if(parentId>0&&!splitAny)return new Result(null,List.of(),accumulatedJ,false);
            List<SolidGeometry.Mesh> meshes=pieces.stream().map(SolidGeometry::snapshot).toList();
            double volume=meshes.stream().mapToDouble(SolidGeometry.Mesh::volumeM3).sum(),baseWork=0;
            for(var mesh:meshes)baseWork+=impulseEnergy(mesh,load.densityKgM3(),load.impulse().scale(mesh.volumeM3()/volume),load.contact());
            double impulseScale=baseWork>energy&&baseWork>0?Math.sqrt(Math.max(0,energy)/baseWork):1;
            energy=Math.max(0,energy-baseWork*impulseScale*impulseScale);
            load=new FractureLoad(load.settings(),load.depositedJ(),load.densityKgM3(),load.contact(),load.direction(),
                    load.impulse().scale(impulseScale),load.seed(),load.pieceBudget(),load.failureAllowed());
            double separationBudget=meshes.size()>1?Math.min(load.depositedJ()*settings.separationEnergyFraction(),Math.max(0,energy)):0;
            Vector3[] impulses=impulses(meshes,load,separationBudget);
            List<SupportFracture.Fragment> output=new ArrayList<>(meshes.size());
            for(int i=0;i<meshes.size();i++){
                var mesh=meshes.get(i);
                output.add(new SupportFracture.Fragment(nextId+i,parentId,generation,mesh,projector.transfer(mesh),
                        SupportFracture.center(mesh),load.contact(),impulses[i]));
            }
            transferred=true;
            return new Result(retained,output,Math.max(0,energy-separationBudget),true);
        }finally{
            pieces.forEach(SolidGeometry::close);
            if(!transferred&&retained!=null)retained.close();
        }
    }

    private static Pair split(SolidGeometry source,Plane plane,FractureSettings settings,double energy){
        List<SolidGeometry> pair;
        try{pair=source.splitByPlane(plane.normal(),plane.offset());}
        catch(RuntimeException nonIntersecting){return null;}
        boolean accepted=false;
        try{
            var a=pair.get(0).snapshot();var b=pair.get(1).snapshot();
            if(a.volumeM3()<settings.minVolumeM3()||b.volumeM3()<settings.minVolumeM3())return null;
            double area=SupportFracture.capArea(a,plane.normal(),plane.offset());
            double cost=Math.max(settings.minimumEnergyJ(),area*settings.toughnessJm2());
            if(!Double.isFinite(area)||area<=1e-10||energy+1e-8<cost)return null;
            accepted=true;return new Pair(pair.get(0),pair.get(1),cost);
        }finally{if(!accepted)pair.forEach(SolidGeometry::close);}
    }

    private static Plane nearImpact(SolidGeometry.Mesh mesh,Vector3 normal,Vector3 contact,double inset){
        float[] v=mesh.vertices();double low=Double.POSITIVE_INFINITY,high=Double.NEGATIVE_INFINITY;
        for(int i=0;i<v.length;i+=3){double d=normal.x()*v[i]+normal.y()*v[i+1]+normal.z()*v[i+2];low=Math.min(low,d);high=Math.max(high,d);}
        double pad=(high-low)*inset;
        return new Plane(normal,Math.max(low+pad,Math.min(high-pad,dot(normal,contact))));
    }

    private static Vector3 initialNormal(SolidGeometry.Mesh mesh,Vector3 incident){
        float[] v=mesh.vertices();double[] low={Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY};
        double[] high={Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY};
        for(int i=0;i<v.length;i+=3)for(int a=0;a<3;a++){low[a]=Math.min(low[a],v[i+a]);high[a]=Math.max(high[a],v[i+a]);}
        int longest=0,shortest=0;
        for(int a=1;a<3;a++){if(high[a]-low[a]>high[longest]-low[longest])longest=a;if(high[a]-low[a]<high[shortest]-low[shortest])shortest=a;}
        // A thin plate cracks across its face; cutting parallel to the face would peel an entire lamina.
        if(high[shortest]-low[shortest]<(high[longest]-low[longest])*.2)
            return longest==0?new Vector3(1,0,0):longest==1?UP:new Vector3(0,0,1);
        return incident;
    }

    private static Vector3[] impulses(List<SolidGeometry.Mesh> meshes,FractureLoad load,double separationBudget){
        double totalVolume=meshes.stream().mapToDouble(SolidGeometry.Mesh::volumeM3).sum();
        int count=meshes.size();Vector3[] base=new Vector3[count],spread=new Vector3[count],result=new Vector3[count];
        Vector3 center=Vector3.ZERO;
        for(var mesh:meshes)center=center.add(SupportFracture.center(mesh).scale(mesh.volumeM3()/totalVolume));
        Vector3 mean=Vector3.ZERO;
        for(int i=0;i<count;i++){
            var mesh=meshes.get(i);double fraction=mesh.volumeM3()/totalVolume;
            base[i]=load.impulse().scale(fraction);
            Vector3 direction=SupportFracture.center(mesh).subtract(center);
            spread[i]=direction.length()<1e-9?Vector3.ZERO:direction.scale(1/direction.length()).scale(mesh.volumeM3()*load.densityKgM3());
            mean=mean.add(spread[i]);
        }
        for(int i=0;i<count;i++)spread[i]=spread[i].subtract(mean.scale(meshes.get(i).volumeM3()/totalVolume));
        double quadratic=0,cross=0;
        for(int i=0;i<count;i++){
            double a=impulseEnergy(meshes.get(i),load.densityKgM3(),spread[i],load.contact());
            double b=impulseEnergy(meshes.get(i),load.densityKgM3(),base[i].add(spread[i]),load.contact())
                    -impulseEnergy(meshes.get(i),load.densityKgM3(),base[i],load.contact())-a;
            quadratic+=a;cross+=b;
        }
        double factor=0;
        if(count>1&&quadratic>1e-15&&separationBudget>0){
            double b=Math.max(0,cross),root=Math.sqrt(b*b+4*quadratic*separationBudget);
            factor=Math.min(1,2*separationBudget/(b+root));
        }
        Vector3 sum=Vector3.ZERO;
        for(int i=0;i<count-1;i++){result[i]=base[i].add(spread[i].scale(factor));sum=sum.add(result[i]);}
        result[count-1]=load.impulse().subtract(sum);
        return result;
    }

    /** Translational plus angular energy of an impulse at a point, using the solid's integrated inertia. */
    public static double impulseEnergy(SolidGeometry.Mesh mesh,double density,Vector3 impulse,Vector3 contact){
        double mass=mesh.volumeM3()*density;
        if(mass<=0)return 0;
        float[] v=mesh.vertices();int[] t=mesh.triangles();double xx=0,yy=0,zz=0,xy=0,xz=0,yz=0,signedVolume=0;
        for(int i=0;i<t.length;i+=3){
            Vector3 a=point(v,t[i]),b=point(v,t[i+1]),c=point(v,t[i+2]);double volume6=dot(a,cross(b,c));signedVolume+=volume6/6;
            xx+=volume6*squareIntegral(a.x(),b.x(),c.x())/60;yy+=volume6*squareIntegral(a.y(),b.y(),c.y())/60;zz+=volume6*squareIntegral(a.z(),b.z(),c.z())/60;
            xy+=volume6*productIntegral(a.x(),b.x(),c.x(),a.y(),b.y(),c.y())/120;
            xz+=volume6*productIntegral(a.x(),b.x(),c.x(),a.z(),b.z(),c.z())/120;
            yz+=volume6*productIntegral(a.y(),b.y(),c.y(),a.z(),b.z(),c.z())/120;
        }
        double sign=signedVolume<0?-1:1;xx*=sign*density;yy*=sign*density;zz*=sign*density;xy*=sign*density;xz*=sign*density;yz*=sign*density;
        Vector3 center=SupportFracture.center(mesh);double x=center.x(),y=center.y(),z=center.z();
        double a=yy+zz-mass*(y*y+z*z),d=xx+zz-mass*(x*x+z*z),f=xx+yy-mass*(x*x+y*y);
        double b=-xy+mass*x*y,c=-xz+mass*x*z,e=-yz+mass*y*z;
        double determinant=a*(d*f-e*e)-b*(b*f-c*e)+c*(b*e-c*d);
        Vector3 torque=cross(contact.subtract(center),impulse);
        double linear=dot(impulse,impulse)/(2*mass);
        if(determinant<=1e-24||!Double.isFinite(determinant))return torque.length()<1e-12?linear:Double.MAX_VALUE/1024;
        double angular=((d*f-e*e)*torque.x()*torque.x()+(a*f-c*c)*torque.y()*torque.y()+(a*d-b*b)*torque.z()*torque.z()
                +2*(c*e-b*f)*torque.x()*torque.y()+2*(b*e-c*d)*torque.x()*torque.z()+2*(b*c-a*e)*torque.y()*torque.z())/(2*determinant);
        return Math.max(0,linear+angular);
    }
    private static double squareIntegral(double a,double b,double c){return a*a+b*b+c*c+a*b+a*c+b*c;}
    private static double productIntegral(double a,double b,double c,double d,double e,double f){return 2*(a*d+b*e+c*f)+a*e+a*f+b*d+b*f+c*d+c*e;}
    private static Vector3 point(float[] v,int i){return new Vector3(v[i*3],v[i*3+1],v[i*3+2]);}
    private static double dot(Vector3 a,Vector3 b){return a.x()*b.x()+a.y()*b.y()+a.z()*b.z();}
    private static Vector3 cross(Vector3 a,Vector3 b){return new Vector3(a.y()*b.z()-a.z()*b.y(),a.z()*b.x()-a.x()*b.z(),a.x()*b.y()-a.y()*b.x());}
    private FractureEngine(){}
}
