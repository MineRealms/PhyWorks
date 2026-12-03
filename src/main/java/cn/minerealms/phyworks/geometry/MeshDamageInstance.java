package cn.minerealms.phyworks.geometry;

import cn.minerealms.phyworks.api.Vector3;

import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/** One material region of one instance. Worker results become visible only after the owner commits them. */
public final class MeshDamageInstance implements AutoCloseable {
    public record Cut(Vector3 entry, Vector3 exit, double entryRadiusM, double exitRadiusM, int segments,double spallDepthM,double rimHeightM,boolean rimAtExit) {
        public Cut(Vector3 entry,Vector3 exit,double entryRadiusM,double exitRadiusM,int segments){this(entry,exit,entryRadiusM,exitRadiusM,segments,0,0,false);}
        public Cut(Vector3 entry,Vector3 exit,double entryRadiusM,double exitRadiusM,int segments,double spallDepthM){this(entry,exit,entryRadiusM,exitRadiusM,segments,spallDepthM,0,false);}
        public Cut {
            Objects.requireNonNull(entry); Objects.requireNonNull(exit);
            double length = exit.subtract(entry).length();
            if (length < 1e-5 || length > 64 || !Double.isFinite(entryRadiusM) || !Double.isFinite(exitRadiusM)
                    || entryRadiusM <= 0 || entryRadiusM > 1 || exitRadiusM <= 0 || exitRadiusM > 1 || segments < 8 || segments > 64
                    ||!Double.isFinite(spallDepthM)||spallDepthM<0||spallDepthM>length||!Double.isFinite(rimHeightM)||rimHeightM<0||rimHeightM>.05)
                throw new IllegalArgumentException("Invalid damage tunnel");
        }
    }

    public record Revision(String sourceFingerprint, long number, SurfaceMesh surface, SolidGeometry.Mesh topology,
                           DamageMeshCodec.Encoded encoded,double supportEnergyJ,List<SupportFracture.Fragment> fragments,double removedVolumeM3) {
        public Revision {fragments=List.copyOf(fragments);}
        public Revision(String sourceFingerprint,long number,SurfaceMesh surface,SolidGeometry.Mesh topology,
                        DamageMeshCodec.Encoded encoded,double supportEnergyJ,List<SupportFracture.Fragment> fragments){
            this(sourceFingerprint,number,surface,topology,encoded,supportEnergyJ,fragments,0);
        }
        public Revision(String sourceFingerprint,long number,SurfaceMesh surface,SolidGeometry.Mesh topology,
                        DamageMeshCodec.Encoded encoded,double supportEnergyJ,SupportFracture.Fragment fragment){
            this(sourceFingerprint,number,surface,topology,encoded,supportEnergyJ,fragment==null?List.of():List.of(fragment));
        }
        public SupportFracture.Fragment fragment(){return fragments.isEmpty()?null:fragments.get(0);}
    }
    private record Prepared(SolidGeometry solid, FrozenGeometry query, Revision revision) implements AutoCloseable {
        @Override public void close() { try { if(query!=null)query.close(); } finally { if(solid!=null)solid.close(); } }
    }

    private final Thread owner = Thread.currentThread();
    private final String fingerprint;
    private final SurfaceMesh original;
    private final int revisionLimit;
    private SurfaceProjector projector;
    private SolidGeometry solid;
    private FrozenGeometry query;
    private Revision current;
    private Prepared ready;
    private Throwable failure;
    private boolean pending, closed, committing;

    /** Creating an instance performs no native cooking or topology work. */
    public MeshDamageInstance(String sourceFingerprint, SurfaceMesh original, int revisionLimit) {
        if (sourceFingerprint == null || sourceFingerprint.isEmpty() || sourceFingerprint.length() > 256
                || revisionLimit < 1 || revisionLimit > 4096) throw new IllegalArgumentException("Invalid damage source or revision budget");
        fingerprint = sourceFingerprint; this.original = Objects.requireNonNull(original); this.revisionLimit = revisionLimit;
    }

    /** False means busy, stale revision, or exhausted budget. A bounded executor can also reject admission. */
    public synchronized boolean request(long expectedRevision, Cut cut, Executor executor) {
        return request(expectedRevision,Objects.requireNonNull(cut),null,executor);
    }
    public synchronized boolean request(long expectedRevision,Cut cut,SupportFracture.Load load,Executor executor){
        return request(expectedRevision,cut,load,null,0,executor);
    }
    public synchronized boolean request(long expectedRevision,Cut cut,SupportFracture.Load load,FractureLoad fractureLoad,int fragmentId,Executor executor){
        checkOwner(); checkOpen(); Objects.requireNonNull(executor);
        if(cut==null&&load==null&&fractureLoad==null)throw new IllegalArgumentException("An impact needs a cut or load");
        if(fragmentId<0)throw new IllegalArgumentException("Invalid fragment target");
        if (committing || pending || ready != null || failure != null || expectedRevision != revision() || expectedRevision >= revisionLimit) return false;
        if(fragmentId>0&&(current==null||current.fragments().stream().noneMatch(p->p.id()==fragmentId)))return false;
        if(fragmentId==0&&current!=null&&current.surface().isEmpty())return false;
        pending = true;
        try { executor.execute(() -> prepare(expectedRevision + 1,cut,load,fractureLoad,fragmentId,null)); }
        catch (RejectedExecutionException rejected) { pending = false; return false; }
        catch (RuntimeException rejected) { pending = false; throw rejected; }
        return true;
    }

