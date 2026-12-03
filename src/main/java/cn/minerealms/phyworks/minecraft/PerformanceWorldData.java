package cn.minerealms.phyworks.minecraft;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.PerformanceMode;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** One saved server policy in the overworld, shared by every dimension. */
public final class PerformanceWorldData extends SavedData {
    public static final String KEY="phyworks_performance";
    private PerformanceMode mode=PerformanceMode.NORMAL;
    public static PerformanceWorldData get(MinecraftServer server){
        //? if forge {
        return server.overworld().getDataStorage().computeIfAbsent(PerformanceWorldData::load,PerformanceWorldData::new,KEY);
        //?}
        //? if neoforge {
        /*return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(PerformanceWorldData::new,(tag,registries)->load(tag),null),KEY);*///?}
    }
    public PerformanceMode mode(){return mode;}
    void mode(PerformanceMode value){if(value!=mode){mode=value;setDirty();}}
    public static PerformanceWorldData load(CompoundTag tag){
        var data=new PerformanceWorldData();
        try{data.mode=PerformanceMode.valueOf(tag.getString("mode"));}
        catch(IllegalArgumentException invalid){PhyWorks.LOGGER.warn("Invalid saved performance mode; using NORMAL");}
        return data;
    }
    public CompoundTag saveData(CompoundTag tag){tag.putInt("version",1);tag.putString("mode",mode.name());return tag;}
    //? if forge {
    @Override public CompoundTag save(CompoundTag tag){return saveData(tag);}
    //?}
    //? if neoforge {
    /*@Override public CompoundTag save(CompoundTag tag,net.minecraft.core.HolderLookup.Provider registries){return saveData(tag);}*///?}
}
