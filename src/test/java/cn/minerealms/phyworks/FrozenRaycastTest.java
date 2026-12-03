package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.backend.physx.PhysXBackend;
import cn.minerealms.phyworks.geometry.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class FrozenRaycastTest {
    private static final float[] V={-.5f,-.5f,-.5f,.5f,-.5f,-.5f,.5f,.5f,-.5f,-.5f,.5f,-.5f,
            -.5f,-.5f,.5f,.5f,-.5f,.5f,.5f,.5f,.5f,-.5f,.5f,.5f};
    private static final int[] T={0,2,1,0,3,2,4,5,6,4,6,7,0,1,5,0,5,4,3,7,6,3,6,2,0,4,7,0,7,3,1,2,6,1,6,5};

    @Test void exactCutTunnelMissesWhereConvexContactHullHits(){
        assumeTrue(NativeGeometry.available(),NativeGeometry.status());
        try(var solid=SolidGeometry.mesh(V,T);var world=new PhysXBackend().createWorld(WorldSettings.defaults())){
            solid.cutTunnel(new Vector3(-.5,0,0),new Vector3(.5,0,0),.03,.09,24);
            var mesh=solid.snapshot();
            world.addBody(new BodyDefinition(BodyType.DYNAMIC,Vector3.ZERO,Rotation.IDENTITY,List.of(),List.of(),
                    List.of(new ConvexMeshCollider("fragment",PhysicsMaterial.DEFAULT,mesh.vertices())),SurfaceMaterial.DEFAULT,1));
            world.advance(1.0/60);
            assertTrue(world.raycast(new Vector3(-1,0,0),new Vector3(1,0,0)).isPresent(),"Convex contact hull intentionally fills the tunnel");
            try(var geometry=FrozenGeometry.mesh(mesh.vertices(),mesh.triangles())){
                assertTrue(geometry.raycast(new Vector3(-1,0,0),new Vector3(1,0,0),2).isEmpty(),"The actual material tunnel stays open");
                var intact=geometry.raycast(new Vector3(-1,.3,0),new Vector3(1,0,0),2).orElseThrow();
                assertEquals(.5,intact.distance(),1e-6);assertEquals(-.5,intact.position().x(),1e-6);assertEquals(-1,intact.normal().x(),1e-6);
                var interior=geometry.raycast(Vector3.ZERO,new Vector3(0,1,0),2).orElseThrow();
                assertTrue(interior.distance()>.03&&interior.distance()<.1);assertTrue(interior.normal().y()<-.9);
            }
            assertEquals(0,world.stats().nativeErrors());
        }
    }

    @Test void closestFrontFacesReturnLocalContactsInBatchesAndRejectInvalidQueries(){
        var geometry=FrozenGeometry.mesh(V,T);
        try{
            var contacts=geometry.raycasts(new double[]{-1,0,0,1,0,0,2, 1,0,0,-1,0,0,2, -1,2,0,1,0,0,2});
            assertEquals(3,contacts.size());assertEquals(.5,contacts.get(0).orElseThrow().distance(),1e-7);
            assertEquals(new Vector3(-1,0,0),contacts.get(0).orElseThrow().normal());
            assertEquals(new Vector3(1,0,0),contacts.get(1).orElseThrow().normal());assertTrue(contacts.get(2).isEmpty());
            assertTrue(geometry.raycast(Vector3.ZERO,new Vector3(1,0,0),2).isEmpty(),"Outgoing faces are excluded");
            assertTrue(geometry.raycast(new Vector3(-1,0,0),new Vector3(1,0,0),.49).isEmpty());
            assertEquals(.5,geometry.raycast(new Vector3(-1,0,0),new Vector3(1,0,0),.5).orElseThrow().distance(),1e-7);
            assertEquals(List.of(),geometry.raycasts(new double[0]));
            assertThrows(IllegalArgumentException.class,()->geometry.raycasts(null));
            assertThrows(IllegalArgumentException.class,()->geometry.raycasts(new double[8]));
            assertThrows(IllegalArgumentException.class,()->geometry.raycasts(new double[8193*7]));
            assertThrows(IllegalArgumentException.class,()->geometry.raycast(Vector3.ZERO,new Vector3(2,0,0),2));
            assertThrows(IllegalArgumentException.class,()->geometry.raycast(Vector3.ZERO,new Vector3(1,0,0),65));
            assertThrows(IllegalArgumentException.class,()->geometry.raycast(new Vector3(1000001,0,0),new Vector3(1,0,0),2));
            assertThrows(IllegalArgumentException.class,()->geometry.raycasts(new double[]{0,0,0,1,0,0,Double.NaN}));
        }finally{geometry.close();}
        assertThrows(IllegalStateException.class,()->geometry.raycast(Vector3.ZERO,new Vector3(1,0,0),2));
        try(var boxes=FrozenGeometry.boxes(new float[]{0,0,0,1,1,1})){
            assertThrows(IllegalStateException.class,()->boxes.raycast(new Vector3(-1,.5,.5),new Vector3(1,0,0),2));
        }
    }
}
