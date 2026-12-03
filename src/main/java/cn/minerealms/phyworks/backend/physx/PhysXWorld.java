package cn.minerealms.phyworks.backend.physx;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.core.FixedStepper;
import cn.minerealms.phyworks.core.ImpulseBudget;
import cn.minerealms.phyworks.geometry.FrozenGeometry;
import physx.PxTopLevelFunctions;
import physx.common.*;
import physx.cooking.PxTriangleMeshDesc;
import physx.cooking.PxConvexMeshDesc;
import physx.cooking.PxConvexFlags;
import physx.cooking.PxConvexFlagEnum;
import physx.extensions.PxRigidBodyExt;
import physx.geometry.PxBoxGeometry;
import physx.geometry.PxMeshGeometryFlags;
import physx.geometry.PxMeshGeometryFlagEnum;
import physx.geometry.PxTriangleMesh;
import physx.geometry.PxTriangleMeshGeometry;
import physx.geometry.PxConvexMesh;
import physx.geometry.PxConvexMeshGeometry;
import physx.physics.*;
import physx.support.Vector_PxU32;
import physx.support.Vector_PxVec3;
import physx.support.Vector_PxContactPairPoint;

import java.util.*;

final class PhysXWorld implements PhysicsWorld {
    private record ShapeOwner(BodyHandle body, String part, PhysicsMaterial material) { }
    private record Body(PxRigidActor actor, BodyType type, List<Long> shapes, BodyDefinition definition,
                        double[] centerOfMass, double[] motion) { }
    private static final int CONTACTS_PER_PAIR = 64;
    private static final int CONTACT_PAIRS_PER_ADVANCE = 512;
    private static final int CONTACT_REPORT_BYTES = 1024*1024;
    private static final int CONTACT_FLAGS = PxPairFlagEnum.eNOTIFY_TOUCH_FOUND.value
            | PxPairFlagEnum.eNOTIFY_TOUCH_PERSISTS.value | PxPairFlagEnum.eNOTIFY_CONTACT_POINTS.value;
    private final Thread owner = Thread.currentThread();
    private final UUID id = UUID.randomUUID();
    private final WorldSettings settings;
    private final FixedStepper stepper;
    private double fixedStepSeconds;
    private PerformanceMode performance;
    private final NativeResources resources = new NativeResources();
    private final Map<Long, Body> bodies = new LinkedHashMap<>();
    private final Map<Long, ShapeOwner> shapes = new HashMap<>();
    private final Map<SurfaceMaterial, PxMaterial> materials = new HashMap<>();
    private final Map<TriangleMeshCollider, PxTriangleMesh> cookedMeshes = new IdentityHashMap<>();
    private final Map<TriangleMeshCollider, Integer> meshUsers = new IdentityHashMap<>();
    private final Map<TriangleMeshCollider, FrozenGeometry> geometryQueries = new IdentityHashMap<>();
    private final Map<ConvexMeshCollider, PxConvexMesh> cookedConvexes = new IdentityHashMap<>();
    private final Map<ConvexMeshCollider, Integer> convexUsers = new IdentityHashMap<>();
    private int cookedTriangles;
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
    private final ContactReporter contactReporter;
    private final List<PhysicsContact> contacts = new ArrayList<>(ContactBatch.MAX_POINTS);
    private final long initialErrors;
    private long nextBody;
    private long lastAdvanceNanos;
    private boolean contactReporting;
    private boolean closed;

