package cn.minerealms.phyworks.geometry;

/** Bounded cohesive surface response. This is a local engineering approximation, not a calibrated FEM solver. */
public final class LocalImpactModel {
    public static final double MAX_FRACTURE_RADIUS_M=.25;
    public static final int COHESIVE_CELLS=32;
    private static final double AMBIENT_K=293;
    public enum Kind {SOFT,WOOD,STONE,GLASS,METAL}
    public record Material(Kind kind,double densityKgM3,double yieldMPa,double tensileMPa,double fractureEnergyJm2,double specificHeatJkgK,double meltingKelvin){
        public Material{
            if(kind==null||!positive(densityKgM3)||!positive(yieldMPa)||!positive(tensileMPa)||!positive(fractureEnergyJm2)
                    ||!positive(specificHeatJkgK)||!positive(meltingKelvin)||meltingKelvin<AMBIENT_K+1)
                throw new IllegalArgumentException("Invalid local material");
        }
    }
    public record Input(Material material,double diameterM,double pathThicknessM,double depositedJ,double remainingJ,double incidenceCosine,boolean penetrated){
        public Input{
            if(material==null||!positive(diameterM)||diameterM<1e-6||diameterM>1||!positive(pathThicknessM)||pathThicknessM<1e-6||pathThicknessM>64
                    ||!Double.isFinite(depositedJ)||depositedJ<0||depositedJ>1e9||!Double.isFinite(remainingJ)||remainingJ<0||remainingJ>1e9
                    ||!Double.isFinite(incidenceCosine)||incidenceCosine<0||incidenceCosine>1)throw new IllegalArgumentException("Invalid local impact");
        }
    }
    public record Plan(double penetrationDepthM,double entryRadiusM,double exitRadiusM,double spallDepthM,double fractureRadiusM,
                       double ejectaMassKg,double ejectaEnergyJ,double heatKelvin,double rimHeightM,boolean localFailure,
                       double structuralEnergyJ,double geometryWorkJ,double cohesiveWorkJ,double heatEnergyJ){
        public Plan(double penetrationDepthM,double entryRadiusM,double exitRadiusM,double spallDepthM,double fractureRadiusM,
                    double ejectaMassKg,double ejectaEnergyJ,double heatKelvin,double rimHeightM,boolean localFailure){
            this(penetrationDepthM,entryRadiusM,exitRadiusM,spallDepthM,fractureRadiusM,ejectaMassKg,ejectaEnergyJ,heatKelvin,rimHeightM,localFailure,0,0,0,0);
        }
        public Plan{
            double[] values={penetrationDepthM,entryRadiusM,exitRadiusM,spallDepthM,fractureRadiusM,ejectaMassKg,ejectaEnergyJ,
                    heatKelvin,rimHeightM,structuralEnergyJ,geometryWorkJ,cohesiveWorkJ,heatEnergyJ};
            for(double value:values)if(!Double.isFinite(value)||value<0)throw new IllegalArgumentException("Invalid local plan");
            if(fractureRadiusM>MAX_FRACTURE_RADIUS_M||spallDepthM>penetrationDepthM)throw new IllegalArgumentException("Local plan exceeds geometry bounds");
        }
    }
    public static Plan solve(Input input){
        if(NativeGeometry.available())return unpack(NativeGeometry.localImpact(pack(input)));
        return javaPlan(input);
    }
    static double[] pack(Input i){var m=i.material();return new double[]{m.kind().ordinal(),m.densityKgM3(),m.yieldMPa(),m.tensileMPa(),m.fractureEnergyJm2(),m.specificHeatJkgK(),m.meltingKelvin(),
            i.diameterM(),i.pathThicknessM(),i.depositedJ(),i.remainingJ(),i.incidenceCosine(),i.penetrated()?1:0};}
    static Plan unpack(double[] p){if(p==null||p.length!=14)throw new IllegalStateException("Invalid local impact result");return new Plan(p[0],p[1],p[2],p[3],p[4],p[5],p[6],p[7],p[8],p[9]!=0,p[10],p[11],p[12],p[13]);}
    /** Same bounded radial cohesive kernel as native, for unsupported platforms. */
    public static Plan javaPlan(Input i){
        var m=i.material();double energy=i.depositedJ(),radius=i.diameterM()*.5,area=Math.PI*radius*radius,yield=m.yieldMPa()*1e6;
        if(energy==0)return new Plan(0,radius,0,0,0,0,0,AMBIENT_K,0,false,0,0,0,0);
        boolean soft=m.kind()==Kind.SOFT,brittle=m.kind()==Kind.GLASS||m.kind()==Kind.STONE,metal=m.kind()==Kind.METAL;
        double desiredSpallDepth=Math.min(i.pathThicknessM()*.35,Math.max(i.diameterM()*.25,1e-6));
        double cohesiveBudget=soft?0:energy*(brittle?.35:metal?.08:.22);
        double cohesivePerArea=m.fractureEnergyJm2()+m.tensileMPa()*1e6*desiredSpallDepth*.01;
        double[] failure=cohesive(radius,cohesiveBudget,cohesivePerArea);
        double failedRadius=failure[0],cohesiveWork=failure[1],remaining=Math.max(0,energy-cohesiveWork);

        // Charge the final cutter's complete volume, including any widened cone.
        double geometryBudget=Math.min(remaining,energy*(soft?.7:metal?.55:.5));
        double entry=radius,exit=radius,spallDepth=0,depth,volume;
        double throughWork=yield*area*i.pathThicknessM();
        if(i.penetrated()&&geometryBudget>=throughWork){
            depth=i.pathThicknessM();volume=area*depth;
            if(!soft&&!metal&&failedRadius>radius){
                double extraVolume=Math.max(0,geometryBudget/yield-volume);
                double q=3*extraVolume/(Math.PI*desiredSpallDepth);
                exit=Math.min(failedRadius,(Math.sqrt(9*radius*radius+4*q)-radius)*.5);
                exit=Math.max(radius,exit);
                if(exit>radius){
                    spallDepth=desiredSpallDepth;
                    volume+=Math.PI*spallDepth*(exit*exit+exit*radius-2*radius*radius)/3;
                }
            }
        }else{
            entry=Math.max(radius,Math.min(failedRadius,radius*3));exit=0;
            double coneArea=Math.PI*entry*entry/3;
            depth=Math.min(i.pathThicknessM()*.95,geometryBudget/(yield*coneArea));
            volume=coneArea*depth;
        }
        double geometryWork=Math.min(geometryBudget,yield*volume);remaining=Math.max(0,remaining-geometryWork);
        double affectedMass=volume*m.densityKgM3(),mass=soft?0:affectedMass*(metal?.25:.65);
        double ejecta=soft?0:Math.min(remaining,Math.min(energy*(brittle?.12:metal?.025:.08),.5*mass*80*80));
        remaining=Math.max(0,remaining-ejecta);
        double heat=AMBIENT_K,heatWork=0;
        double heatCapacity=affectedMass*m.specificHeatJkgK();
        if(!soft&&heatCapacity>0){
            heatWork=Math.min(remaining,Math.min(energy*(metal?.25:.04),heatCapacity*(m.meltingKelvin()-AMBIENT_K)));
            heat+=heatWork/heatCapacity;remaining=Math.max(0,remaining-heatWork);
        }
        double rim=0;
        if(metal&&volume>0){
            double displacedVolume=volume*(1-.25),rimWidth=radius*.25;
            rim=Math.min(radius*.3,displacedVolume/(Math.PI*radius*rimWidth))*i.incidenceCosine();
        }
        boolean failed=cohesiveWork>0;
        return new Plan(depth,entry,exit,spallDepth,failedRadius,mass,ejecta,heat,rim,failed,
                failed?remaining:0,geometryWork,cohesiveWork,heatWork);
    }
    private static double[] cohesive(double radius,double budget,double workPerArea){
        if(budget==0)return new double[]{0,0};
        double maximum=Math.min(MAX_FRACTURE_RADIUS_M,Math.max(Math.min(radius,MAX_FRACTURE_RADIUS_M),Math.sqrt(budget/(Math.PI*workPerArea))));
        double core=Math.min(maximum,radius*.25),decay=Math.max(radius,maximum*.2),total=0;
        for(int cell=0;cell<COHESIVE_CELLS;cell++){
            double inner=cell==0?0:ring(core,maximum,cell-1),outer=ring(core,maximum,cell);
            double middle=cell==0?0:Math.sqrt((inner*inner+outer*outer)*.5);
            total+=Math.PI*(outer*outer-inner*inner)*Math.exp(-middle/decay);
        }
        double failed=0,spent=0;
        for(int cell=0;cell<COHESIVE_CELLS;cell++){
            double inner=cell==0?0:ring(core,maximum,cell-1),outer=ring(core,maximum,cell);
            double middle=cell==0?0:Math.sqrt((inner*inner+outer*outer)*.5),cellArea=Math.PI*(outer*outer-inner*inner);
            double local=budget*cellArea*Math.exp(-middle/decay)/total,cost=cellArea*workPerArea;
            if(local>=cost){failed=Math.min(MAX_FRACTURE_RADIUS_M,outer);spent+=cost;}
        }
        return new double[]{failed,Math.min(budget,spent)};
    }
    private static double ring(double core,double maximum,int cell){return core*Math.pow(maximum/core,cell/(double)(COHESIVE_CELLS-1));}
    private static boolean positive(double value){return Double.isFinite(value)&&value>=1e-9&&value<=1e9;}
    private LocalImpactModel(){}
}
