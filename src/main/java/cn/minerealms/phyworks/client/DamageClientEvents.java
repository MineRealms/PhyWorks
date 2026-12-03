package cn.minerealms.phyworks.client;

import cn.minerealms.phyworks.PhyWorks;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.eventbus.api.SubscribeEvent;

@Mod.EventBusSubscriber(modid=PhyWorks.MOD_ID,value=Dist.CLIENT)
public final class DamageClientEvents {
    //? if forge {
    @SubscribeEvent public static void tick(net.minecraftforge.event.TickEvent.ClientTickEvent event){
        if(event.phase==net.minecraftforge.event.TickEvent.Phase.END){DamageClient.tick();DebrisClient.tick();ClientSmoke.tick();ReplicationClientSmoke.tick();}
    }
    //?}
    //? if neoforge {
    /*@SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event){DamageClient.tick();DebrisClient.tick();ClientSmoke.tick();ReplicationClientSmoke.tick();}*///?}
    private DamageClientEvents(){ }
}
