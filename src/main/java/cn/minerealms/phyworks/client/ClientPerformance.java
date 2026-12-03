package cn.minerealms.phyworks.client;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.PerformanceMode;
import cn.minerealms.phyworks.network.*;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.fml.loading.FMLPaths;
import java.nio.file.*;
import java.util.*;

/** Connection-scoped server display and machine-local cosmetic preferences. No physics mutations. */
public final class ClientPerformance {
    public enum Effects {FULL,REDUCED,MINIMAL}
    private static Object connection;
    private static PerformanceMode mode;
    private static Effects effects=Effects.FULL;
    private static ClientCosmeticSettings settings=ClientCosmeticSettings.DEFAULT;
    private static boolean loaded;
    private static long effectTick=Long.MIN_VALUE;
    private static int used;
    private static long effectPackets,particles;
    public static void tick(){
        var current=Minecraft.getInstance().getConnection();
        if(current!=connection){connection=current;mode=null;effectTick=Long.MIN_VALUE;used=0;}
    }
    public static void receive(PerformancePacket packet){tick();if(connection!=null){mode=packet.mode();PhyWorks.LOGGER.info("Server performance policy: {}",mode);}}
    static long effectPackets(){return effectPackets;}
    static long particles(){return particles;}
    public static String modeLabel(){tick();return mode==null?"Unavailable":mode.name();}
    public static Effects effects(){
        if(!loaded){loaded=true;Path path=path();if(Files.isRegularFile(path))try{
            settings=ClientCosmeticSettings.read(JsonParser.parseString(Files.readString(path)).getAsJsonObject());effects=Effects.valueOf(settings.impactEffects());
        }catch(Exception invalid){PhyWorks.LOGGER.warn("Cannot load client impact preference; using FULL",invalid);}}
        return effects;
    }
    public static void effects(String value){
        effects();effects=Effects.valueOf(value);settings=new ClientCosmeticSettings(value,settings.debrisLifetimeSeconds(),settings.debrisMaxFragments(),settings.debrisStepBudget());save();
    }
    public static double debrisLifetimeSeconds(){effects();return settings.debrisLifetimeSeconds();}
    public static int debrisMaxFragments(){effects();return settings.debrisMaxFragments();}
    public static int debrisStepBudget(){effects();return settings.debrisStepBudget();}
    public static void debrisLifetimeSeconds(double value){effects();settings=new ClientCosmeticSettings(effects.name(),value,settings.debrisMaxFragments(),settings.debrisStepBudget());save();}
    public static void debrisMaxFragments(int value){effects();settings=new ClientCosmeticSettings(effects.name(),settings.debrisLifetimeSeconds(),value,settings.debrisStepBudget());save();}
    public static void debrisStepBudget(int value){effects();settings=new ClientCosmeticSettings(effects.name(),settings.debrisLifetimeSeconds(),settings.debrisMaxFragments(),value);save();}
    private static void save(){
        try{
            JsonObject existing=Files.isRegularFile(path())?JsonParser.parseString(Files.readString(path())).getAsJsonObject():new JsonObject();
            Files.createDirectories(path().getParent());Files.writeString(path(),settings.merge(existing).toString()+System.lineSeparator());
        }
        catch(java.io.IOException failure){PhyWorks.LOGGER.warn("Cannot save client impact preference",failure);}
        catch(RuntimeException failure){PhyWorks.LOGGER.warn("Cannot merge invalid client preferences",failure);}
    }
    private static Path path(){return FMLPaths.CONFIGDIR.get().resolve("phyworks-client.json");}
    public static void receive(ImpactEffectPacket packet){
        tick();var world=Minecraft.getInstance().level;var player=Minecraft.getInstance().player;
        if(world==null||player==null||!world.dimension().location().equals(packet.dimension())
                ||player.distanceToSqr(packet.position().x(),packet.position().y(),packet.position().z())>96*96)return;
        int divisor=switch(effects()){case FULL->1;case REDUCED->4;case MINIMAL->16;};
        if(effectTick!=world.getGameTime()){effectTick=world.getGameTime();used=0;}
        int count=Math.min(Math.max(0,256/divisor-used),(packet.count()+divisor-1)/divisor);used+=count;
        effectPackets++;particles+=count;
        ParticleOptions particle=switch(packet.effect()){
            case WOOD->new BlockParticleOption(ParticleTypes.BLOCK,Blocks.OAK_PLANKS.defaultBlockState());
            case STONE->new BlockParticleOption(ParticleTypes.BLOCK,Blocks.GRAY_CONCRETE.defaultBlockState());
            case GLASS->new BlockParticleOption(ParticleTypes.BLOCK,Blocks.GLASS.defaultBlockState());
            case SPARKS->ParticleTypes.CRIT;case NONE->null;default->ParticleTypes.SMOKE;
        };
        if(particle==null)return;
        var random=new Random(packet.seed());var p=packet.position().add(packet.normal().scale(.015));
        for(int i=0;i<packet.count();i++){
            double x=p.x()+random.nextGaussian()*.025,y=p.y()+random.nextGaussian()*.025,z=p.z()+random.nextGaussian()*.025;
            double vx=random.nextGaussian()*packet.speed(),vy=random.nextGaussian()*packet.speed(),vz=random.nextGaussian()*packet.speed();
            if(i<count)world.addParticle(particle,x,y,z,vx,vy,vz);
        }
    }
    private ClientPerformance(){}
}
