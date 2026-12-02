package cn.minerealms.phyworks.backend.physx;

import physx.NativeObject;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Consumer;

final class NativeResources implements AutoCloseable {
    private final Deque<Runnable> cleanup = new ArrayDeque<>();

    <T extends NativeObject> T own(T object, Consumer<T> destroy) {
        if (object == null || object.getAddress() == 0) throw new IllegalStateException("PhysX returned a null object");
        cleanup.push(() -> destroy.accept(object));
        return object;
    }

    void onClose(Runnable action) { cleanup.push(action); }

    @Override public void close() {
        RuntimeException failure = null;
        while (!cleanup.isEmpty()) {
            try { cleanup.pop().run(); }
            catch (RuntimeException e) {
                if (failure == null) failure = e;
                else failure.addSuppressed(e);
            }
        }
        if (failure != null) throw failure;
    }
}