    public synchronized boolean restore(long number, DamageMeshCodec.Encoded encoded, Executor executor) {
        checkOwner(); checkOpen(); Objects.requireNonNull(encoded); Objects.requireNonNull(executor);
        if (number < 1 || number > 4096) throw new IllegalArgumentException("Invalid saved damage revision");
        if (committing || pending || ready != null || failure != null || current != null) return false;
        pending = true;
        try { executor.execute(() -> prepare(number,null,null,null,0,encoded)); }
        catch (RejectedExecutionException rejected) { pending = false; return false; }
        catch (RuntimeException rejected) { pending = false; throw rejected; }
        return true;
    }

    private void prepare(long nextRevision,Cut cut,SupportFracture.Load load,FractureLoad fractureLoad,int fragmentId,DamageMeshCodec.Encoded restored) {
        SolidGeometry candidate=null,working=null;FrozenGeometry nextQuery=null;Prepared prepared=null;Throwable error=null;
        try {
            SolidGeometry.Mesh topology;SurfaceMesh surface;double energy=current==null?0:current.supportEnergyJ(),removedVolume=0;
            List<SupportFracture.Fragment> fragments=new ArrayList<>(current==null?List.of():current.fragments());
            if (restored != null) {
                var decoded = DamageMeshCodec.decode(restored); topology = decoded.topology(); surface = decoded.surface();
                energy=decoded.supportEnergyJ();fragments=new ArrayList<>(decoded.fragments());
                candidate=restoreSolid(topology);
                for(var fragment:fragments)try(var checked=restoreSolid(fragment.topology())){}
            } else {
                if (projector == null) projector = new SurfaceProjector(original);
                SupportFracture.Fragment target=fragmentId==0?null:fragments.stream().filter(f->f.id()==fragmentId).findFirst().orElseThrow();
                if(fragmentId==0)working=solid==null?SolidGeometry.mesh(original.vertices(),original.triangles()):solid.copy();
                else{working=restoreSolid(target.topology());candidate=solid==null?null:solid.copy();}
                double beforeCut=working.volumeM3();
                if(cut!=null)try{
                    if(cut.spallDepthM()>0){
                        working.cutTunnel(cut.entry(),cut.exit(),cut.entryRadiusM(),cut.entryRadiusM(),cut.segments());
                        Vector3 direction=cut.exit().subtract(cut.entry());direction=direction.scale(1/direction.length());
                        working.cutTunnel(cut.exit().subtract(direction.scale(cut.spallDepthM())),cut.exit(),cut.entryRadiusM(),cut.exitRadiusM(),cut.segments());
                    }else working.cutTunnel(cut.entry(),cut.exit(),cut.entryRadiusM(),cut.exitRadiusM(),cut.segments());
                }
                catch(RuntimeException exhausted){/* A cutter consuming the complete solid preserves its previous geometry. */}
                if(cut!=null&&cut.rimHeightM()>0){
                    double removed=Math.max(0,beforeCut-working.volumeM3());
                    if(removed>0){
                        Vector3 axis=cut.exit().subtract(cut.entry());axis=axis.scale(1/axis.length());
                        // At most a small part of removed material is displaced into a lip.
                        working.raiseRim(cut.rimAtExit()?cut.exit():cut.entry(),cut.rimAtExit()?axis:axis.scale(-1),
                                cut.rimAtExit()?cut.exitRadiusM():cut.entryRadiusM(),cut.rimHeightM(),removed*.1,cut.segments());
                    }
                }
                removedVolume=Math.max(0,beforeCut-working.volumeM3());
                if(fractureLoad!=null){
                    // Geometry retains local weakening. Unspent impact work is not a global fatigue bank.
                    double available=fractureLoad.depositedJ();
                    int nextId=fragments.stream().mapToInt(SupportFracture.Fragment::id).max().orElse(0)+1;
                    int capacity=DamageMeshCodec.MAX_FRAGMENTS-fragments.size()+(target==null?0:1);
                    if(capacity>0&&(target==null||target.generation()<fractureLoad.settings().maxGeneration())){
                        var split=FractureEngine.fracture(working,projector,fractureLoad,available,fragmentId,
                                target==null?1:target.generation()+1,nextId,capacity);
                        if(split.changed()){
                            working.close();working=split.anchored();
                            if(target!=null)fragments.remove(target);
                            fragments.addAll(split.fragments());
                            if(fragmentId==0)energy=0;
                        }else if(fragmentId==0)energy=0;
                    }else if(fragmentId==0)energy=0;
                }else if(load!=null&&fragmentId==0&&fragments.isEmpty()&&load.bond().includes(load.contact())){
                    energy=Math.min(1e12,energy+load.depositedJ());
                    SupportFracture.Split split=null;
                    try{split=SupportFracture.tryBreak(working,projector,load,energy);}catch(RuntimeException nonIntersecting){/* Another hit may remove the remaining support. */}
                    if(split!=null){working.close();working=split.anchored();fragments.add(split.fragment());}
                }
                if(fragmentId==0){candidate=working;working=null;topology=candidate==null?emptyTopology():candidate.snapshot();surface=projector.transfer(topology);}
                else{
                    topology=current.topology();surface=current.surface();
                    if(working!=null){
                        var changed=working.snapshot();fragments.remove(target);
                        fragments.add(new SupportFracture.Fragment(target.id(),target.parentId(),target.generation(),changed,projector.transfer(changed),
                                SupportFracture.center(changed),target.contact(),Vector3.ZERO));
                    }
                }
            }
            nextQuery=surface.isEmpty()?null:FrozenGeometry.mesh(topology.vertices(),topology.triangles());
            var encoded=restored==null?DamageMeshCodec.encodeFragments(topology,surface,energy,fragments):restored;
            prepared=new Prepared(candidate,nextQuery,new Revision(fingerprint,nextRevision,surface,topology,encoded,energy,fragments,removedVolume));
            candidate = null; nextQuery = null;
        } catch (Throwable thrown) { error = thrown; }
        finally {
            if (nextQuery != null) nextQuery.close();
            if (candidate != null) candidate.close();
            if(working!=null)working.close();
        }
        synchronized (this) {
            pending = false;
            if (closed) {
                if (prepared != null) prepared.close();
                dispose();
            } else { ready = prepared; failure = error; }
        }
    }

