package cn.minerealms.phyworks.client;

import cn.minerealms.phyworks.network.ImpactPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;

/** Uses server outcomes for remote tracers; clients never run material or penetration rules. */
public final class ImpactClientEffects {
    private static ImpactPacket last;
    public static void receive(ImpactPacket packet){
        var level=Minecraft.getInstance().level;
        if(level==null||!level.dimension().location().equals(packet.dimension()))return;
        var entity=level.getEntity(packet.entityId());
        if(entity instanceof Projectile&&entity.getUUID().equals(packet.entityUuid())){
            entity.setPos(packet.position().x(),packet.position().y(),packet.position().z());
            entity.setDeltaMovement(new Vec3(packet.velocity().x(),packet.velocity().y(),packet.velocity().z()));
            entity.hasImpulse=true;
        }
        last=packet;
    }
    public static ImpactPacket last(){return last;}
    private ImpactClientEffects(){}
}
