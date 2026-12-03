package cn.minerealms.phyworks.client;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.geometry.DamageMeshCodec;
import cn.minerealms.phyworks.network.*;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.ModList;

import java.util.*;
import java.util.concurrent.*;

/** Clients decode server topology; they never rerun a material response or CSG cut. */
public final class DamageClient {
    private record Key(long position,UUID identity,String part) { }
    private static final DamageAssembler ASSEMBLER=new DamageAssembler();
    private static final Map<Key,DamagePacket> LATEST=new LinkedHashMap<>();
    private static final Map<Key,Long> APPLIED=new HashMap<>();
    private static final ThreadPoolExecutor DECODER=new ThreadPoolExecutor(1,1,10,TimeUnit.SECONDS,new ArrayBlockingQueue<>(8),task->{
        Thread thread=new Thread(task,"PhyWorks snapshot decode");thread.setDaemon(true);return thread;
    },new ThreadPoolExecutor.AbortPolicy());
    static { DECODER.allowCoreThreadTimeOut(true); }
    private static Object level;
    private static long epoch;

    public static void receive(DamagePacket packet){
        tick();var world=Minecraft.getInstance().level;
        if(world==null || !world.dimension().location().equals(packet.dimension()) || !ModList.get().isLoaded("assimploader"))return;
        Key key=new Key(packet.position().asLong(),packet.instanceId(),packet.part());
        var previous=LATEST.get(key);
        if(packet.revision()==0){LATEST.remove(key);APPLIED.remove(key);ASSEMBLER.accept(packet,System.nanoTime());AssimpDamageClient.remove(packet.position(),packet.instanceId(),packet.part());return;}
        if(APPLIED.getOrDefault(key,0L)>=packet.revision())return;
        if(previous!=null && previous.revision()>packet.revision())return;
        if(!LATEST.containsKey(key) && LATEST.size()>=128)return;
        LATEST.put(key,packet);
        DamageAssembler.Complete complete;
        try{complete=ASSEMBLER.accept(packet,System.nanoTime());}
        catch(RuntimeException invalid){PhyWorks.LOGGER.warn("Rejected damage transfer {}",packet.transferId(),invalid);return;}
        if(complete==null)return;
        long session=epoch;
        try { DECODER.execute(()->{
            try {
                var decoded=DamageMeshCodec.decode(complete.encoded());
                Minecraft.getInstance().execute(()->{
                    var latest=LATEST.get(key);
                    if(session==epoch && level==Minecraft.getInstance().level && latest!=null
                            && latest.transferId().equals(packet.transferId())){
                        if(AssimpDamageClient.accept(packet,decoded))APPLIED.put(key,packet.revision());
                        LATEST.remove(key);
                    }
                });
            }catch(RuntimeException failure){PhyWorks.LOGGER.warn("Cannot decode server damage snapshot {}",packet.transferId(),failure);}
        }); }catch(RejectedExecutionException busy){LATEST.remove(key);PhyWorks.LOGGER.warn("Damage snapshot decoder queue is full; waiting for a tracking refresh");}
    }
    public static void pose(FragmentPosePacket packet){
        tick();var world=Minecraft.getInstance().level;
        if(world!=null&&world.dimension().location().equals(packet.dimension())&&ModList.get().isLoaded("assimploader"))AssimpDamageClient.pose(packet);
    }

    public static void tick(){
        ClientPerformance.tick();
        var current=Minecraft.getInstance().level;
        if(current!=level){level=current;epoch++;ASSEMBLER.clear();LATEST.clear();APPLIED.clear();if(ModList.get().isLoaded("assimploader"))AssimpDamageClient.clear();}
        ASSEMBLER.expire(System.nanoTime());
        if(current!=null && ModList.get().isLoaded("assimploader") && current.getGameTime()%20==0){
            AssimpDamageClient.prune(current);
            LATEST.keySet().removeIf(key->!current.hasChunkAt(net.minecraft.core.BlockPos.of(key.position())));
            APPLIED.keySet().removeIf(key->!AssimpDamageClient.contains(key.position(),key.identity(),key.part()));
        }
    }
    private DamageClient() { }
}
