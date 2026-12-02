package cn.minerealms.phyworks.backend.physx;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import physx.PxTopLevelFunctions;
import physx.common.*;
import physx.cooking.PxCookingParams;
import physx.physics.PxPhysics;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/** One owned SDK instance shared by PhyWorks scenes; never releases another mod's foundation. */
final class PhysXRuntime {
    private static final Logger LOG = LoggerFactory.getLogger("PhyWorks/PhysX");
    private static PhysXRuntime current;
    private static int users;
    private final NativeResources resources = new NativeResources();
    private final AtomicLong errors = new AtomicLong();
    final PxPhysics physics;
    final PxTolerancesScale tolerances;
    final PxCookingParams cookingParams;
    final PxDefaultCpuDispatcher dispatcher;

    static synchronized PhysXRuntime acquire() {
        if (current == null) current = new PhysXRuntime();
        users++;
        return current;
    }

    static synchronized void release(PhysXRuntime runtime) {
        if (runtime != current || users <= 0) throw new IllegalStateException("Invalid PhysX runtime lease");
        if (--users == 0) {
            try { current.resources.close(); }
            finally { current = null; }
            LOG.info("PhysX SDK released after last world closed");
        }
    }

    private PhysXRuntime() {
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        boolean supported = (arch.equals("amd64") || arch.equals("x86_64"))
                && (os.contains("win") || os.contains("linux") || os.contains("mac"));
        supported |= (arch.equals("aarch64") || arch.equals("arm64")) && os.contains("mac");
        if (!supported) throw new IllegalStateException("Unsupported PhysX platform: " + os + "/" + arch);
        try {
            int version = PxTopLevelFunctions.getPHYSICS_VERSION();
            if (version != 0x05020100) {
                throw new IllegalStateException("Expected PhysX 5.2.1; actual encoded version: " + Integer.toHexString(version));
            }
            PxDefaultAllocator allocator = resources.own(new PxDefaultAllocator(), PxDefaultAllocator::destroy);
            PxErrorCallbackImpl callback = resources.own(new PxErrorCallbackImpl() {
                @Override public void reportError(PxErrorCodeEnum code, String message, String file, int line) {
                    if (code == PxErrorCodeEnum.eDEBUG_INFO) LOG.debug("{} ({}:{})", message, file, line);
                    else if (code == PxErrorCodeEnum.eDEBUG_WARNING || code == PxErrorCodeEnum.ePERF_WARNING) {
                        LOG.warn("{}: {} ({}:{})", code, message, file, line);
                    } else {
                        errors.incrementAndGet();
                        LOG.error("{}: {} ({}:{})", code, message, file, line);
                    }
                }
            }, PxErrorCallbackImpl::destroy);
            PxFoundation foundation = resources.own(
                    PxTopLevelFunctions.CreateFoundation(version, allocator, callback), PxFoundation::release);
            tolerances = resources.own(new PxTolerancesScale(), PxTolerancesScale::destroy);
            physics = resources.own(PxTopLevelFunctions.CreatePhysics(version, foundation, tolerances), PxPhysics::release);
            cookingParams = resources.own(new PxCookingParams(tolerances), PxCookingParams::destroy);
            int threads = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
            dispatcher = resources.own(PxTopLevelFunctions.DefaultCpuDispatcherCreate(threads), PxDefaultCpuDispatcher::destroy);
            LOG.info("Loaded PhysX 5.2.1 / physx-jni 2.2.2; platform={}/{}, CPU workers={}", os, arch, threads);
        } catch (RuntimeException | LinkageError e) {
            try { resources.close(); } catch (RuntimeException cleanup) { e.addSuppressed(cleanup); }
            throw e;
        }
    }

    long errors() { return errors.get(); }
}
