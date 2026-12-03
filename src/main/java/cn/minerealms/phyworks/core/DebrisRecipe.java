package cn.minerealms.phyworks.core;

import cn.minerealms.phyworks.api.Vector3;
import cn.minerealms.phyworks.network.DebrisBurstPacket;
import java.util.ArrayList;
import java.util.List;

/** Pure deterministic recipe expansion; callers may draw a prefix without changing any initial state. */
public final class DebrisRecipe {
    public record Fragment(int id,Vector3 position,Vector3 velocity,Vector3 halfExtents,Vector3 spin,
                           Vector3 rotation,double massKg,boolean exit){}
    public static List<Fragment> expand(DebrisBurstPacket p){
        var random=new Sequence(p.seed());var result=new ArrayList<Fragment>(p.count());
        double mass=p.massKg()/p.count(),speed=Math.min(80,StrictMath.sqrt(2*p.energyJ()/p.massKg()));
        Vector3 d=p.direction(),u=unit(cross(d,Math.abs(d.y())<.9?new Vector3(0,1,0):new Vector3(1,0,0))),v=cross(d,u);
        for(int i=0;i<p.count();i++){
            boolean exit=i>=p.entryCount();double angle=random.unit()*Math.PI*2;
            double radial=StrictMath.sqrt(random.unit())*(p.kind()==DebrisBurstPacket.Kind.GLASS?.85:.65);
            double axial=StrictMath.sqrt(1-radial*radial)*(exit?1:-1);
            Vector3 direction=d.scale(axial).add(u.scale(StrictMath.cos(angle)*radial)).add(v.scale(StrictMath.sin(angle)*radial));
            // Bipyramids have volume 4/3*rx*ry*rz; aspect changes preserve material volume.
            double radius=StrictMath.cbrt(mass/p.densityKgM3()*.75),aspect=switch(p.kind()){case WOOD->3.0;case GLASS->.15;default->1;};
            double scale=StrictMath.cbrt(aspect);Vector3 size=new Vector3(radius/scale,radius*aspect/scale,radius/scale);
            double spread=Math.min(.025,p.diameterM()*.6)*StrictMath.sqrt(random.unit()),azimuth=random.unit()*Math.PI*2;
            Vector3 point=(exit?p.exit():p.entry()).add(d.scale(exit?.001:-.001))
                    .add(u.scale(StrictMath.cos(azimuth)*spread)).add(v.scale(StrictMath.sin(azimuth)*spread));
            Vector3 rotation=new Vector3(random.unit()*6.283185307179586,random.unit()*6.283185307179586,random.unit()*6.283185307179586);
            Vector3 spin=new Vector3(random.signed()*18,random.signed()*18,random.signed()*18);
            double inertiaBound=mass*squared(size),spinEnergy=.5*inertiaBound*squared(spin);
            double spinBudget=p.energyJ()/p.count()*.05;
            if(spinEnergy>spinBudget)spin=spin.scale(StrictMath.sqrt(spinBudget/spinEnergy));
            // A small speed distribution leaves at least 19% of the kinetic budget unused.
            Vector3 velocity=direction.scale(speed*(.45+.45*random.unit()));
            result.add(new Fragment(i,point,velocity,size,spin,rotation,mass,exit));
        }
        return List.copyOf(result);
    }
    private static Vector3 cross(Vector3 a,Vector3 b){return new Vector3(a.y()*b.z()-a.z()*b.y(),a.z()*b.x()-a.x()*b.z(),a.x()*b.y()-a.y()*b.x());}
    private static double squared(Vector3 a){return a.x()*a.x()+a.y()*a.y()+a.z()*a.z();}
    private static Vector3 unit(Vector3 a){return a.scale(1/StrictMath.sqrt(squared(a)));}
    private static final class Sequence {
        private long state;Sequence(long seed){state=seed;}
        double unit(){long z=(state+=0x9E3779B97F4A7C15L);z=(z^(z>>>30))*0xBF58476D1CE4E5B9L;z=(z^(z>>>27))*0x94D049BB133111EBL;return ((z^(z>>>31))>>>11)*0x1.0p-53;}
        double signed(){return unit()*2-1;}
    }
    private DebrisRecipe(){}
}
