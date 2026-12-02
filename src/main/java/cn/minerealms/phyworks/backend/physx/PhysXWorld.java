package cn.minerealms.phyworks.backend.physx;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.core.FixedStepper;
import physx.PxTopLevelFunctions;
import physx.common.*;
import physx.extensions.PxRigidBodyExt;
import physx.geometry.PxBoxGeometry;
import physx.physics.*;

import java.util.*;

final class PhysXWorld implements PhysicsWorld {
    private record ShapeOwner(BodyHandle body, String part, String material) { }
    private record Body(PxRigidActor actor, BodyType type, List<Long> shapes) { }
    private final Thread owner = Thread.currentThread();
    private final UUID id = UUID.randomUUID();
    private final WorldSettings settings;
    private final FixedStepper stepper;
    private final NativeResources resources = new NativeResources();
    private final Map<Long, Body> bodies = new LinkedHashMap<>();
    private final Map<Long, ShapeOwner> shapes = new HashMap<>();
    private final Map<SurfaceMaterial, PxMaterial> materials = new HashMap<>();
    private final PhysXRuntime runtime;
    private final PxScene scene;
    private final PxVec3 vector;
    private final PxVec3 direction;
    private final PxQuat quaternion;
    private final PxTransform pose;
    private final PxTransform localPose;
    private final PxRaycastBuffer10 rayResult;
    private final PxShapeFlags shapeFlags;
    private final PxFilterData filterData;
    private final PxHitFlags hitFlags;
    private final PxQueryFilterData queryData;
    private final long initialErrors;
    private long nextBody;
    private long lastAdvanceNanos;
    private boolean closed;

    PhysXWorld(WorldSettings settings) {
        this.settings = Objects.requireNonNull(settings);
        stepper = new FixedStepper(settings.fixedStepSeconds(), settings.maxSubsteps());
        runtime = PhysXRuntime.acquire();
        resources.onClose(() -> PhysXRuntime.release(runtime));
        initialErrors = runtime.errors();
        try {
            vector = resources.own(new PxVec3(), PxVec3::destroy);
            direction = resources.own(new PxVec3(), PxVec3::destroy);
            quaternion = resources.own(new PxQuat(PxIDENTITYEnum.PxIdentity), PxQuat::destroy);
            pose = resources.own(new PxTransform(PxIDENTITYEnum.PxIdentity), PxTransform::destroy);
            localPose = resources.own(new PxTransform(PxIDENTITYEnum.PxIdentity), PxTransform::destroy);
            rayResult = resources.own(new PxRaycastBuffer10(), PxRaycastBuffer10::destroy);
            shapeFlags = resources.own(new PxShapeFlags((byte) (PxShapeFlagEnum.eSIMULATION_SHAPE.value
                    | PxShapeFlagEnum.eSCENE_QUERY_SHAPE.value)), PxShapeFlags::destroy);
            filterData = resources.own(new PxFilterData(1, 1, 0, 0), PxFilterData::destroy);
            hitFlags = resources.own(new PxHitFlags((short) PxHitFlagEnum.eDEFAULT.value), PxHitFlags::destroy);
            PxQueryFlags queryFlags = new PxQueryFlags((short) (PxQueryFlagEnum.eSTATIC.value | PxQueryFlagEnum.eDYNAMIC.value));
            try { queryData = resources.own(new PxQueryFilterData(queryFlags), PxQueryFilterData::destroy); }
            finally { queryFlags.destroy(); }
            PxSceneDesc descriptor = new PxSceneDesc(runtime.tolerances);
            try {
                write(vector, settings.gravity());
                descriptor.setGravity(vector);
                descriptor.setCpuDispatcher(runtime.dispatcher);
                descriptor.setFilterShader(PxTopLevelFunctions.DefaultFilterShader());
                descriptor.setSolverType(PxSolverTypeEnum.eTGS);
                scene = resources.own(runtime.physics.createScene(descriptor), PxScene::release);
            } finally { descriptor.destroy(); }
        } catch (RuntimeException | LinkageError e) {
            try { resources.close(); } catch (RuntimeException cleanup) { e.addSuppressed(cleanup); }
            throw e;
        }
    }

