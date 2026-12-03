package cn.minerealms.phyworks.minecraft;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.geometry.DamageMeshCodec;
import cn.minerealms.phyworks.api.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;

/** Runtime damage is world data, separate from frozen source assets and client resource reloads. */
public final class DamageWorldData extends SavedData {
    public static final String KEY="phyworks_mesh_damage";
    public static final long MAX_BYTES=64L*1024*1024;
    public record Entry(BlockPos position, UUID instanceId, String profile, String fingerprint, String part, long revision,
                        DamageMeshCodec.Encoded encoded,Map<Integer,BodyState> fragmentPoses) {
        public Entry(BlockPos position,UUID instanceId,String profile,String fingerprint,String part,long revision,DamageMeshCodec.Encoded encoded){
            this(position,instanceId,profile,fingerprint,part,revision,encoded,Map.of());
        }
        public Entry(BlockPos position,UUID instanceId,String profile,String fingerprint,String part,long revision,DamageMeshCodec.Encoded encoded,BodyState fragmentPose){
            this(position,instanceId,profile,fingerprint,part,revision,encoded,fragmentPose==null?Map.of():Map.of(1,fragmentPose));
        }
        public Entry {
            if(position==null || instanceId==null || profile==null || profile.isEmpty() || profile.length()>256 || fingerprint==null
                    || fingerprint.isEmpty() || fingerprint.length()>256 || part==null || part.isEmpty() || part.length()>256
                    || revision<1 || revision>4096 || encoded==null) throw new IllegalArgumentException("Invalid saved damage identity");
            position=position.immutable();
            fragmentPoses=Map.copyOf(fragmentPoses);
            if(fragmentPoses.size()>32)throw new IllegalArgumentException("Too many saved fragment poses");
            for(var e:fragmentPoses.entrySet())if(e.getKey()<1||e.getKey()>262144||e.getValue().position().subtract(new Vector3(position.getX()+.5,position.getY(),position.getZ()+.5)).length()>128)
                throw new IllegalArgumentException("Invalid saved fragment pose");
        }
        public BodyState fragmentPose(){return fragmentPoses.get(1);}
    }
    private record Key(long position, UUID identity, String part) { }
    private final Map<Key,Entry> entries=new LinkedHashMap<>();
    private long bytes;

