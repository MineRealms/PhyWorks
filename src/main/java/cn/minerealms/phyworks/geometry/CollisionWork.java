package cn.minerealms.phyworks.geometry;

import cn.minerealms.phyworks.api.PhysicsContact;

/** Conservative normal-work budget, not a measurement of solver dissipation or internal stress. */
public final class CollisionWork {
    public static double available(PhysicsContact contact,double massA,double massB,double restitution){
        if(!(massA>0)||!(massB>0)||Double.isNaN(massA)||Double.isNaN(massB)||!Double.isFinite(restitution)||restitution<0||restitution>1)
            throw new IllegalArgumentException("Invalid collision mass/restitution");
        double speed=Math.max(0,contact.closingSpeedMps());
        double inverseMass=1/massA+1/massB;if(inverseMass==0)return 0;
        double impulse=Math.max(0,contact.impulse().x()*contact.normal().x()+contact.impulse().y()*contact.normal().y()+contact.impulse().z()*contact.normal().z());
        // J=mEffective*(1+e)*v gives lost normal work .5*J*v*(1-e), including angular effective mass.
        return Math.min(.5*impulse*speed*(1-restitution),.5*speed*speed/inverseMass*(1-restitution*restitution));
    }
    private CollisionWork(){}
}
