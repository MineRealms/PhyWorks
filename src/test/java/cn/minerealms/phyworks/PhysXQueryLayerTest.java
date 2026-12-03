package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.backend.physx.PhysXBackend;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class PhysXQueryLayerTest {
    private static final PhysXBackend BACKEND=new PhysXBackend();
    private static final float[] CUBE={-.4f,-.4f,-.4f,.4f,-.4f,-.4f,.4f,.4f,-.4f,-.4f,.4f,-.4f,
            -.4f,-.4f,.4f,.4f,-.4f,.4f,.4f,.4f,.4f,-.4f,.4f,.4f};

    @Test void nativeQueryLayersSelectStaticOrMovingBodiesWithoutChangingTheirContacts(){
        try(var world=BACKEND.createWorld(WorldSettings.defaults())){
            var floor=world.addBody(BodyDefinition.box(BodyType.STATIC,new Vector3(0,-.5,0),new Vector3(10,.5,10),1));
            var piece=world.addBody(new BodyDefinition(BodyType.DYNAMIC,new Vector3(0,3,0),Rotation.IDENTITY,List.of(),List.of(),
                    List.of(new ConvexMeshCollider("piece",PhysicsMaterial.DEFAULT,CUBE)),SurfaceMaterial.DEFAULT,2));
            world.queryLayer(piece,2);world.advance(1.0/60);
            Vector3 from=new Vector3(0,6,0),to=new Vector3(0,-2,0);
            assertEquals(piece,world.raycast(from,to).orElseThrow().body());
            assertEquals(floor,world.raycast(from,to,1).orElseThrow().body());
            assertEquals(piece,world.raycast(from,to,2).orElseThrow().body());
            assertEquals(piece,world.raycast(from,to,3).orElseThrow().body());
            assertTrue(world.raycast(from,to,4).isEmpty());assertTrue(world.raycast(from,to,0).isEmpty());
            assertEquals(piece,world.raycast(from,to).orElseThrow().body(),"A previous restricted/empty mask must not leak into default queries");
            for(int i=0;i<360;i++)world.advance(1.0/60);
            assertEquals(.4,world.state(piece).position().y(),.03,"Ray layers must not suppress simulation contact");
            assertTrue(world.state(piece).sleeping());
            assertEquals(piece,world.raycast(from,to,2).orElseThrow().body());
            assertEquals(floor,world.raycast(from,to,1).orElseThrow().body());
            world.queryLayer(piece,1);assertTrue(world.raycast(from,to,2).isEmpty());
            assertEquals(piece,world.raycast(from,to,1).orElseThrow().body());
            assertEquals(0,world.stats().nativeErrors());
        }
    }

    @Test void allNativeShapeTypesApplyChangedMasksAndHighBitMasks(){
        try(var world=BACKEND.createWorld(WorldSettings.defaults())){
            var boxes=world.addBody(new BodyDefinition(BodyType.STATIC,Vector3.ZERO,Rotation.IDENTITY,List.of(
                    new BoxCollider("left",new Vector3(-2,0,0),new Vector3(.4,.4,.4)),
                    new BoxCollider("right",new Vector3(2,0,0),new Vector3(.4,.4,.4))),SurfaceMaterial.DEFAULT,1));
            var mesh=world.addBody(new BodyDefinition(BodyType.STATIC,Vector3.ZERO,Rotation.IDENTITY,List.of(),List.of(
                    new TriangleMeshCollider("mesh",SurfaceMaterial.DEFAULT,new float[]{4,0,-1,4,0,1,6,0,1,6,0,-1},new int[]{0,1,2,0,2,3})),SurfaceMaterial.DEFAULT,1));
            world.queryLayer(boxes,2);world.queryLayer(mesh,Integer.MIN_VALUE);
            for(double x:new double[]{-2,2}){
                var from=new Vector3(x,2,0);var to=new Vector3(x,-2,0);
                assertEquals(boxes,world.raycast(from,to,2).orElseThrow().body());assertTrue(world.raycast(from,to,1).isEmpty());
            }
            var from=new Vector3(5,2,0);var to=new Vector3(5,-2,0);
            assertEquals(mesh,world.raycast(from,to,Integer.MIN_VALUE).orElseThrow().body());
            assertTrue(world.raycast(from,to,1).isEmpty());assertEquals(mesh,world.raycast(from,to).orElseThrow().body());
            assertEquals(0,world.stats().nativeErrors());
        }
    }

    @Test void filterMutationsKeepHandleThreadAndLifetimeValidation() throws Exception{
        var first=BACKEND.createWorld(WorldSettings.defaults());
        try(var second=BACKEND.createWorld(WorldSettings.defaults())){
            try{
                var body=first.addBody(BodyDefinition.box(BodyType.STATIC,Vector3.ZERO,new Vector3(1,1,1),1));
                assertThrows(IllegalArgumentException.class,()->first.queryLayer(body,0));
                assertThrows(IllegalArgumentException.class,()->second.queryLayer(body,2));
                var failure=new AtomicReference<Throwable>();
                var other=new Thread(()->{try{first.queryLayer(body,2);}catch(Throwable error){failure.set(error);}});
                other.start();other.join();assertInstanceOf(IllegalStateException.class,failure.get());
                first.removeBody(body);assertThrows(IllegalArgumentException.class,()->first.queryLayer(body,2));
                first.close();assertThrows(IllegalStateException.class,()->first.queryLayer(body,2));
                assertThrows(IllegalStateException.class,()->first.raycast(Vector3.ZERO,new Vector3(1,0,0),0));
            }finally{first.close();}
        }
    }
}