    PhysXWorld(WorldSettings settings) {
        this.settings = Objects.requireNonNull(settings);
        stepper = new FixedStepper(settings.fixedStepSeconds(), settings.maxSubsteps());
        fixedStepSeconds=settings.fixedStepSeconds();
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
            contactReporter = resources.own(new ContactReporter(), ContactReporter::destroy);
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
                descriptor.setSimulationEventCallback(contactReporter);
                descriptor.setContactReportStreamBufferSize(CONTACT_REPORT_BYTES);
                PxSceneFlags sceneFlags = descriptor.getFlags();
                sceneFlags.raise(PxSceneFlagEnum.eDISABLE_CONTACT_REPORT_BUFFER_RESIZE);
                descriptor.setFlags(sceneFlags);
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
        int shapeCount = definition.colliders().size() + definition.triangleMeshes().size() + definition.convexMeshes().size();
        if (bodies.size() >= settings.maxBodies() || shapes.size() + shapeCount > settings.maxShapes()) {
            throw new IllegalStateException("Physics world body/shape budget exceeded");
        }
        setPose(definition.position(), definition.rotation());
        PxRigidActor actor = definition.type() == BodyType.STATIC
                ? runtime.physics.createRigidStatic(pose) : runtime.physics.createRigidDynamic(pose);
        if (actor == null || actor.getAddress() == 0) throw new IllegalStateException("Cannot create PhysX actor");
        BodyHandle handle = new BodyHandle(id, ++nextBody);
        List<Long> attached = new ArrayList<>();
        PhysicsMaterial boxMaterial = PhysicsMaterial.contactOnly(definition.material());
        boolean inScene = false;
        try {
            for (BoxCollider collider : definition.colliders()) {
                PhysicsMaterial surface = collider.material() == null ? boxMaterial : collider.material();
                PxBoxGeometry geometry = new PxBoxGeometry((float) collider.halfExtents().x(),
                        (float) collider.halfExtents().y(), (float) collider.halfExtents().z());
                try {
                    PxShape shape = runtime.physics.createShape(geometry, material(surface.contact()), true, shapeFlags);
                    if (shape == null || shape.getAddress() == 0) throw new IllegalStateException("Cannot create PhysX shape");
                    try {
                        write(vector, collider.offset());
                        localPose.setP(vector);
                        shape.setLocalPose(localPose);
                        shape.setSimulationFilterData(filterData);
                        shape.setQueryFilterData(filterData);
                        shape.setContactOffset((float) Math.min(0.02, Math.min(collider.halfExtents().x(),
                                Math.min(collider.halfExtents().y(), collider.halfExtents().z())) * 0.2));
                        if (!actor.attachShape(shape)) throw new IllegalStateException("Cannot attach PhysX shape");
                        attached.add(shape.getAddress());
                        shapes.put(shape.getAddress(), new ShapeOwner(handle, collider.part(), surface));
                    } finally { shape.release(); }
                } finally { geometry.destroy(); }
            }
            for (TriangleMeshCollider collider : definition.triangleMeshes()) {
                PxTriangleMeshGeometry geometry = new PxTriangleMeshGeometry(cook(collider));
                PxMeshGeometryFlags meshFlags = new PxMeshGeometryFlags((byte) PxMeshGeometryFlagEnum.eDOUBLE_SIDED.value);
                try {
                    geometry.setMeshFlags(meshFlags);
                    PxShape shape = runtime.physics.createShape(geometry, material(collider.material().contact()), true, shapeFlags);
                    if (shape == null || shape.getAddress() == 0) throw new IllegalStateException("Cannot create PhysX mesh shape");
                    try {
                        shape.setSimulationFilterData(filterData);
                        shape.setQueryFilterData(filterData);
                        shape.setContactOffset(meshContactOffset(collider.vertices()));
                        if (!actor.attachShape(shape)) throw new IllegalStateException("Cannot attach PhysX mesh shape");
                        attached.add(shape.getAddress());
                        shapes.put(shape.getAddress(), new ShapeOwner(handle, collider.part(), collider.material()));
                    } finally { shape.release(); }
                } finally { meshFlags.destroy(); geometry.destroy(); }
            }
            for (ConvexMeshCollider collider : definition.convexMeshes()) {
                PxConvexMeshGeometry geometry = new PxConvexMeshGeometry(cook(collider));
                try {
                    PxShape shape = runtime.physics.createShape(geometry, material(collider.material().contact()), true, shapeFlags);
                    if (shape == null || shape.getAddress() == 0) throw new IllegalStateException("Cannot create convex shape");
                    try {
                        shape.setSimulationFilterData(filterData);
                        shape.setQueryFilterData(filterData);
                        shape.setContactOffset(meshContactOffset(collider.vertices()));
                        if (!actor.attachShape(shape)) throw new IllegalStateException("Cannot attach convex shape");
                        attached.add(shape.getAddress());
                        shapes.put(shape.getAddress(), new ShapeOwner(handle, collider.part(), collider.material()));
                    } finally { shape.release(); }
                } finally { geometry.destroy(); }
            }
            if (actor instanceof PxRigidDynamic dynamic) {
                if (!PxRigidBodyExt.setMassAndUpdateInertia(dynamic, definition.massKg())) {
                    throw new IllegalStateException("Cannot compute body inertia");
                }
                dynamic.setLinearDamping(0.05f);
                dynamic.setAngularDamping(0.1f);
                if(performance!=null)dynamic.setSolverIterationCounts(performance.positionIterations(),performance.velocityIterations());
                if (definition.type() == BodyType.KINEMATIC) dynamic.setRigidBodyFlag(PxRigidBodyFlagEnum.eKINEMATIC, true);
                else dynamic.setRigidBodyFlag(PxRigidBodyFlagEnum.eENABLE_SPECULATIVE_CCD, true);
            }
            if (!scene.addActor(actor)) throw new IllegalStateException("Cannot add actor to scene");
            inScene = true;
            for (TriangleMeshCollider collider : definition.triangleMeshes()) meshUsers.merge(collider, 1, Integer::sum);
            for (ConvexMeshCollider collider : definition.convexMeshes()) convexUsers.merge(collider, 1, Integer::sum);
            double[] centerOfMass = new double[3];
            if (actor instanceof PxRigidDynamic dynamic) {
                PxVec3 center = dynamic.getCMassLocalPose().getP();
                centerOfMass[0] = center.getX();centerOfMass[1] = center.getY();centerOfMass[2] = center.getZ();
            }
            bodies.put(handle.sequence(), new Body(actor, definition.type(), List.copyOf(attached), definition, centerOfMass, new double[9]));
            return handle;
        } catch (RuntimeException | LinkageError e) {
            attached.forEach(shapes::remove);
            if (inScene) scene.removeActor(actor);
            actor.release();
            for (TriangleMeshCollider collider : definition.triangleMeshes()) {
                if (!meshUsers.containsKey(collider)) releaseMesh(collider);
            }
            for (ConvexMeshCollider collider : definition.convexMeshes()) {
                if (!convexUsers.containsKey(collider)) {
                    PxConvexMesh mesh = cookedConvexes.remove(collider);
                    if (mesh != null) mesh.release();
                }
            }
            throw e;
        }
    }

