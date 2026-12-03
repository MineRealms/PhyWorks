package cn.minerealms.phyworks;

import cn.minerealms.phyworks.geometry.RadialBlast;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RadialBlastTest {
    @Test void couplingFallsWithDistanceAndNeverExceedsBudget(){
        double near=RadialBlast.fraction(1,1,8,.25);
        assertTrue(near>RadialBlast.fraction(1,2,8,.25));
        assertEquals(0,RadialBlast.fraction(1,8,8,.25));
        assertEquals(0,RadialBlast.fraction(1,9,8,.25));
        assertEquals(0,RadialBlast.fraction(1,1,8,0));
        assertEquals(.25,RadialBlast.fraction(1e6,0,8,.25),1e-12);
    }
    @Test void impulseDoesNotExceedAllocatedKineticEnergyForAnyReleasedMass(){
        double budget=100,minimumMass=.002,impulse=RadialBlast.impulse(budget,minimumMass);
        assertEquals(budget,impulse*impulse/(2*minimumMass),1e-9);
        assertTrue(impulse*impulse/(2*.1)<budget);
        assertEquals(0,RadialBlast.impulse(0,minimumMass));
        assertThrows(IllegalArgumentException.class,()->RadialBlast.impulse(1,0));
    }
}
