package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.geometry.CollisionWork;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class CollisionWorkTest {
    private PhysicsContact contact(double speed,double impulse){var world=UUID.randomUUID();return new PhysicsContact(new BodyHandle(world,1),"a",new BodyHandle(world,2),"b",
            Vector3.ZERO,new Vector3(0,1,0),new Vector3(0,impulse,0),speed,1);}
    @Test void fixedFloorWorkIsCappedByNormalKineticEnergy(){
        assertEquals(25,CollisionWork.available(contact(5,10),2,Double.POSITIVE_INFINITY,0),1e-8);
        assertEquals(25,CollisionWork.available(contact(5,100),2,Double.POSITIVE_INFINITY,0),1e-8);
        assertEquals(18.75,CollisionWork.available(contact(5,15),2,Double.POSITIVE_INFINITY,.5),1e-8);
        assertEquals(12.5,CollisionWork.available(contact(5,10),2,Double.POSITIVE_INFINITY,.5),1e-8);
    }
    @Test void movingPairUsesReducedMassAndRestOrSeparationHasNoWork(){
        assertEquals(12.5,CollisionWork.available(contact(5,10),2,2,0),1e-8);
        assertEquals(0,CollisionWork.available(contact(0,100),2,2,0));
        assertEquals(0,CollisionWork.available(contact(-3,100),2,2,0));
        assertEquals(0,CollisionWork.available(contact(5,100),2,2,1));
    }
    @Test void rotatingRodUsesImpulseDissipationRatherThanTranslationalMassCap(){
        // 1 kg, 1 m slender rod: I=1/12, tip lever=.5, hence effective normal mass=.25 kg.
        double effectiveMass=.25,closing=10,restitution=.5;
        double impulse=effectiveMass*(1+restitution)*closing;
        double dissipated=.5*effectiveMass*closing*closing*(1-restitution*restitution);
        assertEquals(9.375,dissipated,1e-12);
        assertEquals(dissipated,CollisionWork.available(contact(closing,impulse),1,Double.POSITIVE_INFINITY,restitution),1e-12);
    }
}
