package cn.minerealms.phyworks.backend.physx;

import cn.minerealms.phyworks.api.PhysicsBackend;
import cn.minerealms.phyworks.api.PhysicsWorld;
import cn.minerealms.phyworks.api.WorldSettings;

public final class PhysXBackend implements PhysicsBackend {
    @Override public String id() { return "phyworks:physx"; }
    @Override public PhysicsWorld createWorld(WorldSettings settings) { return new PhysXWorld(settings); }
}