    private static float meshContactOffset(float[] vertices){
        double[] low={Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY},high={Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY};
        for(int i=0;i<vertices.length;i+=3)for(int a=0;a<3;a++){low[a]=Math.min(low[a],vertices[i+a]);high[a]=Math.max(high[a],vertices[i+a]);}
        double shortest=Math.min(high[0]-low[0],Math.min(high[1]-low[1],high[2]-low[2]));
        return (float)Math.max(1e-5,Math.min(.002,shortest*.05));
    }
    private PxTriangleMesh cook(TriangleMeshCollider collider) {
        PxTriangleMesh cached = cookedMeshes.get(collider);
        if (cached != null) return cached;
        if (cookedMeshes.size() >= 1024 || cookedTriangles + (long) collider.triangleCount() > 4_000_000)
            throw new IllegalStateException("Physics world cooked-mesh budget exceeded");
        try (NativeResources input = new NativeResources()) {
            Vector_PxVec3 points = input.own(new Vector_PxVec3(), Vector_PxVec3::destroy);
            Vector_PxU32 indices = input.own(new Vector_PxU32(), Vector_PxU32::destroy);
            PxVec3 point = input.own(new PxVec3(), PxVec3::destroy);
            float[] vertices = collider.vertices();
            for (int i = 0; i < vertices.length; i += 3) {
                point.setX(vertices[i]); point.setY(vertices[i + 1]); point.setZ(vertices[i + 2]);
                points.push_back(point);
            }
            for (int index : collider.triangles()) indices.push_back(index);
            PxBoundedData pointData = input.own(new PxBoundedData(), PxBoundedData::destroy);
            pointData.setCount(points.size()); pointData.setStride(PxVec3.SIZEOF); pointData.setData(points.data());
            PxBoundedData indexData = input.own(new PxBoundedData(), PxBoundedData::destroy);
            indexData.setCount(indices.size() / 3); indexData.setStride(12); indexData.setData(indices.data());
            PxTriangleMeshDesc descriptor = input.own(new PxTriangleMeshDesc(), PxTriangleMeshDesc::destroy);
            descriptor.setPoints(pointData); descriptor.setTriangles(indexData);
            if (!descriptor.isValid()) throw new IllegalArgumentException("Invalid PhysX triangle mesh descriptor");
            PxTriangleMesh mesh = PxTopLevelFunctions.CreateTriangleMesh(runtime.cookingParams, descriptor);
            if (mesh == null || mesh.getAddress() == 0) throw new IllegalArgumentException("PhysX triangle mesh cooking failed");
            cookedMeshes.put(collider, mesh);
            cookedTriangles += collider.triangleCount();
            return mesh;
        }
    }