    private static SolidGeometry.Mesh emptyTopology(){return new SolidGeometry.Mesh(new float[0],new int[0],0);}
    private static SolidGeometry restoreSolid(SolidGeometry.Mesh mesh){
        if(mesh.vertexCount()==0&&mesh.triangleCount()==0&&mesh.volumeM3()==0)return null;
        SolidGeometry restored=SolidGeometry.mesh(mesh.vertices(),mesh.triangles());
        if(Math.abs(restored.volumeM3()-mesh.volumeM3())>Math.max(1e-8,mesh.volumeM3()*1e-5)){
            restored.close();throw new IllegalArgumentException("Saved damage solid volume does not match its topology");
        }
        return restored;
    }

    /** Callback installs collision/render replication data on the owner thread; throw to keep the previous revision. */
    public synchronized boolean commitReady(Consumer<Revision> install) {
        checkOwner(); checkOpen(); Objects.requireNonNull(install);
        if (committing) throw new IllegalStateException("Damage installation cannot reenter commit");
        if (failure != null) {
            Throwable error = failure; failure = null;
            throw new IllegalStateException("Mesh damage job failed; previous revision preserved", error);
        }
        if (ready == null) return false;
        Prepared next = ready; ready = null;
        committing = true;
        try { install.accept(next.revision()); }
        catch (RuntimeException | Error rejected) { next.close(); throw rejected; }
        finally { committing = false; }
        if (solid != null) solid.close();
        if (query != null) query.close();
        solid = next.solid(); query = next.query(); current = next.revision();
        return true;
    }

    /** Returns NaN before first committed damage. The caller then uses its shared frozen source query. */
    public synchronized double exit(Vector3 from, Vector3 direction, double limit) {
        checkOwner(); checkOpen();
        return query==null?(current==null?Double.NaN:Double.POSITIVE_INFINITY):query.exit(from,direction,limit);
    }

    public synchronized Revision snapshot() { checkOwner(); checkOpen(); return current; }
    public synchronized long revision() { checkOwner(); return current == null ? 0 : current.number(); }
    public synchronized boolean busy() { checkOwner(); return committing || pending || ready != null || failure != null; }
    private void checkOwner() { if (Thread.currentThread() != owner) throw new IllegalStateException("Damage instance accessed off its owner thread"); }
    private void checkOpen() { if (closed) throw new IllegalStateException("Damage instance is closed"); }

    /** In-flight work owns its resources until completion. Unloading never waits for a Boolean operation. */
    @Override public synchronized void close() {
        checkOwner();
        if (committing) throw new IllegalStateException("Cannot unload during a damage installation callback");
        if (closed) return;
        closed = true;
        if (ready != null) { ready.close(); ready = null; }
        if (!pending) dispose();
    }

    private void dispose() {
        if (solid != null) { solid.close(); solid = null; }
        if (query != null) { query.close(); query = null; }
        if (projector != null) { projector.close(); projector = null; }
        current = null; failure = null;
    }
}
