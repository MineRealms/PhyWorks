package cn.minerealms.phyworks.core;

import cn.minerealms.phyworks.api.Vector3;
import cn.minerealms.phyworks.network.DebrisBurstPacket;

/** Local cosmetic fixed-step dynamics, independent of server rigid bodies and ballistics. */
public final class DebrisDynamics {
    public static final double STEP=1.0/60;
    public record Hit(Vector3 point,Vector3 normal){
        public Hit{if(point==null||normal==null||Math.abs(normal.length()-1)>1e-6)throw new IllegalArgumentException("Invalid debris contact");}
    }
    @FunctionalInterface public interface Collision {Hit trace(Vector3 from,Vector3 to);}
    public static final class Particle {
        public final DebrisRecipe.Fragment initial;
        public Vector3 previous,position,velocity,rotation;
        public boolean sleeping;
        private int supportedSteps;
        public Particle(DebrisRecipe.Fragment initial){this.initial=initial;previous=position=initial.position();velocity=initial.velocity();rotation=initial.rotation();}
        public void step(DebrisBurstPacket.Kind kind,Collision collision){
            previous=position;if(sleeping)return;
            double drag=switch(kind){case WOOD->1.6;case GLASS->1.0;case STONE->.6;case METAL->.4;};
            velocity=velocity.add(new Vector3(0,-9.81*STEP,0)).scale(1/(1+drag*STEP));
            Vector3 next=position.add(velocity.scale(STEP));Hit hit=collision.trace(position,next);
            double contactOffset=Math.min(.005,initial.halfExtents().length()*.35)+.0001;
            if(hit==null)position=next;
            else{
                var n=hit.normal();double normal=velocity.x()*n.x()+velocity.y()*n.y()+velocity.z()*n.z();
                double bounce=kind==DebrisBurstPacket.Kind.METAL?.28:.14;
                if(normal<0)velocity=velocity.subtract(n.scale((1+bounce)*normal)).scale(.65);
                position=hit.point().add(n.scale(contactOffset));
            }
            // Contact separation can skip a collision step; verify nearby support before accumulating rest.
            if(velocity.length()<.35){
                Hit support=hit;
                if(support==null||support.normal().y()<=.5)
                    support=collision.trace(position,position.add(new Vector3(0,-contactOffset-.0001,0)));
                if(support!=null&&support.normal().y()>.5){
                    if(++supportedSteps>=3){sleeping=true;velocity=Vector3.ZERO;}
                }else supportedSteps=0;
            }else supportedSteps=0;
            if(!sleeping)rotation=rotation.add(initial.spin().scale(STEP));
        }
    }
    private DebrisDynamics(){}
}
