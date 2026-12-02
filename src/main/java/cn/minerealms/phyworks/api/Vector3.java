package cn.minerealms.phyworks.api;

public record Vector3(double x, double y, double z) {
    public static final Vector3 ZERO = new Vector3(0, 0, 0);

    public Vector3 {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("Vector components must be finite");
        }
    }

    public Vector3 add(Vector3 other) { return new Vector3(x + other.x, y + other.y, z + other.z); }
    public Vector3 subtract(Vector3 other) { return new Vector3(x - other.x, y - other.y, z - other.z); }
    public Vector3 scale(double factor) { return new Vector3(x * factor, y * factor, z * factor); }
    public double length() { return Math.hypot(Math.hypot(x, y), z); }
}
