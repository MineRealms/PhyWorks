package cn.minerealms.phyworks.client;

import cn.minerealms.phyworks.PhyWorks;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

@Mod.EventBusSubscriber(modid = PhyWorks.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class PhyWorksClient {
    @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
        if (ModList.get().isLoaded("assimploader")) event.enqueueWork(()->{PhyWorksWorkbenchExtension.register();AssimpDamageClient.register();});
    }
    private PhyWorksClient() { }
}
