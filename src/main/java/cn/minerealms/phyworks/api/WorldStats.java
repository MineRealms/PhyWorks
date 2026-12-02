package cn.minerealms.phyworks.api;

public record WorldStats(int bodies, int dynamicBodies, int shapes, long steps,
                         double droppedSeconds, long lastAdvanceNanos, long nativeErrors,
                         int cookedMeshes, int cookedTriangles) { }
