package cn.minerealms.phyworks.geometry;

import org.junit.jupiter.api.Test;
import java.util.Arrays;
import static cn.minerealms.phyworks.geometry.LocalImpactModel.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class LocalImpactModelTest {
    private static final Material STONE=new Material(Kind.STONE,2400,30,3,100,880,1800);
    private static final Material GLASS=new Material(Kind.GLASS,2500,50,40,8,800,1700);
    private static final Material METAL=new Material(Kind.METAL,7800,250,400,50000,490,1800);

    @Test void zeroAvailableWorkNeverRemovesMaterialEvenForAnAssertedPenetration(){
        for(Kind kind:Kind.values())for(boolean through:new boolean[]{false,true}){
            var input=new Input(material(kind),.009,.003,0,10000,1,through);var p=javaPlan(input);
            assertEquals(0,p.penetrationDepthM());assertEquals(0,p.ejectaMassKg());assertEquals(0,totalWork(p));
            assertEquals(293,p.heatKelvin());assertFalse(p.localFailure());
        }
    }

    @Test void widenedStoppedCraterPaysForItsFinalConeAndMass(){
        var input=new Input(STONE,.009,.05,100,0,1,false);var p=javaPlan(input);
        assertTrue(p.entryRadiusM()>.009*.5);assertTrue(p.penetrationDepthM()<.01);
        assertEquals(0,p.exitRadiusM());assertEquals(50,p.geometryWorkJ(),1e-10);
        assertEquals(STONE.yieldMPa()*1e6*volume(input,p),p.geometryWorkJ(),1e-10);
        assertEquals(STONE.densityKgM3()*volume(input,p)*.65,p.ejectaMassKg(),1e-12);
        assertAccounting(input,p);
    }

    @Test void underfundedThroughFlagReturnsPartialCraterWithoutBorrowingOutgoingEnergy(){
        var input=new Input(GLASS,.009,.003,5,100000,1,true);var p=javaPlan(input);
        assertTrue(p.penetrationDepthM()<input.pathThicknessM());assertEquals(0,p.spallDepthM());assertEquals(0,p.exitRadiusM());
        assertEquals(p,javaPlan(new Input(GLASS,.009,.003,5,0,1,true)),"Outgoing projectile energy is not target work");
        assertAccounting(input,p);
    }

    @Test void glassFailureResolvesTheContactInsteadOfJumpingToCentimetreCells(){
        var small=javaPlan(new Input(GLASS,.009,.003,1,0,1,false));
        var larger=javaPlan(new Input(GLASS,.009,.003,25,0,1,false));
        assertTrue(small.localFailure());assertTrue(small.cohesiveWorkJ()>0);assertTrue(small.fractureRadiusM()<.02);
        assertTrue(larger.localFailure());assertTrue(larger.fractureRadiusM()>small.fractureRadiusM());
        assertTrue(larger.structuralEnergyJ()>0);
        var extreme=javaPlan(new Input(GLASS,.009,.003,1e9,0,1,false));
        assertTrue(extreme.fractureRadiusM()<=MAX_FRACTURE_RADIUS_M);
    }

    @Test void brittleExitSpallMetalDisplacementAndSoftResponseUseDifferentPaidMechanisms(){
        var brittle=new Material(Kind.GLASS,2500,1,40,8,800,1700);
        var input=new Input(brittle,.009,.003,100,1000,1,true);var glass=javaPlan(input);
        assertEquals(input.pathThicknessM(),glass.penetrationDepthM());assertTrue(glass.spallDepthM()>0);
        assertTrue(glass.exitRadiusM()>glass.entryRadiusM());assertEquals(0,glass.rimHeightM());assertAccounting(input,glass);
        var metalInput=new Input(METAL,.009,.02,100,0,1,false);var metal=javaPlan(metalInput);
        assertEquals(0,metal.spallDepthM());assertTrue(metal.rimHeightM()>0);
        double rimVolume=Math.PI*(.009*.5)*(.009*.5*.25)*metal.rimHeightM();
        assertTrue(rimVolume<=volume(metalInput,metal)*.75+1e-14);
        assertAccounting(metalInput,metal);
        var soft=javaPlan(new Input(material(Kind.SOFT),.009,.02,100,0,1,false));
        assertFalse(soft.localFailure());assertEquals(0,soft.ejectaMassKg());assertEquals(0,soft.ejectaEnergyJ());
        assertEquals(0,soft.cohesiveWorkJ());assertEquals(0,soft.structuralEnergyJ());assertEquals(0,soft.rimHeightM());
    }

    @Test void heatStopsAtMeltingOnsetAndOnlyPaidHeatSetsTemperature(){
        var material=new Material(Kind.METAL,2700,50,160,20000,1,294);
        var input=new Input(material,.009,.001,1000,0,1,true);var p=javaPlan(input);
        assertEquals(294,p.heatKelvin(),1e-10);
        assertEquals(material.densityKgM3()*volume(input,p)*material.specificHeatJkgK()*(p.heatKelvin()-293),p.heatEnergyJ(),1e-10);
        assertAccounting(input,p);
    }

    @Test void solvedPlansStayFiniteAndConserveWorkAcrossMaterialAndLengthRegimes(){
        for(Kind kind:Kind.values())for(double energy:new double[]{.001,.1,1,25,100,1000,1e9})
            for(double thickness:new double[]{1e-6,.003,.05,64})for(boolean through:new boolean[]{false,true}){
                var input=new Input(material(kind),.009,thickness,energy,1000,.5,through);
                assertAccounting(input,javaPlan(input));
            }
        assertThrows(IllegalArgumentException.class,()->new Input(GLASS,Double.MIN_VALUE,.003,0,0,1,false));
        assertThrows(IllegalArgumentException.class,()->new Input(GLASS,.009,Double.MIN_VALUE,0,0,1,false));
        assertThrows(IllegalArgumentException.class,()->new Material(Kind.GLASS,2500,50,40,8,800,1));
        assertThrows(IllegalStateException.class,()->unpack(new double[10]));
        assertThrows(IllegalArgumentException.class,()->unpack(new double[]{Double.NaN,0,0,0,0,0,0,293,0,0,0,0,0,0}));
    }

    @Test void packagedNativeAbiFiveMatchesFallbackAndRejectsInvalidPackedInputs(){
        assumeTrue(NativeGeometry.available(),NativeGeometry.status());
        assertTrue(NativeGeometry.status().contains("ABI 5"));
        for(Kind kind:Kind.values())for(double energy:new double[]{0,.001,1,25,100,1000,1e9})
            for(double thickness:new double[]{1e-6,.003,.05,64})for(boolean through:new boolean[]{false,true}){
                var input=new Input(material(kind),.009,thickness,energy,1000,.5,through);
                var expected=javaPlan(input);var actual=unpack(NativeGeometry.localImpact(pack(input)));
                double[] a=values(expected),b=values(actual);
                for(int field=0;field<a.length;field++)assertEquals(a[field],b[field],Math.max(1e-12,Math.abs(a[field])*1e-10),"field="+field+", input="+input);
                assertEquals(expected.localFailure(),actual.localFailure());assertAccounting(input,actual);
                assertEquals(actual,solve(input));
            }
        double[] input=pack(new Input(GLASS,.009,.003,1,0,1,false));input[0]=.5;
        assertThrows(IllegalArgumentException.class,()->NativeGeometry.localImpact(input));
    }

    private static Material material(Kind kind){return switch(kind){
        case SOFT->new Material(kind,1000,.01,.01,10,2000,1000);
        case WOOD->new Material(kind,700,20,4,250,1600,1000);
        case STONE->STONE;case GLASS->GLASS;case METAL->METAL;
    };}
    private static double totalWork(Plan p){return p.geometryWorkJ()+p.cohesiveWorkJ()+p.ejectaEnergyJ()+p.heatEnergyJ()+p.structuralEnergyJ();}
    private static double volume(Input i,Plan p){
        double r=p.entryRadiusM();
        if(p.penetrationDepthM()<i.pathThicknessM())return Math.PI*r*r*p.penetrationDepthM()/3;
        return Math.PI*r*r*p.penetrationDepthM()+Math.PI*p.spallDepthM()*(p.exitRadiusM()*p.exitRadiusM()+r*p.exitRadiusM()-2*r*r)/3;
    }
    private static double[] values(Plan p){return new double[]{p.penetrationDepthM(),p.entryRadiusM(),p.exitRadiusM(),p.spallDepthM(),p.fractureRadiusM(),p.ejectaMassKg(),p.ejectaEnergyJ(),p.heatKelvin(),p.rimHeightM(),p.structuralEnergyJ(),p.geometryWorkJ(),p.cohesiveWorkJ(),p.heatEnergyJ()};}
    private static void assertAccounting(Input i,Plan p){
        assertTrue(Arrays.stream(values(p)).allMatch(Double::isFinite));
        assertTrue(totalWork(p)<=i.depositedJ()+Math.max(1e-12,i.depositedJ()*1e-12),"Ledger: "+p);
        assertTrue(p.penetrationDepthM()<=i.pathThicknessM());assertTrue(p.fractureRadiusM()<=MAX_FRACTURE_RADIUS_M);
        double removed=volume(i,p),tolerance=Math.max(1e-12,p.geometryWorkJ()*1e-10);
        assertEquals(i.material().yieldMPa()*1e6*removed,p.geometryWorkJ(),tolerance);
        assertTrue(p.ejectaMassKg()<=i.material().densityKgM3()*removed+1e-12);
        assertTrue(p.ejectaEnergyJ()<=.5*p.ejectaMassKg()*80*80+1e-12);
        assertTrue(p.heatKelvin()<=i.material().meltingKelvin()+1e-9);
        assertEquals(i.material().densityKgM3()*removed*i.material().specificHeatJkgK()*(p.heatKelvin()-293),p.heatEnergyJ(),Math.max(1e-9,p.heatEnergyJ()*1e-9));
        if(!p.localFailure())assertEquals(0,p.structuralEnergyJ());
    }
}
