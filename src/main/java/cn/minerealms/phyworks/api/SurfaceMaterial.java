package cn.minerealms.phyworks.api;

import java.util.Objects;

/** Contact properties only. Penetration and fracture profiles are separate. */
public record SurfaceMaterial(String id, float staticFriction, float dynamicFriction, float restitution) {
    public static final SurfaceMaterial DEFAULT = new SurfaceMaterial("phyworks:default", 0.6f, 0.5f, 0.05f);

    public SurfaceMaterial {
        Objects.requireNonNull(id, "material id");
        if (id.isBlank() || id.length() > 256 || !Float.isFinite(staticFriction)
                || !Float.isFinite(dynamicFriction) || !Float.isFinite(restitution)
                || staticFriction < 0 || staticFriction > 10 || dynamicFriction < 0
                || dynamicFriction > staticFriction || restitution < 0 || restitution > 1) {
            throw new IllegalArgumentException("Invalid contact material: " + id);
        }
    }
}
