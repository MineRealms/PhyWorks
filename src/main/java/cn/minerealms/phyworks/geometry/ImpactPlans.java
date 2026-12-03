package cn.minerealms.phyworks.geometry;

import cn.minerealms.phyworks.api.PhysicsMaterial;
import cn.minerealms.phyworks.api.Vector3;
import cn.minerealms.phyworks.ballistics.ImpactSolver;
import cn.minerealms.phyworks.ballistics.ProjectileSpec;

/** Generic material-to-local-kernel adapter; no Minecraft or TaCZ dependencies. */
public final class ImpactPlans {
    public static LocalImpactModel.Plan solve(PhysicsMaterial material,ProjectileSpec projectile,ImpactSolver.Result result,
                                               Vector3 direction,Vector3 normal,double thickness){
        return solve(material,projectile,result,direction,normal,thickness,0);
    }
    public static LocalImpactModel.Plan solve(PhysicsMaterial material,ProjectileSpec projectile,ImpactSolver.Result result,
                                               Vector3 direction,Vector3 normal,double thickness,double rigidWorkJ){
        var d=material.damage();
        double area=Math.PI*projectile.diameterM()*projectile.diameterM()*.25;
        // The plate model's work includes plastic flow, fracture and heat. Allocate its plastic part once.
        double effectivePlasticMPa=Math.max(.0001,result.resistanceJ()/Math.max(1e-12,area*thickness)*.35e-6);
        var m=new LocalImpactModel.Material(LocalImpactModel.Kind.valueOf(d.kind().name()),material.densityKgM3(),effectivePlasticMPa,
                d.tensileStrengthMPa(),d.fractureEnergyJm2(),d.specificHeatJkgK(),d.meltingKelvin());
        double incidence=Math.min(1,Math.abs(direction.x()*normal.x()+direction.y()*normal.y()+direction.z()*normal.z()));
        return LocalImpactModel.solve(new LocalImpactModel.Input(m,projectile.diameterM(),Math.max(1e-6,Math.min(64,thickness)),
                Math.max(0,result.incomingEnergyJ()-result.remainingEnergyJ()-rigidWorkJ),result.remainingEnergyJ(),incidence,result.response()==ImpactSolver.Response.PENETRATE));
    }
    /** A finite solid or an old hole can provide less mass than an infinite-plate estimate. */
    public static LocalImpactModel.Plan clipped(LocalImpactModel.Plan plan,double removedVolumeM3,double density){
        double mass=Math.min(plan.ejectaMassKg(),Math.max(0,removedVolumeM3)*density);
        double fraction=plan.ejectaMassKg()>0?mass/plan.ejectaMassKg():0;
        return new LocalImpactModel.Plan(plan.penetrationDepthM(),plan.entryRadiusM(),plan.exitRadiusM(),plan.spallDepthM(),plan.fractureRadiusM(),
                mass,plan.ejectaEnergyJ()*fraction,plan.heatKelvin(),plan.rimHeightM(),plan.localFailure(),
                plan.structuralEnergyJ(),plan.geometryWorkJ(),plan.cohesiveWorkJ(),plan.heatEnergyJ());
    }
    private ImpactPlans(){}
}
