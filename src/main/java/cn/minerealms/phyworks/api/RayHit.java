package cn.minerealms.phyworks.api;

public record RayHit(BodyHandle body, String part, String materialId,
                     Vector3 position, Vector3 normal, double distance) { }
