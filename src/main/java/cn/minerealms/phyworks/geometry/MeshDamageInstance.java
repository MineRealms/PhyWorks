package cn.minerealms.phyworks.geometry;

import cn.minerealms.phyworks.api.Vector3;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/** One material region of one instance. Worker results become visible only after the owner commits them. */
public final class MeshDamageInstance implements AutoCloseable {
    public record Cut(Vector3 entry, Vector3 exit, double entryRadiusM, double exitRadiusM, int segments) {
        public Cut {
            Objects.requireNonNull(entry); Objects.requireNonNull(exit);
            double length = exit.subtract(entry).length();
            if (length < 1e-5 || length > 64 || !Double.isFinite(entryRadiusM) || !Double.isFinite(exitRadiusM)
                    || entryRadiusM <= 0 || entryRadiusM > 1 || exitRadiusM <= 0 || exitRadiusM > 1 || segments < 8 || segments > 64)
                throw new IllegalArgumentException("Invalid damage tunnel");
        }
    }

    public record Revision(String sourceFingerprint, long number, SurfaceMesh surface, SolidGeometry.Mesh topology,
                           DamageMeshCodec.Encoded encoded,double supportEnergyJ,SupportFracture.Fragment fragment) { }
    private record Prepared(SolidGeometry solid, FrozenGeometry query, Revision revision) implements AutoCloseable {
        @Override public void close() { try { query.close(); } finally { solid.close(); } }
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
        checkOwner(); checkOpen(); Objects.requireNonNull(executor);
        if(cut==null&&load==null)throw new IllegalArgumentException("An impact needs a cut or support load");
        if (committing || pending || ready != null || failure != null || expectedRevision != revision() || expectedRevision >= revisionLimit) return false;
        pending = true;
        try { executor.execute(() -> prepare(expectedRevision + 1, cut, load,null)); }
        catch (RejectedExecutionException rejected) { pending = false; return false; }
        catch (RuntimeException rejected) { pending = false; throw rejected; }
        return true;
    }

    public synchronized boolean restore(long number, DamageMeshCodec.Encoded encoded, Executor executor) {
        checkOwner(); checkOpen(); Objects.requireNonNull(encoded); Objects.requireNonNull(executor);
        if (number < 1 || number > 4096) throw new IllegalArgumentException("Invalid saved damage revision");
        if (committing || pending || ready != null || failure != null || current != null) return false;
        pending = true;
        try { executor.execute(() -> prepare(number, null,null, encoded)); }
        catch (RejectedExecutionException rejected) { pending = false; return false; }
        catch (RuntimeException rejected) { pending = false; throw rejected; }
        return true;
    }

    private void prepare(long nextRevision, Cut cut,SupportFracture.Load load, DamageMeshCodec.Encoded restored) {
        SolidGeometry candidate = null; FrozenGeometry nextQuery = null; Prepared prepared = null; Throwable error = null;
        try {
            SolidGeometry.Mesh topology; SurfaceMesh surface;double energy=current==null?0:current.supportEnergyJ();
            SupportFracture.Fragment fragment=current==null?null:current.fragment();
            if (restored != null) {
                var decoded = DamageMeshCodec.decode(restored); topology = decoded.topology(); surface = decoded.surface();
                energy=decoded.supportEnergyJ();fragment=decoded.fragment();
                candidate = SolidGeometry.mesh(topology.vertices(), topology.triangles());
                if (Math.abs(candidate.volumeM3() - topology.volumeM3()) > Math.max(1e-8, topology.volumeM3() * 1e-5))
                    throw new IllegalArgumentException("Saved damage solid volume does not match its topology");
            } else {
                if (projector == null) projector = new SurfaceProjector(original);
                candidate = solid == null ? SolidGeometry.mesh(original.vertices(), original.triangles()) : solid.copy();
                if(cut!=null)candidate.cutTunnel(cut.entry(), cut.exit(), cut.entryRadiusM(), cut.exitRadiusM(), cut.segments());
                if(load!=null&&fragment==null&&load.bond().includes(load.contact())){
                    energy=Math.min(1e12,energy+load.depositedJ());
                    var split=SupportFracture.tryBreak(candidate,projector,load,energy);
                    if(split!=null){candidate.close();candidate=split.anchored();fragment=split.fragment();}
                }
                topology = candidate.snapshot(); surface = projector.transfer(topology);
            }
            nextQuery = FrozenGeometry.mesh(topology.vertices(), topology.triangles());
            var encoded = restored == null ? DamageMeshCodec.encode(topology, surface,energy,fragment) : restored;
            prepared = new Prepared(candidate, nextQuery, new Revision(fingerprint, nextRevision, surface, topology, encoded,energy,fragment));
            candidate = null; nextQuery = null;
        } catch (Throwable thrown) { error = thrown; }
        finally {
            if (nextQuery != null) nextQuery.close();
            if (candidate != null) candidate.close();
        }
        synchronized (this) {
            pending = false;
            if (closed) {
                if (prepared != null) prepared.close();
                dispose();
            } else { ready = prepared; failure = error; }
        }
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
        return query == null ? Double.NaN : query.exit(from, direction, limit);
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
