package cn.minerealms.phyworks.ballistics;

import cn.minerealms.phyworks.api.PhysicsMaterial;
import cn.minerealms.phyworks.api.Vector3;

/** Bounded plate-work approximation, separate from native rigid-body contact. */
public final class ImpactSolver {
    public enum Response { STOP, PENETRATE, RICOCHET }
    public record Result(Response response, Vector3 velocityMps, Vector3 impulseNs,
                         double incomingEnergyJ, double remainingEnergyJ, double resistanceJ) {
        public double damageScale() { return incomingEnergyJ == 0 ? 0 : remainingEnergyJ / incomingEnergyJ; }
    }

    public static Result solve(ProjectileSpec projectile, PhysicsMaterial material, Vector3 velocityMps,
                               Vector3 normal, double pathThicknessM, BallisticSettings settings) {
        double speed = velocityMps.length();
        if (speed > 100_000 || !Double.isFinite(pathThicknessM) || pathThicknessM < 0 || pathThicknessM > 64)
            throw new IllegalArgumentException("Impact exceeds supported speed or path thickness");
        double energy = .5 * projectile.massKg() * speed * speed;
        if (speed < 1e-8 || energy <= settings.minEnergyJ())
            return result(Response.STOP, projectile, velocityMps, Vector3.ZERO, energy, 0, 0);
        Vector3 direction = velocityMps.scale(1 / speed);
        double normalLength = normal.length();
        if (normalLength < 1e-8) throw new IllegalArgumentException("Impact normal must be nonzero");
        Vector3 n = normal.scale(1 / normalLength);
        double dot = dot(direction, n);
        if (dot > 0) { n = n.scale(-1); dot = -dot; }
        double grazingDegrees = Math.toDegrees(Math.asin(Math.min(1, -dot)));
        double area = Math.PI * projectile.diameterM() * projectile.diameterM() * .25;
        double resistance = Math.max(0, material.yieldStrengthMPa()) * 1e6 * area * pathThicknessM
                * material.penetrationResistance() * settings.resistanceScale() / projectile.penetrationFactor();
        double normalSpeed=-dot*speed;
        double normalEnergy=.5*projectile.massKg()*normalSpeed*normalSpeed;
        double contactDepth=Math.min(projectile.diameterM()*.5,pathThicknessM*(-dot));
        double normalWork=Math.min(material.hardnessMPa(),material.yieldStrengthMPa())*1e6*area*contactDepth
                *material.penetrationResistance()*settings.resistanceScale()/projectile.penetrationFactor();
        if (settings.ricochet() && normalEnergy<normalWork && material.hardnessMPa() > 0 && grazingDegrees < material.ricochetAngleDegrees()
                && projectile.ricochetRetention() > 0) {
            Vector3 tangent=velocityMps.add(n.scale(normalSpeed));double tangentialSpeed=tangent.length();
            double restitution=material.contact().restitution();
            double frictionLoss=material.contact().dynamicFriction()*(1+restitution)*normalSpeed;
            Vector3 outgoing=tangentialSpeed<1e-8?Vector3.ZERO:tangent.scale(Math.max(0,tangentialSpeed-frictionLoss)/tangentialSpeed);
            outgoing=outgoing.add(n.scale(restitution*normalSpeed));
            double remaining=.5*projectile.massKg()*outgoing.length()*outgoing.length();
            double limit=energy*projectile.ricochetRetention();
            if(remaining>limit){outgoing=outgoing.scale(Math.sqrt(limit/remaining));remaining=limit;}
            if(remaining<=settings.minEnergyJ())return result(Response.STOP,projectile,velocityMps,Vector3.ZERO,energy,0,resistance);
            return result(Response.RICOCHET, projectile, velocityMps, outgoing, energy, remaining, resistance);
        }
        if (settings.penetration() && energy - resistance > settings.minEnergyJ()) {
            double remaining = energy - resistance;
            return result(Response.PENETRATE, projectile, velocityMps,
                    direction.scale(Math.sqrt(2 * remaining / projectile.massKg())), energy, remaining, resistance);
        }
        return result(Response.STOP, projectile, velocityMps, Vector3.ZERO, energy, 0, resistance);
    }

    private static Result result(Response response, ProjectileSpec projectile, Vector3 before, Vector3 after,
                                 double incoming, double remaining, double resistance) {
        return new Result(response, after, before.subtract(after).scale(projectile.massKg()), incoming, remaining, resistance);
    }

    private static double dot(Vector3 a, Vector3 b) { return a.x() * b.x() + a.y() * b.y() + a.z() * b.z(); }
    private ImpactSolver() { }
}
