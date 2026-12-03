package cn.minerealms.phyworks;

import cn.minerealms.phyworks.core.ImpulseBudget;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ImpulseBudgetTest {
    @Test void lightBodyCannotReceiveMoreKineticWorkThanLostProjectileEnergy(){
        var r=ImpulseBudget.limit(0,50000,25);
        assertEquals(25,r.kineticIncreaseJ(),1e-10);
        assertEquals(Math.sqrt(25.0/50000),r.scale(),1e-12);
    }
    @Test void alreadyMovingBodiesAndOpposingImpulsesUseFullQuadraticWork(){
        for(double linear:new double[]{-100,-5,0,5,100})for(double budget:new double[]{0,.01,1,1000}){
            var r=ImpulseBudget.limit(linear,50,budget);
            assertTrue(r.scale()>=0&&r.scale()<=1);
            assertTrue(linear*r.scale()+50*r.scale()*r.scale()<=budget+1e-10);
        }
        assertEquals(1,ImpulseBudget.limit(-100,50,0).scale());
    }
    @Test void finiteSolidClipsPlannedEjectaMassAndKineticEnergy(){
        var p=new cn.minerealms.phyworks.geometry.LocalImpactModel.Plan(.1,.01,.02,.01,.02,.1,10,310,0,true);
        var clipped=cn.minerealms.phyworks.geometry.ImpactPlans.clipped(p,.000001,2500);
        assertEquals(.0025,clipped.ejectaMassKg(),1e-12);
        assertEquals(.25,clipped.ejectaEnergyJ(),1e-12);
        assertEquals(0,cn.minerealms.phyworks.geometry.ImpactPlans.clipped(p,0,2500).ejectaEnergyJ());
    }
}
