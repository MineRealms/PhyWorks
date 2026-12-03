package cn.minerealms.phyworks.compat.tacz;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.minecraft.PhysicsMaterials;
import cn.minerealms.phyworks.minecraft.ServerPhysics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.Projectile;
import java.util.List;

/** Isolated development-server verification; instantiates and ticks the real, transformed TaCZ class. */
public final class TaczSmoke {
    public static void run(ServerLevel level) {
        var world=ServerPhysics.world(level);var spawn=level.getSharedSpawnPos();
        Vector3 origin=new Vector3(spawn.getX()+20,spawn.getY()+80,spawn.getZ()+20);
        BodyHandle steel=world.addBody(new BodyDefinition(BodyType.STATIC,origin,Rotation.IDENTITY,
                List.of(new BoxCollider("steel",Vector3.ZERO,new Vector3(4,.1,4),PhysicsMaterials.resolve("phyworks:steel"))),List.of(),
                PhysicsMaterials.resolve("phyworks:steel").contact(),1));
        try {
            long hits=TaczPhysicsBridge.hits(),stops=TaczPhysicsBridge.stops();
            Projectile slow=bullet(level,origin.add(new Vector3(0,.2,0)),new Vector3(0,-.5,0));
            slow.tick();
            if(!slow.isRemoved()||TaczPhysicsBridge.hits()!=hits+1||TaczPhysicsBridge.stops()!=stops+1)
                throw new IllegalStateException("Actual TaCZ tick did not stop on the native plate");
            long bounces=TaczPhysicsBridge.ricochets();
            Projectile grazing=bullet(level,origin.add(new Vector3(-1,.2,0)),new Vector3(2,-.2,0));
            grazing.tick();
            if(grazing.isRemoved()||grazing.getDeltaMovement().y()<=0||TaczPhysicsBridge.ricochets()!=bounces+1
                    ||grazing.getY()<=origin.y()+.1)
                throw new IllegalStateException("Actual TaCZ ricochet or contact settling failed");
            grazing.discard();
        } finally {world.removeBody(steel);}
        BodyHandle thin=world.addBody(new BodyDefinition(BodyType.STATIC,origin,Rotation.IDENTITY,
                List.of(new BoxCollider("thin",Vector3.ZERO,new Vector3(4,.005,4),PhysicsMaterials.resolve("phyworks:wood"))),List.of(),
                PhysicsMaterials.resolve("phyworks:wood").contact(),1));
        try {
            long penetrations=TaczPhysicsBridge.penetrations();
            Projectile fast=bullet(level,origin.add(new Vector3(0,1,0)),new Vector3(0,-20,0));
            fast.tick();
            if(fast.isRemoved()||TaczPhysicsBridge.penetrations()!=penetrations+1||fast.getDeltaMovement().length()>=20)
                throw new IllegalStateException("Actual TaCZ penetration did not retain a slower bullet");
            fast.tick();
            if(fast.isRemoved()||TaczPhysicsBridge.penetrations()!=penetrations+1)
                throw new IllegalStateException("One plate charged penetration more than once or the bullet stopped: removed="
                        +fast.isRemoved()+", count="+TaczPhysicsBridge.penetrations()+", expected="+(penetrations+1)+", pos="+fast.position());
            fast.discard();
        } finally {world.removeBody(thin);}
        BodyHandle front=world.addBody(new BodyDefinition(BodyType.STATIC,origin,Rotation.IDENTITY,
                List.of(new BoxCollider("wood",Vector3.ZERO,new Vector3(4,.01,4),PhysicsMaterials.resolve("phyworks:wood"))),
                SurfaceMaterial.DEFAULT,1));
        BodyHandle back=world.addBody(new BodyDefinition(BodyType.STATIC,origin.add(new Vector3(0,-2,0)),Rotation.IDENTITY,
                List.of(new BoxCollider("steel",Vector3.ZERO,new Vector3(4,.005,4),PhysicsMaterials.resolve("phyworks:steel"))),
                SurfaceMaterial.DEFAULT,1));
        try {
            long previous=TaczPhysicsBridge.penetrations();
            Projectile fast=bullet(level,origin.add(new Vector3(0,1,0)),new Vector3(0,-20,0));
            fast.tick();
            if(fast.isRemoved()||TaczPhysicsBridge.penetrations()!=previous+2||fast.getY()>=origin.y()-2)
                throw new IllegalStateException("One actual TaCZ tick failed to penetrate ordered wood/steel layers");
            fast.tick();
            if(TaczPhysicsBridge.penetrations()!=previous+2)
                throw new IllegalStateException("Continuation charged an already-passed layer again");
            fast.discard();
        } finally {world.removeBody(front);world.removeBody(back);}
        PhyWorks.LOGGER.info("PHYWORKS_TACZ_PASS realBulletTick STOP/PENETRATE/RICOCHET, remaining-time multilayer continuation, no double charge; {}",TaczPhysicsBridge.status());
        if(Boolean.getBoolean("phyworks.kubejsSmoke"))cn.minerealms.phyworks.compat.kubejs.KubeJSSmoke.verify();
    }

    private static Projectile bullet(ServerLevel level,Vector3 position,Vector3 velocity) {
        var type=BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.tryParse("tacz:bullet"));
        var entity=type.create(level);
        if(!(entity instanceof Projectile projectile))throw new IllegalStateException("TaCZ bullet type is missing");
        projectile.setPos(position.x(),position.y(),position.z());
        projectile.setDeltaMovement(velocity.x(),velocity.y(),velocity.z());
        return projectile;
    }
    private TaczSmoke() { }
}
