package cn.minerealms.phyworks.network;

import cn.minerealms.phyworks.geometry.DamageMeshCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.level.ChunkPos;

import java.util.*;

/** Chunk-tracking snapshots with a shared send budget; snapshots retain compressed immutable bytes. */
public final class DamageReplication {
    public record Snapshot(BlockPos position,UUID identity,String profile,String fingerprint,String part,String mesh,String node,
                           String sourceMaterial,long revision,DamageMeshCodec.Encoded encoded) {
        public Snapshot {
            Objects.requireNonNull(position);Objects.requireNonNull(identity);Objects.requireNonNull(encoded);
            DamagePacket.validateMetadata(profile,fingerprint,part,mesh,node,sourceMaterial);
            if(revision<1||revision>4096)throw new IllegalArgumentException("Invalid damage revision");
            position=position.immutable();
        }
    }
    private record Key(long position,UUID identity,String part) { }
    private static final class Transfer {
        final Snapshot snapshot;final UUID id=UUID.randomUUID();int offset;
        Transfer(Snapshot snapshot){this.snapshot=snapshot;}
    }
    private static final class PlayerState {
        final Map<Key,Long> sent=new LinkedHashMap<>();
        final Map<Key,Transfer> pending=new LinkedHashMap<>();
        long refresh;
        long retryAt;
    }
    private static final class LevelState {
        final Map<Key,Snapshot> snapshots=new LinkedHashMap<>();
        final Map<UUID,PlayerState> players=new HashMap<>();
    }
    private static final Map<ServerLevel,LevelState> LEVELS=new IdentityHashMap<>();
    public static void publish(ServerLevel level,Snapshot snapshot){
        LevelState state=LEVELS.computeIfAbsent(level,k->new LevelState());Key key=key(snapshot);
        state.snapshots.put(key,snapshot);
        for(var player:state.players.values()){player.sent.remove(key);player.pending.remove(key);}
    }
    public static void remove(ServerLevel level,BlockPos position,UUID identity){
        var state=LEVELS.get(level);if(state==null)return;
        var keys=state.snapshots.keySet().stream().filter(k->k.position()==position.asLong()&&k.identity().equals(identity)).toList();
        for(var key:keys){
            var old=state.snapshots.remove(key);
            for(var player:level.players())if(PhysicsNetworking.supportsDamage(player))PhysicsNetworking.sendDamage(player,packet(level,old,UUID.randomUUID(),0,true));
            for(var player:state.players.values()){player.sent.remove(key);player.pending.remove(key);}
        }
    }
    public static void tick(ServerLevel level){
        var state=LEVELS.get(level);if(state==null)return;
        state.players.keySet().retainAll(level.players().stream().map(ServerPlayer::getUUID).toList());
        int budget=4;
        List<ServerPlayer> players=new ArrayList<>(level.players());
        if(!players.isEmpty())Collections.rotate(players,-(int)Math.floorMod(level.getGameTime(),players.size()));
        for(var player:players){
            if(!PhysicsNetworking.supportsDamage(player))continue;
            var tracking=state.players.computeIfAbsent(player.getUUID(),k->{var created=new PlayerState();created.retryAt=level.getGameTime()+1200;return created;});
            if(level.getGameTime()>=tracking.refresh){
                tracking.refresh=level.getGameTime()+20;
                Set<Key> visible=new HashSet<>();
                for(var entry:state.snapshots.entrySet())if(level.getChunkSource().chunkMap.getPlayers(new ChunkPos(entry.getValue().position()),false).contains(player)){
                    var key=entry.getKey();visible.add(key);var snapshot=entry.getValue();
                    if(!tracking.sent.containsKey(key)&&!tracking.pending.containsKey(key))tracking.pending.put(key,new Transfer(snapshot));
                }
                tracking.sent.keySet().retainAll(visible);tracking.pending.keySet().retainAll(visible);
            }
            // Retry only after a transfer burst has drained, so large objects do not starve following objects.
            if(tracking.pending.isEmpty()&&!tracking.sent.isEmpty()&&level.getGameTime()>=tracking.retryAt){
                tracking.sent.clear();tracking.retryAt=level.getGameTime()+1200;
            }
            var iterator=tracking.pending.entrySet().iterator();
            if(iterator.hasNext()&&budget>0){
                var entry=iterator.next();var transfer=entry.getValue();var snapshot=transfer.snapshot;
                PhysicsNetworking.sendDamage(player,packet(level,snapshot,transfer.id,transfer.offset,false));budget--;
                transfer.offset+=Math.min(DamagePacket.CHUNK_BYTES,snapshot.encoded().size()-transfer.offset);
                if(transfer.offset==snapshot.encoded().size()){tracking.sent.put(entry.getKey(),snapshot.revision());iterator.remove();}
            }
        }
    }
    private static DamagePacket packet(ServerLevel level,Snapshot s,UUID transfer,int offset,boolean clear){
        int size=clear?0:s.encoded().size();
        return new DamagePacket(level.dimension().location(),s.position(),s.identity(),s.profile(),s.fingerprint(),s.part(),s.mesh(),s.node(),s.sourceMaterial(),
                clear?0:s.revision(),transfer,offset,size,clear?new byte[0]:s.encoded().slice(offset,Math.min(DamagePacket.CHUNK_BYTES,size-offset)));
    }
    private static Key key(Snapshot s){return new Key(s.position().asLong(),s.identity(),s.part());}
    public static void unload(ServerLevel level){LEVELS.remove(level);}
    private DamageReplication(){ }
}