    @Override public BodyHandle addBody(BodyDefinition definition) {
        check();
        Objects.requireNonNull(definition);
        if (bodies.size() >= settings.maxBodies() || shapes.size() + definition.colliders().size() > settings.maxShapes()) {
            throw new IllegalStateException("Physics world body/shape budget exceeded");
        }
        setPose(definition.position(), definition.rotation());
        PxMaterial material = material(definition.material());
        PxRigidActor actor = definition.type() == BodyType.STATIC
                ? runtime.physics.createRigidStatic(pose) : runtime.physics.createRigidDynamic(pose);
        if (actor == null || actor.getAddress() == 0) throw new IllegalStateException("Cannot create PhysX actor");
        BodyHandle handle = new BodyHandle(id, ++nextBody);
        List<Long> attached = new ArrayList<>();
        boolean inScene = false;
        try {
            for (BoxCollider collider : definition.colliders()) {
                PxBoxGeometry geometry = new PxBoxGeometry((float) collider.halfExtents().x(),
                        (float) collider.halfExtents().y(), (float) collider.halfExtents().z());
                try {
                    PxShape shape = runtime.physics.createShape(geometry, material, true, shapeFlags);
                    if (shape == null || shape.getAddress() == 0) throw new IllegalStateException("Cannot create PhysX shape");
                    try {
                        write(vector, collider.offset());
                        localPose.setP(vector);
                        shape.setLocalPose(localPose);
                        shape.setSimulationFilterData(filterData);
                        shape.setContactOffset((float) Math.min(0.02, Math.min(collider.halfExtents().x(),
                                Math.min(collider.halfExtents().y(), collider.halfExtents().z())) * 0.2));
                        if (!actor.attachShape(shape)) throw new IllegalStateException("Cannot attach PhysX shape");
                        attached.add(shape.getAddress());
                        shapes.put(shape.getAddress(), new ShapeOwner(handle, collider.part(), definition.material().id()));
                    } finally { shape.release(); }
                } finally { geometry.destroy(); }
            }
            if (actor instanceof PxRigidDynamic dynamic) {
                if (!PxRigidBodyExt.setMassAndUpdateInertia(dynamic, definition.massKg())) {
                    throw new IllegalStateException("Cannot compute body inertia");
                }
                dynamic.setLinearDamping(0.05f);
                dynamic.setAngularDamping(0.1f);
                if (definition.type() == BodyType.KINEMATIC) dynamic.setRigidBodyFlag(PxRigidBodyFlagEnum.eKINEMATIC, true);
                else dynamic.setRigidBodyFlag(PxRigidBodyFlagEnum.eENABLE_SPECULATIVE_CCD, true);
            }
            if (!scene.addActor(actor)) throw new IllegalStateException("Cannot add actor to scene");
            inScene = true;
            bodies.put(handle.sequence(), new Body(actor, definition.type(), List.copyOf(attached)));
            return handle;
        } catch (RuntimeException | LinkageError e) {
            attached.forEach(shapes::remove);
            if (inScene) scene.removeActor(actor);
            actor.release();
            throw e;
        }
    }

    private PxMaterial material(SurfaceMaterial definition) {
        PxMaterial result = materials.get(definition);
        if (result == null) {
            if (materials.size() >= 128) throw new IllegalStateException("Contact material budget exceeded");
            result = runtime.physics.createMaterial(definition.staticFriction(), definition.dynamicFriction(), definition.restitution());
            if (result == null || result.getAddress() == 0) throw new IllegalStateException("Cannot create material");
            materials.put(definition, result);
        }
        return result;
    }

    @Override public void removeBody(BodyHandle handle) {
        Body body = body(handle);
        scene.removeActor(body.actor());
        body.actor().release();
        body.shapes().forEach(shapes::remove);
        bodies.remove(handle.sequence());
    }

    @Override public BodyState state(BodyHandle handle) {
        Body body = body(handle);
        PxTransform transform = body.actor().getGlobalPose();
        PxQuat q = transform.getQ();
        Vector3 velocity = Vector3.ZERO;
        boolean sleeping = true;
        if (body.actor() instanceof PxRigidDynamic dynamic) {
            velocity = read(dynamic.getLinearVelocity());
            sleeping = dynamic.isSleeping();
        }
        return new BodyState(read(transform.getP()).add(settings.origin()),
                new Rotation(q.getX(), q.getY(), q.getZ(), q.getW()), velocity, sleeping);
    }

    @Override public void impulse(BodyHandle handle, Vector3 impulse) {
        Body body = body(handle);
        if (body.type() != BodyType.DYNAMIC) throw new IllegalArgumentException("Impulses require a dynamic body");
        if (impulse.length() > 10_000_000) throw new IllegalArgumentException("Impulse exceeds supported limit");
        write(vector, impulse);
        ((PxRigidDynamic) body.actor()).addForce(vector, PxForceModeEnum.eIMPULSE, true);
    }

