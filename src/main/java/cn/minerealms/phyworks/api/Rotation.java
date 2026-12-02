package cn.minerealms.phyworks.api;

public record Rotation(float x, float y, float z, float w) {
    public static final Rotation IDENTITY = new Rotation(0, 0, 0, 1);

    public Rotation {
        double norm = (double) x * x + (double) y * y + (double) z * z + (double) w * w;
        if (!Double.isFinite(norm) || Math.abs(norm - 1.0) > 0.001) {
            throw new IllegalArgumentException("Rotation must be a finite unit quaternion");
        }
    }
}
