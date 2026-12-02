package cn.minerealms.phyworks.ballistics;

public record BallisticSettings(boolean enabled, boolean penetration, boolean ricochet, boolean impulse,
                                boolean particles, boolean logHits, double resistanceScale,
                                double fallbackThicknessM, double maxThicknessM, double minEnergyJ,
                                int maxInteractions, double maxTraceM) {
    public static final BallisticSettings DEFAULT = new BallisticSettings(true, true, true, true, true, false,
            1, .02, 4, 1, 8, 256);

    public BallisticSettings {
        if (!Double.isFinite(resistanceScale) || resistanceScale < .001 || resistanceScale > 1000
                || !Double.isFinite(fallbackThicknessM) || fallbackThicknessM < .0001 || fallbackThicknessM > 10
                || !Double.isFinite(maxThicknessM) || maxThicknessM < fallbackThicknessM || maxThicknessM > 64
                || !Double.isFinite(minEnergyJ) || minEnergyJ < 0 || minEnergyJ > 1_000_000
                || maxInteractions < 1 || maxInteractions > 64
                || !Double.isFinite(maxTraceM) || maxTraceM < 1 || maxTraceM > 2048)
            throw new IllegalArgumentException("Invalid ballistic settings");
    }
}
