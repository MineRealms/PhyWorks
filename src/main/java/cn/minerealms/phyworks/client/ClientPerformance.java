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
    private static boolean loaded;
    private static long effectTick=Long.MIN_VALUE;
    private static int used;
    public static void tick(){
        var current=Minecraft.getInstance().getConnection();
        if(current!=connection){connection=current;mode=null;effectTick=Long.MIN_VALUE;used=0;}
    }
    public static void receive(PerformancePacket packet){tick();if(connection!=null)mode=packet.mode();}
    public static String modeLabel(){tick();return mode==null?"Unavailable":mode.name();}
    public static Effects effects(){
        if(!loaded){loaded=true;Path path=path();if(Files.isRegularFile(path))try{
            var data=JsonParser.parseString(Files.readString(path)).getAsJsonObject();effects=Effects.valueOf(data.get("impactEffects").getAsString());
        }catch(Exception invalid){PhyWorks.LOGGER.warn("Cannot load client impact preference; using FULL",invalid);}}
        return effects;
    }
    public static void effects(String value){
        effects=Effects.valueOf(value);loaded=true;var data=new JsonObject();data.addProperty("impactEffects",effects.name());
        try{Files.createDirectories(path().getParent());Files.writeString(path(),data.toString()+System.lineSeparator());}
        catch(java.io.IOException failure){PhyWorks.LOGGER.warn("Cannot save client impact preference",failure);}
    }
    private static Path path(){return FMLPaths.CONFIGDIR.get().resolve("phyworks-client.json");}
    public static void receive(ImpactEffectPacket packet){
        tick();var world=Minecraft.getInstance().level;var player=Minecraft.getInstance().player;
        if(world==null||player==null||!world.dimension().location().equals(packet.dimension())
                ||player.distanceToSqr(packet.position().x(),packet.position().y(),packet.position().z())>96*96)return;
        int divisor=switch(effects()){case FULL->1;case REDUCED->4;case MINIMAL->16;};
        if(effectTick!=world.getGameTime()){effectTick=world.getGameTime();used=0;}
        int count=Math.min(Math.max(0,256/divisor-used),(packet.count()+divisor-1)/divisor);used+=count;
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