    @Override public void kinematicTarget(BodyHandle handle, Vector3 position, Rotation rotation) {
        Body body = body(handle);
        if (body.type() != BodyType.KINEMATIC) throw new IllegalArgumentException("Target requires a kinematic body");
        setPose(position, rotation);
        ((PxRigidDynamic) body.actor()).setKinematicTarget(pose);
    }

    @Override public Optional<RayHit> raycast(Vector3 start, Vector3 end) {
        check();
        Vector3 delta = end.subtract(start);
        double distance = delta.length();
        if (distance == 0) return Optional.empty();
        if (distance > 16384) throw new IllegalArgumentException("Ray exceeds supported length");
        write(vector, local(start));
        local(end);
        write(direction, delta.scale(1 / distance));
        rayResult.setHasBlock(false);
        if (!scene.raycast(vector, direction, (float) distance, rayResult, hitFlags, queryData)
                || rayResult.getNbAnyHits() == 0) return Optional.empty();
        PxRaycastHit hit = rayResult.getAnyHit(0);
        for (int i = 1; i < rayResult.getNbAnyHits(); i++) {
            PxRaycastHit candidate = rayResult.getAnyHit(i);
            if (candidate.getDistance() < hit.getDistance()) hit = candidate;
        }
        ShapeOwner hitOwner = shapes.get(hit.getShape().getAddress());
        if (hitOwner == null) throw new IllegalStateException("Ray hit an unregistered shape");
        return Optional.of(new RayHit(hitOwner.body(), hitOwner.part(), hitOwner.material(),
                read(hit.getPosition()).add(settings.origin()), read(hit.getNormal()), hit.getDistance()));
    }

    @Override public int advance(double elapsedSeconds) {
        check();
        long start = System.nanoTime();
        try {
            return stepper.advance(elapsedSeconds, () -> {
                if (!bodies.isEmpty()) {
                    if (!scene.simulate((float) settings.fixedStepSeconds()) || !scene.fetchResults(true)) {
                        throw new IllegalStateException("PhysX simulation failed");
                    }
                }
            });
        } finally { lastAdvanceNanos = System.nanoTime() - start; }
    }

    @Override public WorldStats stats() {
        check();
        int dynamic = 0;
        for (Body body : bodies.values()) if (body.type() == BodyType.DYNAMIC) dynamic++;
        return new WorldStats(bodies.size(), dynamic, shapes.size(), stepper.steps(),
                stepper.droppedSeconds(), lastAdvanceNanos, runtime.errors() - initialErrors);
    }

    private Body body(BodyHandle handle) {
        check();
        if (handle == null || !id.equals(handle.world())) throw new IllegalArgumentException("Body belongs to a different world");
        Body body = bodies.get(handle.sequence());
        if (body == null) throw new IllegalArgumentException("Body handle is no longer valid");
        return body;
    }

    private Vector3 local(Vector3 position) {
        Vector3 result = position.subtract(settings.origin());
        if (Math.max(Math.abs(result.x()), Math.max(Math.abs(result.y()), Math.abs(result.z()))) > 8192) {
            throw new IllegalArgumentException("Position exceeds 8192m local scene range; choose a closer world origin");
        }
        return result;
    }

    private void setPose(Vector3 position, Rotation rotation) {
        write(vector, local(position));
        pose.setP(vector);
        quaternion.setX(rotation.x()); quaternion.setY(rotation.y());
        quaternion.setZ(rotation.z()); quaternion.setW(rotation.w());
        pose.setQ(quaternion);
    }

    private static Vector3 read(PxVec3 value) { return new Vector3(value.getX(), value.getY(), value.getZ()); }
    private static void write(PxVec3 target, Vector3 value) {
        target.setX((float) value.x()); target.setY((float) value.y()); target.setZ((float) value.z());
    }

    private void checkThread() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Physics world accessed off its owner thread");
    }
    private void check() {
        checkThread();
        if (closed) throw new IllegalStateException("Physics world is closed");
    }

    @Override public void close() {
        checkThread();
        if (closed) return;
        closed = true;
        try {
            for (Body body : bodies.values()) {
                scene.removeActor(body.actor());
                body.actor().release();
            }
            bodies.clear();
            shapes.clear();
            materials.values().forEach(PxMaterial::release);
            materials.clear();
        } finally { resources.close(); }
    }
}
