package cn.minerealms.phyworks.api;

import java.util.Objects;

/** Contact response and approximate projectile/structure inputs in SI units. */
public record PhysicsMaterial(String id, SurfaceMaterial contact, float densityKgM3,
                              float hardnessMPa, float yieldStrengthMPa,
                              float penetrationResistance, float ricochetAngleDegrees,
                              float spallFactor, float fragmentationThresholdJ, ImpactEffect impactEffect,DamageProperties damage) {
    public enum ImpactEffect { NONE, DUST, WOOD, STONE, GLASS, SPARKS }

    public PhysicsMaterial(String id,SurfaceMaterial contact,float densityKgM3,float hardnessMPa,float yieldStrengthMPa,
                           float penetrationResistance,float ricochetAngleDegrees,float spallFactor,float fragmentationThresholdJ,ImpactEffect impactEffect){
        this(id,contact,densityKgM3,hardnessMPa,yieldStrengthMPa,penetrationResistance,ricochetAngleDegrees,spallFactor,fragmentationThresholdJ,
                impactEffect,DamageProperties.defaults(impactEffect,densityKgM3));
    }

    public PhysicsMaterial(String id, SurfaceMaterial contact, float densityKgM3, float hardnessMPa,
                           float yieldStrengthMPa, float penetrationResistance, float ricochetAngleDegrees,
                           float spallFactor, float fragmentationThresholdJ) {
        this(id, contact, densityKgM3, hardnessMPa, yieldStrengthMPa, penetrationResistance,
                ricochetAngleDegrees, spallFactor, fragmentationThresholdJ, ImpactEffect.DUST);
    }
    public static final PhysicsMaterial DEFAULT = new PhysicsMaterial("phyworks:default", SurfaceMaterial.DEFAULT,
            1800, 100, 30, 1, 18, .15f, 250);

    public PhysicsMaterial {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(contact, "contact");
        Objects.requireNonNull(impactEffect, "impactEffect");
        Objects.requireNonNull(damage,"damage");
        if (id.isBlank() || id.length() > 256 || id.chars().anyMatch(c -> c < 32) || !id.equals(contact.id())
                || !Float.isFinite(densityKgM3) || densityKgM3 < 1 || densityKgM3 > 30_000
                || !Float.isFinite(hardnessMPa) || hardnessMPa < 0 || hardnessMPa > 100_000
                || !Float.isFinite(yieldStrengthMPa) || yieldStrengthMPa < 0 || yieldStrengthMPa > 100_000
                || !Float.isFinite(penetrationResistance) || penetrationResistance < 0 || penetrationResistance > 1_000_000
                || !Float.isFinite(ricochetAngleDegrees) || ricochetAngleDegrees < 0 || ricochetAngleDegrees > 90
                || !Float.isFinite(spallFactor) || spallFactor < 0 || spallFactor > 100
                || !Float.isFinite(fragmentationThresholdJ) || fragmentationThresholdJ < 0 || fragmentationThresholdJ > 1.0e9f) {
            throw new IllegalArgumentException("Invalid physics material: " + id);
        }
    }

    public static PhysicsMaterial contactOnly(SurfaceMaterial material) {
        return new PhysicsMaterial(material.id(), material, DEFAULT.densityKgM3, DEFAULT.hardnessMPa,
                DEFAULT.yieldStrengthMPa, DEFAULT.penetrationResistance, DEFAULT.ricochetAngleDegrees,
                DEFAULT.spallFactor, DEFAULT.fragmentationThresholdJ);
    }
}
