package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.backend.physx.PhysXBackend;
import cn.minerealms.phyworks.geometry.*;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class MeshDamageInstanceTest {
    private static final float[] CUBE={-.5f,-.5f,-.5f,.5f,-.5f,-.5f,.5f,.5f,-.5f,-.5f,.5f,-.5f,
            -.5f,-.5f,.5f,.5f,-.5f,.5f,.5f,.5f,.5f,-.5f,.5f,.5f};
    private static final int[] FACES={0,2,1,0,3,2,4,5,6,4,6,7,0,1,5,0,5,4,3,7,6,3,6,2,0,4,7,0,7,3,1,2,6,1,6,5};
    private static SurfaceMesh source(){return new SurfaceMesh(CUBE,FACES,null,null,null);}
    private static MeshDamageInstance.Cut cut(double y){return new MeshDamageInstance.Cut(new Vector3(-.5,y,0),new Vector3(.5,y,0),.025,.07,16);}
    private static void runWorker(ArrayDeque<Runnable> tasks) throws InterruptedException {
        Thread thread=new Thread(tasks.remove());thread.start();thread.join(10_000);assertFalse(thread.isAlive());
    }

    @Test void topologyCollisionAndThicknessAdvanceTogetherAndOldNativeMeshesAreReleased() throws InterruptedException {
        assumeTrue(NativeGeometry.available(),NativeGeometry.status());
        ArrayDeque<Runnable> tasks=new ArrayDeque<>();
        try(var instance=new MeshDamageInstance("source-v1",source(),4);var world=new PhysXBackend().createWorld(WorldSettings.defaults())) {
            BodyHandle[] body={world.addBody(definition(CUBE,FACES))};
            assertTrue(instance.request(0,cut(0),tasks::add));
            assertFalse(instance.request(0,cut(.2),tasks::add));
            assertFalse(instance.commitReady(next->fail("Not ready")));
            runWorker(tasks);
            assertEquals(0,instance.revision());
            assertTrue(world.raycast(new Vector3(-1,0,0),new Vector3(1,0,0)).isPresent());
            assertTrue(instance.commitReady(next->{
                assertEquals(1,next.number());assertEquals("source-v1",next.sourceFingerprint());
                assertTrue(instance.busy());
                assertFalse(instance.request(0,cut(.2),tasks::add));
                assertThrows(IllegalStateException.class,()->instance.commitReady(n->fail("Reentrant commit")));
                assertThrows(IllegalStateException.class,instance::close);
                var mesh=next.topology();BodyHandle candidate=world.addBody(definition(mesh.vertices(),mesh.triangles()));
                world.removeBody(body[0]);body[0]=candidate;
            }));
            assertTrue(world.raycast(new Vector3(-1,0,0),new Vector3(1,0,0)).isEmpty());
            assertTrue(world.raycast(new Vector3(-1,.3,0),new Vector3(1,.3,0)).isPresent());
            assertTrue(Double.isInfinite(instance.exit(new Vector3(-.6,0,0),new Vector3(1,0,0),2)));
            double volume=instance.snapshot().topology().volumeM3();
            assertTrue(instance.request(1,cut(.2),tasks::add));runWorker(tasks);
            assertThrows(IllegalStateException.class,()->instance.commitReady(next->{throw new IllegalStateException("Installation rejected");}));
            assertEquals(1,instance.revision());assertEquals(volume,instance.snapshot().topology().volumeM3());
            assertTrue(instance.request(1,cut(.2),tasks::add));runWorker(tasks);
            assertTrue(instance.commitReady(next->{
                var mesh=next.topology();BodyHandle candidate=world.addBody(definition(mesh.vertices(),mesh.triangles()));
                world.removeBody(body[0]);body[0]=candidate;
            }));
            assertTrue(instance.snapshot().topology().volumeM3()<volume);
            try(var restored=new MeshDamageInstance("source-v1",source(),4)) {
                assertTrue(restored.restore(2,instance.snapshot().encoded(),tasks::add));runWorker(tasks);
                assertTrue(restored.commitReady(next->assertEquals(2,next.number())));
                assertEquals(instance.snapshot().topology().volumeM3(),restored.snapshot().topology().volumeM3(),1e-8);
                assertArrayEquals(instance.snapshot().surface().vertices(),restored.snapshot().surface().vertices());
                assertTrue(Double.isInfinite(restored.exit(new Vector3(-.6,0,0),new Vector3(1,0,0),2)));
            }
            assertEquals(1,world.stats().cookedMeshes());
            assertFalse(instance.request(1,cut(.3),tasks::add));
            world.removeBody(body[0]);assertEquals(0,world.stats().cookedMeshes());assertEquals(0,world.stats().nativeErrors());
        }
    }

    @Test void rejectionFailureAndUnloadPreserveOwnership() throws InterruptedException {
        assumeTrue(NativeGeometry.available(),NativeGeometry.status());
        ArrayDeque<Runnable> tasks=new ArrayDeque<>();
        try(var instance=new MeshDamageInstance("v1",source(),1)) {
            assertFalse(instance.request(0,cut(0),task->{throw new RejectedExecutionException();}));
            assertFalse(instance.busy());
            assertTrue(instance.request(0,cut(0),tasks::add));runWorker(tasks);instance.commitReady(next->{});
            assertFalse(instance.request(1,cut(.2),tasks::add));
        }
        var unloaded=new MeshDamageInstance("v1",source(),10);
        assertTrue(unloaded.request(0,cut(0),tasks::add));unloaded.close();runWorker(tasks);
        assertThrows(IllegalStateException.class,()->unloaded.commitReady(next->fail()));
        try(var open=new MeshDamageInstance("open",new SurfaceMesh(new float[]{0,0,0,1,0,0,0,1,0},new int[]{0,1,2},null,null,null),10)) {
            assertTrue(open.request(0,cut(0),tasks::add));runWorker(tasks);
            assertThrows(IllegalStateException.class,()->open.commitReady(next->fail()));assertEquals(0,open.revision());
        }
    }

    @Test void stoppedCraterHasMeasuredRemovedVolumeAndDoesNotBecomeAThroughHole() throws InterruptedException {
        assumeTrue(NativeGeometry.available(),NativeGeometry.status());
        ArrayDeque<Runnable> tasks=new ArrayDeque<>();
        try(var instance=new MeshDamageInstance("shallow",source(),4)){
            var shallow=new MeshDamageInstance.Cut(new Vector3(-.5,0,0),new Vector3(-.49,0,0),.0135,1e-6,24);
            assertTrue(instance.request(0,shallow,tasks::add));runWorker(tasks);instance.commitReady(next->{});
            var next=instance.snapshot();
            assertTrue(next.removedVolumeM3()>0);assertEquals(1-next.topology().volumeM3(),next.removedVolumeM3(),1e-8);
            double cone=Math.PI*.0135*.0135*.01/3;
            assertEquals(cone,next.removedVolumeM3(),cone*.03);
            try(var query=FrozenGeometry.mesh(next.topology().vertices(),next.topology().triangles())){
                assertTrue(query.raycast(new Vector3(-1,0,0),new Vector3(1,0,0),2).isPresent());
            }
        }
    }

    @Test void translatedPhysXContactOpensThinStoppedCraterWithoutLeavingAnEntranceFilm() throws InterruptedException {
        assumeTrue(NativeGeometry.available(),NativeGeometry.status());
        float[] plate=CUBE.clone();for(int i=0;i<plate.length;i+=3){plate[i]*=2;plate[i+1]=plate[i+1]*2+1;plate[i+2]*=.02f;}
        Vector3 position=new Vector3(4.5,160,8.5),from=new Vector3(4.5,160.8,6),to=from.add(new Vector3(0,0,4));
        ArrayDeque<Runnable> tasks=new ArrayDeque<>();
        try(var instance=new MeshDamageInstance("translated-steel",new SurfaceMesh(plate,FACES,null,null,null),4);
            var world=new PhysXBackend().createWorld(WorldSettings.defaults())){
            var initial=new BodyDefinition(BodyType.STATIC,position,Rotation.IDENTITY,List.of(),
                    List.of(new TriangleMeshCollider("steel",PhysicsMaterial.DEFAULT,plate,FACES)),SurfaceMaterial.DEFAULT,1);
            BodyHandle body=world.addBody(initial);var entry=world.raycast(from,to).orElseThrow();
            assertEquals(position.z()+plate[2],entry.position().z(),1e-10);
            Vector3 localEntry=entry.position().subtract(position);
            assertTrue(instance.request(0,new MeshDamageInstance.Cut(localEntry,localEntry.add(new Vector3(0,0,.019)),.0045,1e-6,24),tasks::add));
            runWorker(tasks);instance.commitReady(next->{
                world.removeBody(body);world.addBody(new BodyDefinition(BodyType.STATIC,position,Rotation.IDENTITY,List.of(),
                        List.of(new TriangleMeshCollider("steel",PhysicsMaterial.DEFAULT,next.topology().vertices(),next.topology().triangles())),SurfaceMaterial.DEFAULT,1));
            });
            var stopped=world.raycast(from,to).orElseThrow();
            assertTrue(stopped.distance()>entry.distance()+.018,"The entrance must be open down to the funded crater depth");
            assertTrue(stopped.distance()<entry.distance()+.02,"Unpenetrated steel must remain");
            assertEquals(0,world.stats().nativeErrors());
        }
    }

    @Test void metalRimIsClosedBoundedAndReplicatedAsRealGeometry(){
        assumeTrue(NativeGeometry.available(),NativeGeometry.status());
        try(var solid=SolidGeometry.mesh(CUBE,FACES)){
            solid.cutTunnel(new Vector3(-.5,0,0),new Vector3(.5,0,0),.01,.01,24);
            double before=solid.volumeM3(),budget=.000001;
            solid.raiseRim(new Vector3(.5,0,0),new Vector3(1,0,0),.01,.003,budget,24);
            var rim=solid.snapshot();assertTrue(rim.volumeM3()>before);assertTrue(rim.volumeM3()-before<=budget*1.0001);
            float[] vertices=rim.vertices();boolean raised=false;
            for(int i=0;i<vertices.length;i+=3)if(vertices[i]>.50001)raised=true;
            assertTrue(raised);
            try(var closed=SolidGeometry.mesh(rim.vertices(),rim.triangles())){assertEquals(rim.volumeM3(),closed.volumeM3(),1e-8);}
        }
    }

    private static BodyDefinition definition(float[] points,int[] faces){return new BodyDefinition(BodyType.STATIC,Vector3.ZERO,Rotation.IDENTITY,
            List.of(),List.of(new TriangleMeshCollider("wood",PhysicsMaterial.DEFAULT,points,faces)),SurfaceMaterial.DEFAULT,1);}
}
