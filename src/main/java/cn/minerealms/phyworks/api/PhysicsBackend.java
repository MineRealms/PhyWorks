package cn.minerealms.phyworks.api;

public interface PhysicsBackend {
    String id();
    PhysicsWorld createWorld(WorldSettings settings);
}
