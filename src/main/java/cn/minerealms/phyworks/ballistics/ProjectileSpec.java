package cn.minerealms.phyworks.ballistics;

/** SI inputs; diameter is the projectile's cross-section, not the game's visual hitbox. */
public record ProjectileSpec(double massKg, double diameterM, double penetrationFactor, double ricochetRetention) {
    public static final ProjectileSpec DEFAULT = new ProjectileSpec(.008, .009, 1, .45);

    public ProjectileSpec {
        if (!Double.isFinite(massKg) || massKg < .00001 || massKg > 100
                || !Double.isFinite(diameterM) || diameterM < .0001 || diameterM > 1
                || !Double.isFinite(penetrationFactor) || penetrationFactor < .01 || penetrationFactor > 1000
                || !Double.isFinite(ricochetRetention) || ricochetRetention < 0 || ricochetRetention > 1)
            throw new IllegalArgumentException("Invalid projectile physical parameters");
    }
}
