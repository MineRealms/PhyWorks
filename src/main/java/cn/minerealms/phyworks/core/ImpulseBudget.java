package cn.minerealms.phyworks.core;

/** Work of a scaled impulse: delta kinetic energy = linear*s + quadratic*s*s. */
public final class ImpulseBudget {
    public record Result(double scale,double kineticIncreaseJ){}
    public static Result limit(double linear,double quadratic,double availableJ){
        if(!Double.isFinite(linear)||!Double.isFinite(quadratic)||quadratic<0||!Double.isFinite(availableJ)||availableJ<0)
            throw new IllegalArgumentException("Invalid impulse work budget");
        double scale=1;
        if(linear+quadratic>availableJ){
            if(quadratic<1e-20)scale=linear>0?availableJ/linear:1;
            else{
                double root=Math.hypot(linear,2*Math.sqrt(quadratic*availableJ));
                scale=linear>=0?(root+linear==0?0:2*availableJ/(root+linear)):(root-linear)/(2*quadratic);
            }
        }
        scale=Math.max(0,Math.min(1,scale));
        return new Result(scale,Math.max(0,Math.min(availableJ,linear*scale+quadratic*scale*scale)));
    }
    private ImpulseBudget(){}
}
