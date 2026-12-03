package cn.minerealms.phyworks.geometry;

/** Bounded radial game-blast coupling; it is not a pressure-wave or explosive chemistry solver. */
public final class RadialBlast {
    public static double fraction(double areaM2,double distanceM,double reachM,double coupling){
        if(!Double.isFinite(areaM2)||areaM2<0||!Double.isFinite(distanceM)||distanceM<0||!Double.isFinite(reachM)||reachM<=0
                ||!Double.isFinite(coupling)||coupling<0||coupling>1)throw new IllegalArgumentException("Invalid blast sample");
        double attenuation=Math.max(0,1-distanceM/reachM);
        return coupling*attenuation*attenuation*Math.min(1,areaM2/(4*Math.PI*Math.max(.01,distanceM*distanceM)));
    }
    /** A minimum possible released mass caps impulse energy even before a fracture's masses are known. */
    public static double impulse(double kineticEnergyJ,double minimumReleasedMassKg){
        if(!Double.isFinite(kineticEnergyJ)||kineticEnergyJ<0||!Double.isFinite(minimumReleasedMassKg)||minimumReleasedMassKg<=0)
            throw new IllegalArgumentException("Invalid blast impulse budget");
        return Math.sqrt(2*kineticEnergyJ*minimumReleasedMassKg);
    }
    private RadialBlast(){}
}
