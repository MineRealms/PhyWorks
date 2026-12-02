package cn.minerealms.phyworks.api;

import java.util.Objects;

public record WorldSettings(Vector3 origin, Vector3 gravity, double fixedStepSeconds,
                            int maxSubsteps, int maxBodies, int maxShapes) {
    public static WorldSettings defaults() {
        return new WorldSettings(Vector3.ZERO, new Vector3(0, -9.81, 0), 1.0 / 60.0, 4, 1024, 16384);
    }

    public WorldSettings {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(gravity, "gravity");
        if (gravity.length() > 1000 || !Double.isFinite(fixedStepSeconds)
                || fixedStepSeconds < 1.0 / 240.0 || fixedStepSeconds > 0.05
                || maxSubsteps < 1 || maxSubsteps > 16 || maxBodies < 1 || maxBodies > 65536
                || maxShapes < 1 || maxShapes > 262144) {
            throw new IllegalArgumentException("Invalid physics world settings");
        }
    }
}