    public static DamageWorldData get(ServerLevel level) {
        //? if forge {
        return level.getDataStorage().computeIfAbsent(DamageWorldData::load,DamageWorldData::new,KEY);
        //?}
        //? if neoforge {
        /*return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(DamageWorldData::new,(tag,registries)->load(tag),null),KEY);*///?}
    }
    public List<Entry> at(BlockPos position,UUID identity) {
        return entries.values().stream().filter(e->e.position().equals(position)&&e.instanceId().equals(identity)).toList();
    }
    public void checkCapacity(Entry value) {
        var old=entries.get(key(value));
        if (old==null && entries.size()>=2048 || bytes-(old==null?0:old.encoded().size())+value.encoded().size()>MAX_BYTES)
            throw new IllegalStateException("Saved damage world budget exceeded");
    }
    public void put(Entry value) {
        checkCapacity(value);var old=entries.put(key(value),value);
        bytes+=value.encoded().size()-(old==null?0:old.encoded().size());setDirty();
    }
    public void pose(BlockPos position,UUID identity,String part,BodyState pose){
        poses(position,identity,part,Map.of(1,pose));
    }
    public void poses(BlockPos position,UUID identity,String part,Map<Integer,BodyState> poses){
        var key=new Key(position.asLong(),identity,part);var old=entries.get(key);if(old==null||poses.equals(old.fragmentPoses()))return;
        entries.put(key,new Entry(old.position(),old.instanceId(),old.profile(),old.fingerprint(),old.part(),old.revision(),old.encoded(),poses));setDirty();
    }
    /** A new placed object at this coordinate cannot inherit an old object's damage. */
    public void pruneOtherInstances(BlockPos position,UUID identity) {
        var iterator=entries.values().iterator();boolean changed=false;
        while(iterator.hasNext()) {var entry=iterator.next();if(entry.position().equals(position)&&!entry.instanceId().equals(identity)){
            bytes-=entry.encoded().size();iterator.remove();changed=true;
        }}
        if(changed)setDirty();
    }
    public long byteSize(){return bytes;}
    public void remove(BlockPos position,UUID identity){
        var iterator=entries.values().iterator();boolean changed=false;
        while(iterator.hasNext()){var entry=iterator.next();if(entry.position().equals(position)&&entry.instanceId().equals(identity)){
            bytes-=entry.encoded().size();iterator.remove();changed=true;
        }}
        if(changed)setDirty();
    }
    public int size(){return entries.size();}
    private static Key key(Entry e){return new Key(e.position().asLong(),e.instanceId(),e.part());}
    public static DamageWorldData load(CompoundTag root) {
        var data=new DamageWorldData();if(root.getInt("version")!=1&&root.getInt("version")!=2)return data;
        ListTag list=root.getList("entries",Tag.TAG_COMPOUND);
        if(list.size()>2048){PhyWorks.LOGGER.error("Ignored oversized PhyWorks damage save");return data;}
        for(Tag item:list)try{
            var tag=(CompoundTag)item;
            Map<Integer,BodyState> poses=new LinkedHashMap<>();
            if(tag.contains("fragments")){
                var fragments=tag.getList("fragments",Tag.TAG_COMPOUND);if(fragments.size()>32)throw new IllegalArgumentException("Oversized saved fragment list");
                for(var fragment:fragments){var f=(CompoundTag)fragment;int id=f.getInt("id");if(poses.put(id,readPose(f))!=null)throw new IllegalArgumentException("Duplicate fragment ID");}
            }else if(tag.contains("fragment"))poses.put(1,readPose(tag.getCompound("fragment")));
            data.put(new Entry(BlockPos.of(tag.getLong("position")),tag.getUUID("instance"),tag.getString("profile"),tag.getString("fingerprint"),
                    tag.getString("part"),tag.getLong("revision"),new DamageMeshCodec.Encoded(tag.getByteArray("mesh")),poses));
        }catch(RuntimeException corrupt){PhyWorks.LOGGER.error("Skipped invalid saved Mesh damage entry",corrupt);}
        data.setDirty(false);return data;
    }
    public CompoundTag saveData(CompoundTag root) {
        root.putInt("version",2);var list=new ListTag();
        for(var entry:entries.values()) {
            var tag=new CompoundTag();tag.putLong("position",entry.position().asLong());tag.putUUID("instance",entry.instanceId());
            tag.putString("profile",entry.profile());tag.putString("fingerprint",entry.fingerprint());tag.putString("part",entry.part());
            tag.putLong("revision",entry.revision());tag.putByteArray("mesh",entry.encoded().bytes());list.add(tag);
            if(!entry.fragmentPoses().isEmpty()){
                var fragments=new ListTag();entry.fragmentPoses().forEach((id,pose)->{var f=writePose(pose);f.putInt("id",id);fragments.add(f);});tag.put("fragments",fragments);
            }
        }
        root.put("entries",list);return root;
    }
    private static CompoundTag writePose(BodyState state){
        var tag=new CompoundTag();putVector(tag,"p",state.position());putVector(tag,"v",state.velocity());putVector(tag,"a",state.angularVelocity());
        tag.putFloat("rx",state.rotation().x());tag.putFloat("ry",state.rotation().y());tag.putFloat("rz",state.rotation().z());tag.putFloat("rw",state.rotation().w());tag.putBoolean("sleep",state.sleeping());return tag;
    }
    private static BodyState readPose(CompoundTag tag){return new BodyState(readVector(tag,"p"),new Rotation(tag.getFloat("rx"),tag.getFloat("ry"),tag.getFloat("rz"),tag.getFloat("rw")),readVector(tag,"v"),tag.getBoolean("sleep"),readVector(tag,"a"));}
    private static void putVector(CompoundTag tag,String name,Vector3 vector){tag.putDouble(name+"x",vector.x());tag.putDouble(name+"y",vector.y());tag.putDouble(name+"z",vector.z());}
    private static Vector3 readVector(CompoundTag tag,String name){return new Vector3(tag.getDouble(name+"x"),tag.getDouble(name+"y"),tag.getDouble(name+"z"));}
    //? if forge {
    @Override public CompoundTag save(CompoundTag root){return saveData(root);}
    //?}
    //? if neoforge {
    /*@Override public CompoundTag save(CompoundTag root,net.minecraft.core.HolderLookup.Provider registries){return saveData(root);}*///?}
}
