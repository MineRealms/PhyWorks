package cn.minerealms.phyworks;

import cn.minerealms.phyworks.minecraft.ServerEvents;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(PhyWorks.MOD_ID)
public final class PhyWorks {
    public static final String MOD_ID = "phyworks";
    public static final Logger LOGGER = LoggerFactory.getLogger("PhyWorks");

    public PhyWorks() {
        cn.minerealms.phyworks.network.PhysicsNetworking.register();
        MinecraftForge.EVENT_BUS.register(ServerEvents.class);
        LOGGER.info("PhyWorks loaded; native physics initializes on the server thread at world start");
    }
}
