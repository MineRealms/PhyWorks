package cn.minerealms.phyworks.network;

import cn.minerealms.phyworks.geometry.DamageMeshCodec;
import java.util.*;

/** Bounded, ordered fragment assembly. Receiving an older revision never replaces a newer in-flight result. */
public final class DamageAssembler {
    private record Key(Object dimension,long position,UUID identity,String part) { }
    public record Complete(DamagePacket header,DamageMeshCodec.Encoded encoded) { }
    private static final long TIMEOUT=15_000_000_000L;
    private static final long MAX_BYTES=32L*1024*1024;
    private static final class Pending {
        final DamagePacket header;final byte[] bytes;long lastProgress;int received;
        Pending(DamagePacket packet,long now){header=packet;bytes=new byte[packet.totalBytes()];lastProgress=now;}
    }
    private final Map<Key,Pending> pending=new LinkedHashMap<>();
    private long bytes;
    public Complete accept(DamagePacket packet,long now){
        expire(now);Key key=key(packet);Pending current=pending.get(key);
        if(packet.revision()==0){remove(key);return new Complete(packet,null);}
        if(current!=null && current.header.revision()>packet.revision())return null;
        if(current==null || !current.header.transferId().equals(packet.transferId())){
            if(packet.offset()!=0)return null;
            remove(key);
            if(pending.size()>=8 || bytes+packet.totalBytes()>MAX_BYTES)return null;
            current=new Pending(packet,now);pending.put(key,current);bytes+=current.bytes.length;
        }
        if(!sameSource(current.header,packet) || current.bytes.length!=packet.totalBytes()){
            remove(key);throw new IllegalArgumentException("Damage transfer metadata changed during assembly");
        }
        if(packet.offset()!=current.received)return null;
        packet.copyInto(current.bytes);current.received+=packet.chunkSize();current.lastProgress=now;
        if(current.received!=current.bytes.length)return null;
        remove(key);return new Complete(packet,new DamageMeshCodec.Encoded(current.bytes));
    }
    public void expire(long now){
        var iterator=pending.values().iterator();while(iterator.hasNext()) {var current=iterator.next();if(now-current.lastProgress>TIMEOUT){bytes-=current.bytes.length;iterator.remove();}}
    }
    private static boolean sameSource(DamagePacket a,DamagePacket b){return a.revision()==b.revision() && a.profile().equals(b.profile())
            && a.fingerprint().equals(b.fingerprint()) && a.mesh().equals(b.mesh()) && a.node().equals(b.node()) && a.sourceMaterial().equals(b.sourceMaterial());}
    private void remove(Key key){var old=pending.remove(key);if(old!=null)bytes-=old.bytes.length;}
    private static Key key(DamagePacket p){return new Key(p.dimension(),p.position().asLong(),p.instanceId(),p.part());}
    public void clear(){pending.clear();bytes=0;}
    public long byteSize(){return bytes;}
}
