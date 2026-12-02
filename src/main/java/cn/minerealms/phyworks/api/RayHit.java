package cn.minerealms.phyworks.api;

public record RayHit(BodyHandle body, String part, PhysicsMaterial material,
                     Vector3 position, Vector3 normal, double distance) {
    public String materialId() { return material.id(); }
}
