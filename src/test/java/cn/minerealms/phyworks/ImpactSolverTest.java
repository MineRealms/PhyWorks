package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.ballistics.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ImpactSolverTest {
    private static final ProjectileSpec BULLET=new ProjectileSpec(.008,.009,1,.45);
    private static final BallisticSettings SETTINGS=BallisticSettings.DEFAULT;
    private static PhysicsMaterial material(float strength) {
        return new PhysicsMaterial("test:plate",new SurfaceMaterial("test:plate",.5f,.4f,.1f),1000,1000,strength,1,20,0,100);
    }
    @Test void workAndEnergyScaleWithThicknessAndArmorPiercing() {
        Vector3 v=new Vector3(400,0,0),n=new Vector3(-1,0,0);
        var wood=ImpactSolver.solve(BULLET,material(10),v,n,.02,SETTINGS);
        var steel=ImpactSolver.solve(BULLET,material(500),v,n,.1,SETTINGS);
        assertEquals(ImpactSolver.Response.PENETRATE,wood.response());
        assertEquals(ImpactSolver.Response.STOP,steel.response());
        var ap=ImpactSolver.solve(new ProjectileSpec(.008,.009,10,.45),material(500),v,n,.1,SETTINGS);
        assertEquals(ImpactSolver.Response.PENETRATE,ap.response());
        assertEquals(640,wood.incomingEnergyJ(),1e-6);
        assertTrue(wood.remainingEnergyJ()<wood.incomingEnergyJ());
        assertEquals(.5*BULLET.massKg()*Math.pow(wood.velocityMps().length(),2),wood.remainingEnergyJ(),1e-6);
    }
    @Test void grazingImpactReflectsAndRepeatedHitsNeverCreateEnergy() {
        Vector3 v=new Vector3(400,-30,0),n=new Vector3(0,1,0);
        var ricochet=ImpactSolver.solve(BULLET,material(500),v,n,.02,SETTINGS);
        assertEquals(ImpactSolver.Response.RICOCHET,ricochet.response());
        assertTrue(ricochet.velocityMps().y()>0);
        assertEquals(ricochet.incomingEnergyJ()*.45,ricochet.remainingEnergyJ(),1e-6);
        double previous=Double.POSITIVE_INFINITY;
        for(int i=0;i<20;i++) {
            var result=ImpactSolver.solve(BULLET,material(10),v,new Vector3(-1,0,0),.02,SETTINGS);
            assertTrue(result.remainingEnergyJ()<=previous);previous=result.remainingEnergyJ();v=result.velocityMps();
        }
    }
    @Test void thinOrOverpoweredPlateDoesNotBounceJustBecauseTheAngleMatches(){
        var v=new Vector3(400,-30,0);var n=new Vector3(0,1,0);
        assertEquals(ImpactSolver.Response.PENETRATE,ImpactSolver.solve(BULLET,material(500),v,n,.00001,SETTINGS).response());
        assertEquals(ImpactSolver.Response.PENETRATE,ImpactSolver.solve(BULLET,material(500),v.scale(10),n,.02,SETTINGS).response());
        var result=ImpactSolver.solve(BULLET,material(500),v,n,.02,SETTINGS);
        assertTrue(result.velocityMps().y()/result.velocityMps().x()<30.0/400);
        assertEquals(result.remainingEnergyJ(),.5*BULLET.massKg()*result.velocityMps().length()*result.velocityMps().length(),1e-6);
        assertEquals(v.subtract(result.velocityMps()).scale(BULLET.massKg()),result.impulseNs());
    }
}