    private void releaseMesh(TriangleMeshCollider collider) {
        PxTriangleMesh mesh = cookedMeshes.remove(collider);
        if (mesh != null) { mesh.release(); cookedTriangles -= collider.triangleCount(); }
        FrozenGeometry query = geometryQueries.remove(collider);
        if (query != null) query.close();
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

    private PxConvexMesh cook(ConvexMeshCollider collider) {
        PxConvexMesh cached = cookedConvexes.get(collider);
        if (cached != null) return cached;
        if (cookedConvexes.size() >= 1024) throw new IllegalStateException("Cooked convex mesh budget exceeded");
        try (NativeResources input = new NativeResources()) {
            Vector_PxVec3 points = input.own(new Vector_PxVec3(), Vector_PxVec3::destroy);
            PxVec3 point = input.own(new PxVec3(), PxVec3::destroy);
            float[] vertices = collider.vertices();
            for (int i = 0; i < vertices.length; i += 3) {
                point.setX(vertices[i]); point.setY(vertices[i+1]); point.setZ(vertices[i+2]);
                points.push_back(point);
            }
            PxBoundedData data = input.own(new PxBoundedData(), PxBoundedData::destroy);
            data.setCount(points.size()); data.setStride(PxVec3.SIZEOF); data.setData(points.data());
            PxConvexMeshDesc descriptor = input.own(new PxConvexMeshDesc(), PxConvexMeshDesc::destroy);
            descriptor.setPoints(data);
            PxConvexFlags flags = input.own(new PxConvexFlags((short) PxConvexFlagEnum.eCOMPUTE_CONVEX.value), PxConvexFlags::destroy);
            descriptor.setFlags(flags);
            PxConvexMesh hull = PxTopLevelFunctions.CreateConvexMesh(runtime.cookingParams, descriptor);
            if (hull == null || hull.getAddress() == 0) throw new IllegalArgumentException("Convex hull cooking failed");
            cookedConvexes.put(collider, hull);
            return hull;
        }
    }

    @Override public void removeBody(BodyHandle handle) {
        Body body = body(handle);
        scene.removeActor(body.actor());
        body.actor().release();
        for (TriangleMeshCollider collider : body.definition().triangleMeshes()) {
            int users = meshUsers.getOrDefault(collider, 0);
            if (users <= 1) { meshUsers.remove(collider); releaseMesh(collider); }
            else meshUsers.put(collider, users - 1);
        }
        for (ConvexMeshCollider collider : body.definition().convexMeshes()) {
            int users = convexUsers.getOrDefault(collider, 0);
            if (users <= 1) {
                convexUsers.remove(collider);
                PxConvexMesh mesh = cookedConvexes.remove(collider);
                if (mesh != null) mesh.release();
            } else convexUsers.put(collider, users - 1);
        }
        body.shapes().forEach(shapes::remove);
        bodies.remove(handle.sequence());
    }

    @Override public BodyState state(BodyHandle handle) {
        Body body = body(handle);
        PxTransform transform = body.actor().getGlobalPose();
        PxQuat q = transform.getQ();
        Vector3 velocity = Vector3.ZERO;
        Vector3 angular=Vector3.ZERO;
        boolean sleeping = true;
        if (body.actor() instanceof PxRigidDynamic dynamic) {
            velocity = read(dynamic.getLinearVelocity());
            angular=read(dynamic.getAngularVelocity());
            sleeping = dynamic.isSleeping();
        }
        return new BodyState(read(transform.getP()).add(settings.origin()),
                new Rotation(q.getX(), q.getY(), q.getZ(), q.getW()), velocity, sleeping,angular);
    }
    @Override public void velocity(BodyHandle handle,Vector3 linear,Vector3 angular,boolean sleeping){
        Body body=body(handle);if(body.type()!=BodyType.DYNAMIC||linear.length()>10000||angular.length()>10000)throw new IllegalArgumentException("Invalid dynamic motion");
        PxRigidDynamic dynamic=(PxRigidDynamic)body.actor();
        write(vector,linear);dynamic.setLinearVelocity(vector);write(vector,angular);dynamic.setAngularVelocity(vector);
        if(sleeping)dynamic.putToSleep();else dynamic.wakeUp();
    }

    @Override public void impulse(BodyHandle handle, Vector3 impulse) {
        Body body = body(handle);
        if (body.type() != BodyType.DYNAMIC) throw new IllegalArgumentException("Impulses require a dynamic body");
        if (impulse.length() > 10_000_000) throw new IllegalArgumentException("Impulse exceeds supported limit");
        write(vector, impulse);
        ((PxRigidDynamic) body.actor()).addForce(vector, PxForceModeEnum.eIMPULSE, true);
    }

    @Override public void impulseAt(BodyHandle handle, Vector3 worldPosition, Vector3 impulse) {
        Body body = body(handle);
        if (body.type() != BodyType.DYNAMIC) throw new IllegalArgumentException("Impulses require a dynamic body");
        if (impulse.length() > 10_000_000) throw new IllegalArgumentException("Impulse exceeds supported limit");
        Vector3 point = local(worldPosition);
        if (point.subtract(read(body.actor().getGlobalPose().getP())).length() > 256)
            throw new IllegalArgumentException("Impulse application point is too far from the body");
        write(vector, impulse);
        write(direction, point);
        PxRigidBodyExt.addForceAtPos((PxRigidDynamic) body.actor(), vector, direction, PxForceModeEnum.eIMPULSE, true);
    }

    private static double dot(Vector3 a,Vector3 b){return a.x()*b.x()+a.y()*b.y()+a.z()*b.z();}
    private static Vector3 cross(Vector3 a,Vector3 b){return new Vector3(a.y()*b.z()-a.z()*b.y(),a.z()*b.x()-a.x()*b.z(),a.x()*b.y()-a.y()*b.x());}
    @Override public double impulseAtLimited(BodyHandle handle,Vector3 worldPosition,Vector3 impulse,double availableJ){
        Body body=body(handle);
        if(body.type()!=BodyType.DYNAMIC)throw new IllegalArgumentException("Impulses require a dynamic body");
        if(impulse.length()>10_000_000||local(worldPosition).subtract(read(body.actor().getGlobalPose().getP())).length()>256)
            throw new IllegalArgumentException("Impulse application exceeds body limits");
        PxRigidDynamic dynamic=(PxRigidDynamic)body.actor();
        var global=dynamic.getGlobalPose();var localMass=dynamic.getCMassLocalPose();
        var q=global.getQ();var c=localMass.getQ();
        Rotation rotation=new Rotation(q.getX(),q.getY(),q.getZ(),q.getW());
        Rotation massRotation=new Rotation(c.getX(),c.getY(),c.getZ(),c.getW());
        Vector3 center=read(global.getP()).add(settings.origin()).add(BodyTransforms.rotate(rotation,read(localMass.getP())));
        Vector3 lever=worldPosition.subtract(center),torque=cross(lever,impulse);
        Vector3 localTorque=BodyTransforms.inverseRotate(massRotation,BodyTransforms.inverseRotate(rotation,torque));
        Vector3 inertia=read(dynamic.getMassSpaceInertiaTensor());
        Vector3 linearVelocity=read(dynamic.getLinearVelocity()),angularVelocity=read(dynamic.getAngularVelocity());
        double quadratic=.5*(dot(impulse,impulse)/dynamic.getMass()+localTorque.x()*localTorque.x()/inertia.x()
                +localTorque.y()*localTorque.y()/inertia.y()+localTorque.z()*localTorque.z()/inertia.z());
        double linear=dot(impulse,linearVelocity)+dot(torque,angularVelocity);
        var limited=ImpulseBudget.limit(linear,quadratic,availableJ);
        Vector3 deltaAngular=new Vector3(localTorque.x()/inertia.x(),localTorque.y()/inertia.y(),localTorque.z()/inertia.z());
        deltaAngular=BodyTransforms.rotate(rotation,BodyTransforms.rotate(massRotation,deltaAngular)).scale(limited.scale());
        // Update velocity immediately so another hit in this tick sees the transferred work.
        write(vector,linearVelocity.add(impulse.scale(limited.scale()/dynamic.getMass())));dynamic.setLinearVelocity(vector);
        write(vector,angularVelocity.add(deltaAngular));dynamic.setAngularVelocity(vector);dynamic.wakeUp();
        return limited.kineticIncreaseJ();
    }

    @Override public void kinematicTarget(BodyHandle handle, Vector3 position, Rotation rotation) {
        Body body = body(handle);
        if (body.type() != BodyType.KINEMATIC) throw new IllegalArgumentException("Target requires a kinematic body");
        setPose(position, rotation);
        ((PxRigidDynamic) body.actor()).setKinematicTarget(pose);
    }

    @Override public Optional<RayHit> raycast(Vector3 start,Vector3 end){return raycast(start,end,-1);}
    @Override public void queryLayer(BodyHandle handle,int layerMask){
        check();if(layerMask==0)throw new IllegalArgumentException("Query layer cannot be empty");
        var body=body(handle);PxFilterData data=new PxFilterData(layerMask,0,0,0);
        try{for(long address:body.shapes())PxShape.wrapPointer(address).setQueryFilterData(data);}finally{data.destroy();}
    }
    @Override public Optional<RayHit> raycast(Vector3 start, Vector3 end,int layerMask) {
        check();
        Vector3 delta = end.subtract(start);
        double distance = delta.length();
        if (distance == 0) return Optional.empty();
        if (distance > 16384) throw new IllegalArgumentException("Ray exceeds supported length");
        write(vector, local(start));
        local(end);
        write(direction, delta.scale(1 / distance));
        // PhysX treats an all-zero query filter as "skip filtering", rather than an empty selection.
        if(layerMask==0)return Optional.empty();
        rayResult.setHasBlock(false);
        var mask=queryData.getData();mask.setWord0(layerMask);mask.setWord1(0);mask.setWord2(0);mask.setWord3(0);
        if (!scene.raycast(vector, direction, (float) distance, rayResult, hitFlags, queryData)
                || rayResult.getNbAnyHits() == 0) return Optional.empty();
        PxRaycastHit hit = rayResult.getAnyHit(0);
        for (int i = 1; i < rayResult.getNbAnyHits(); i++) {
            PxRaycastHit candidate = rayResult.getAnyHit(i);
            if (candidate.getDistance() < hit.getDistance()) hit = candidate;
        }
        ShapeOwner hitOwner = shapes.get(hit.getShape().getAddress());
        if (hitOwner == null) throw new IllegalStateException("Ray hit an unregistered shape");
        Body body = body(hitOwner.body());
        for (TriangleMeshCollider mesh : body.definition().triangleMeshes()) if (mesh.part().equals(hitOwner.part())) {
            // PhysX hit positions are floats; a few micrometers of error can seal a thin-wall cutter.
            BodyState bodyState = state(hitOwner.body());
            Vector3 rayDirection = delta.scale(1 / distance);
            double offset = Math.max(0, hit.getDistance() - .05);
            Vector3 probe = BodyTransforms.inverseRotate(bodyState.rotation(),start.add(rayDirection.scale(offset)).subtract(bodyState.position()));
            FrozenGeometry query = geometryQueries.computeIfAbsent(mesh,key -> FrozenGeometry.mesh(key.vertices(),key.triangles()));
            var exact = query.raycast(probe,BodyTransforms.inverseRotate(bodyState.rotation(),rayDirection),Math.min(.1,distance-offset));
            if (exact.isPresent()) {
                var contact = exact.get();double refinedDistance = offset + contact.distance();
                return Optional.of(new RayHit(hitOwner.body(),hitOwner.part(),hitOwner.material(),
                        start.add(rayDirection.scale(refinedDistance)),BodyTransforms.rotate(bodyState.rotation(),contact.normal()),refinedDistance));
            }
            break;
        }
        return Optional.of(new RayHit(hitOwner.body(), hitOwner.part(), hitOwner.material(),
                read(hit.getPosition()).add(settings.origin()), read(hit.getNormal()), hit.getDistance()));
    }

    @Override public Optional<Vector3> materialExit(RayHit entry, Vector3 direction, double limitM) {
        Body body = body(entry.body());
        if (Math.abs(direction.length()-1) > 1e-5 || !Double.isFinite(limitM) || limitM <= 0 || limitM > 64)
            throw new IllegalArgumentException("Invalid material exit ray");
        BodyState state = state(entry.body());
        Rotation q = state.rotation();
        Rotation inverse = new Rotation(-q.x(),-q.y(),-q.z(),q.w());
        Vector3 start = rotate(entry.position().subtract(state.position()), inverse);
        Vector3 localDirection = rotate(direction, inverse);
        double inset = .00001;
        Vector3 probe = start.add(localDirection.scale(inset));
        for (BoxCollider box : body.definition().colliders()) if (box.part().equals(entry.part())) {
            Vector3 relative = probe.subtract(box.offset());
            double[] p = {relative.x(),relative.y(),relative.z()};
            double[] d = {localDirection.x(),localDirection.y(),localDirection.z()};
            double[] h = {box.halfExtents().x(),box.halfExtents().y(),box.halfExtents().z()};
            double far = Double.POSITIVE_INFINITY;
            for (int axis=0; axis<3; axis++) {
                if (Math.abs(p[axis]) > h[axis]+.0001) return Optional.empty();
                if (Math.abs(d[axis]) > 1e-12) far = Math.min(far, ((d[axis]>0 ? h[axis] : -h[axis])-p[axis])/d[axis]);
            }
            if (far > 0 && far+inset <= limitM)
                return Optional.of(entry.position().add(direction.scale(far+inset)));
            return Optional.empty();
        }
        for (TriangleMeshCollider mesh : body.definition().triangleMeshes()) if (mesh.part().equals(entry.part())) {
            FrozenGeometry query = geometryQueries.computeIfAbsent(mesh, key -> FrozenGeometry.mesh(key.vertices(),key.triangles()));
            double distance = query.exit(probe,localDirection,limitM);
            return Double.isFinite(distance) ? Optional.of(entry.position().add(direction.scale(distance+inset))) : Optional.empty();
        }
        return Optional.empty();
    }

    private static Vector3 rotate(Vector3 v, Rotation q) {
        Vector3 t = new Vector3(2*(q.y()*v.z()-q.z()*v.y()),2*(q.z()*v.x()-q.x()*v.z()),2*(q.x()*v.y()-q.y()*v.x()));
        return v.add(t.scale(q.w())).add(new Vector3(q.y()*t.z()-q.z()*t.y(),q.z()*t.x()-q.x()*t.z(),q.x()*t.y()-q.y()*t.x()));
    }

    @Override public void performance(PerformanceMode mode) {
        check();Objects.requireNonNull(mode);
        for(var body:bodies.values())if(body.actor() instanceof PxRigidDynamic dynamic)
            dynamic.setSolverIterationCounts(mode.positionIterations(),mode.velocityIterations());
        performance=mode;fixedStepSeconds=mode.fixedStepSeconds();stepper.configure(fixedStepSeconds,mode.maxSubsteps());
    }

    @Override public void contactReporting(boolean enabled) {
        check();
        if (contactReporting == enabled) return;
        contactReporting = enabled;
        contacts.clear();contactReporter.reset();
        filterData.setWord2(enabled ? CONTACT_FLAGS : 0);
        for (Body body : bodies.values()) {
            for (long shape : body.shapes()) PxShape.wrapPointer(shape).setSimulationFilterData(filterData);
            if (!scene.resetFiltering(body.actor())) throw new IllegalStateException("Cannot reset PhysX contact filtering");
        }
    }

    @Override public int advance(double elapsedSeconds) {
        check();
        long start = System.nanoTime();
        contacts.clear();
        contactReporter.reset();
        try {
            return stepper.advance(elapsedSeconds, () -> {
                if (!bodies.isEmpty()) {
                    if (contactReporting) captureMotion();
                    int firstContact = contactReporter.count;
                    contactReporter.step = stepper.steps() + 1;
                    if (!scene.simulate((float) fixedStepSeconds) || !scene.fetchResults(true)) {
                        throw new IllegalStateException("PhysX simulation failed");
                    }
                    if (contactReporting) copyContacts(firstContact);
                }
            });
        } finally { lastAdvanceNanos = System.nanoTime() - start; }
    }

    @Override public ContactBatch drainContacts() {
        check();
        if (!contactReporting) return ContactBatch.EMPTY;
        contacts.removeIf(contact -> !bodies.containsKey(contact.bodyA().sequence()) || !bodies.containsKey(contact.bodyB().sequence()));
        ContactBatch batch = new ContactBatch(contacts, contactReporter.truncated);
        contacts.clear();
        contactReporter.truncated = false;
        return batch;
    }

    private void captureMotion() {
        for (Body body : bodies.values()) {
            if (!(body.actor() instanceof PxRigidDynamic dynamic)) continue;
            PxTransform transform = dynamic.getGlobalPose();
            PxVec3 p = transform.getP();PxQuat q = transform.getQ();
            double[] c = body.centerOfMass(), m = body.motion();
            double qx = q.getX(), qy = q.getY(), qz = q.getZ(), qw = q.getW();
            double tx = 2*(qy*c[2]-qz*c[1]), ty = 2*(qz*c[0]-qx*c[2]), tz = 2*(qx*c[1]-qy*c[0]);
            m[0] = p.getX()+c[0]+qw*tx+qy*tz-qz*ty;
            m[1] = p.getY()+c[1]+qw*ty+qz*tx-qx*tz;
            m[2] = p.getZ()+c[2]+qw*tz+qx*ty-qy*tx;
            PxVec3 linear = dynamic.getLinearVelocity(), angular = dynamic.getAngularVelocity();
            m[3] = linear.getX();m[4] = linear.getY();m[5] = linear.getZ();
            m[6] = angular.getX();m[7] = angular.getY();m[8] = angular.getZ();
        }
    }

    private void copyContacts(int first) {
        for (int i = first; i < contactReporter.count; i++) {
            ShapeOwner a = shapes.get(contactReporter.shapeA[i]), b = shapes.get(contactReporter.shapeB[i]);
            if (a == null || b == null) continue;
            double[] p = contactReporter.values;int o = i*9;
            Body bodyA = bodies.get(a.body().sequence()), bodyB = bodies.get(b.body().sequence());
            boolean speedAvailable = bodyA.type() != BodyType.KINEMATIC && bodyB.type() != BodyType.KINEMATIC;
            double closingSpeed = speedAvailable ? normalPointSpeed(bodyB.motion(),p,o)-normalPointSpeed(bodyA.motion(),p,o) : 0;
            contacts.add(new PhysicsContact(a.body(), a.part(), b.body(), b.part(),
                    new Vector3(p[o],p[o+1],p[o+2]).add(settings.origin()),
                    new Vector3(p[o+3],p[o+4],p[o+5]),new Vector3(p[o+6],p[o+7],p[o+8]),
                    closingSpeed, speedAvailable, contactReporter.steps[i]));
        }
    }

    private static double normalPointSpeed(double[] m, double[] p, int o) {
        double rx = p[o]-m[0], ry = p[o+1]-m[1], rz = p[o+2]-m[2];
        return (m[3]+m[7]*rz-m[8]*ry)*p[o+3]
                +(m[4]+m[8]*rx-m[6]*rz)*p[o+4]+(m[5]+m[6]*ry-m[7]*rx)*p[o+5];
    }

    private final class ContactReporter extends PxSimulationEventCallbackImpl {
        private final Vector_PxContactPairPoint buffer = new Vector_PxContactPairPoint(CONTACTS_PER_PAIR);
        private final PxContactPairPoint[] points = new PxContactPairPoint[CONTACTS_PER_PAIR];
        private final long[] shapeA = new long[ContactBatch.MAX_POINTS], shapeB = new long[ContactBatch.MAX_POINTS];
        private final long[] steps = new long[ContactBatch.MAX_POINTS];
        private final double[] values = new double[ContactBatch.MAX_POINTS*9];
        private int count, pairsInspected;
        private long step;
        private boolean truncated;

        ContactReporter() {
            for (int i = 0; i < points.length; i++) points[i] = buffer.at(i);
        }

        void reset() { count = 0;pairsInspected = 0;truncated = false; }

        @Override public synchronized void onContact(PxContactPairHeader header, PxContactPair pairs, int pairCount) {
            if (!contactReporting) return;
            for (int i = 0; i < pairCount; i++) {
                if (count == ContactBatch.MAX_POINTS || pairsInspected == CONTACT_PAIRS_PER_ADVANCE) { truncated = true;return; }
                pairsInspected++;
                PxContactPair pair = PxContactPair.arrayGet(pairs.getAddress(), i);
                PxContactPairFlags flags = pair.getFlags();
                if (flags.isSet(PxContactPairFlagEnum.eREMOVED_SHAPE_0) || flags.isSet(PxContactPairFlagEnum.eREMOVED_SHAPE_1)) continue;
                int capacity = Math.min(CONTACTS_PER_PAIR, ContactBatch.MAX_POINTS-count);
                if (Byte.toUnsignedInt(pair.getContactCount()) > capacity) truncated = true;
                int extracted = pair.extractContacts(buffer.data(), capacity);
                if (extracted == 0) continue;
                long a = pair.getShapes(0).getAddress(), b = pair.getShapes(1).getAddress();
                for (int j = 0; j < extracted; j++) {
                    PxContactPairPoint point = points[j];
                    PxVec3 p = point.getPosition(), n = point.getNormal(), impulse = point.getImpulse();
                    int o = count*9;
                    values[o] = p.getX();values[o+1] = p.getY();values[o+2] = p.getZ();
                    values[o+3] = n.getX();values[o+4] = n.getY();values[o+5] = n.getZ();
                    values[o+6] = impulse.getX();values[o+7] = impulse.getY();values[o+8] = impulse.getZ();
                    shapeA[count] = a;shapeB[count] = b;steps[count] = step;count++;
                }
            }
        }

        @Override public void destroy() { buffer.destroy();super.destroy(); }
    }

    @Override public WorldStats stats() {
        check();
        int dynamic = 0;
        for (Body body : bodies.values()) if (body.type() == BodyType.DYNAMIC) dynamic++;
        return new WorldStats(bodies.size(), dynamic, shapes.size(), stepper.steps(),
                stepper.droppedSeconds(), lastAdvanceNanos, runtime.errors() - initialErrors,
                cookedMeshes.size(), cookedTriangles);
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
            contacts.clear();
            cookedMeshes.values().forEach(PxTriangleMesh::release);
            cookedMeshes.clear();
            meshUsers.clear();
            geometryQueries.values().forEach(FrozenGeometry::close);
            geometryQueries.clear();
            cookedConvexes.values().forEach(PxConvexMesh::release);
            cookedConvexes.clear();
            convexUsers.clear();
            cookedTriangles = 0;
            materials.values().forEach(PxMaterial::release);
            materials.clear();
        } finally { resources.close(); }
    }
}
