package cn.minerealms.phyworks.geometry;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.backend.physx.PhysXBackend;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ConservativeConvexPointsTest {
    @Test void smallCloudIsOnlyTranslatedWithoutMutatingItsSource(){
        float[] source={1,2,3,3,2,3,1,4,3,1,2,5};float[] copy=source.clone();
        float[] result=ConservativeConvexPoints.centered(source,new Vector3(1,2,3));
        assertArrayEquals(new float[]{0,0,0,2,0,0,0,2,0,0,0,2},result);
        assertArrayEquals(copy,source);result[0]=99;assertArrayEquals(copy,source);
    }

    @Test void denseSurfaceCloudKeepsAxisExtremaAndConservativelyBoundsSupport(){
        float[] source=sphere(80,128,new Vector3(3,4,5));float[] copy=source.clone();
        Vector3 center=new Vector3(3,4,5);float[] result=ConservativeConvexPoints.centered(source,center);
        assertTrue(source.length>4096*3);assertTrue(result.length<=4096*3);
        assertArrayEquals(copy,source);assertArrayEquals(result,ConservativeConvexPoints.centered(source,center));
        double error=Math.sqrt(2*2+2*2+2*2)/15;
        var random=new Random(50);
        for(int i=0;i<128;i++){
            var direction=new Vector3(random.nextGaussian(),random.nextGaussian(),random.nextGaussian());direction=direction.scale(1/direction.length());
            double before=support(source,direction,center),after=support(result,direction,Vector3.ZERO);
            assertTrue(after+1e-6>=before,"The conservative hull must not shrink its support");
            assertTrue(after<=before+error+1e-6,"Excess support is bounded by the cell diagonal");
        }
        for(var direction:List.of(new Vector3(1,0,0),new Vector3(-1,0,0),new Vector3(0,1,0),new Vector3(0,-1,0),new Vector3(0,0,1),new Vector3(0,0,-1)))
            assertEquals(support(source,direction,center),support(result,direction,Vector3.ZERO),1e-6);
    }

    @Test void oversizedFragmentCooksIntoARealBodyAndRetainsItsMassAndCoordinateOrigin(){
        Vector3 center=new Vector3(3,4,5);float[] source=sphere(80,128,center);
        int[] triangles=sphereTriangles(80,128);double volume;
        try(var solid=SolidGeometry.mesh(source,triangles)){volume=solid.volumeM3();}
        var surface=new SurfaceMesh(source,triangles,null,null,null);
        var topology=new SolidGeometry.Mesh(source,triangles,volume);
        var fragment=new SupportFracture.Fragment(topology,surface,center,center,new Vector3(3,0,0));
        float[] simplified=SupportFracture.convexPoints(fragment);
        assertEquals(center,fragment.center());assertEquals(volume,fragment.topology().volumeM3(),0);
        assertEquals(center.x(),SupportFracture.center(topology).x(),1e-6);
        assertEquals(center.y(),SupportFracture.center(topology).y(),1e-6);
        assertEquals(center.z(),SupportFracture.center(topology).z(),1e-6);
        assertArrayEquals(source,fragment.surface().vertices());assertTrue(simplified.length<=4096*3);
        try(var world=new PhysXBackend().createWorld(WorldSettings.defaults())){
            world.addBody(BodyDefinition.box(BodyType.STATIC,new Vector3(0,-.5,0),new Vector3(20,.5,20),1));
            var origin=new Vector3(0,3,0);
            var body=world.addBody(new BodyDefinition(BodyType.DYNAMIC,origin,Rotation.IDENTITY,List.of(),List.of(),
                    List.of(new ConvexMeshCollider("dense",PhysicsMaterial.DEFAULT,simplified)),SurfaceMaterial.DEFAULT,3));
            assertTrue(origin.subtract(world.state(body).position()).length()<1e-9);
            world.impulse(body,new Vector3(3,0,0));world.advance(1.0/60);
            assertEquals(1,world.state(body).velocity().x(),.002,"Impulse / exact supplied mass, allowing one damped step");
            for(int i=0;i<200;i++)world.advance(1.0/60);
            assertTrue(world.state(body).position().y()<1.2);assertTrue(world.state(body).position().y()>.8);
            assertEquals(0,world.stats().nativeErrors());
        }
    }

    private static float[] sphere(int latitudes,int longitudes,Vector3 center){
        float[] points=new float[(latitudes+1)*longitudes*3];int output=0;
        for(int latitude=0;latitude<=latitudes;latitude++)for(int longitude=0;longitude<longitudes;longitude++){
            double phi=Math.PI*latitude/latitudes,theta=2*Math.PI*longitude/longitudes;
            points[output++]=(float)(center.x()+Math.sin(phi)*Math.cos(theta));
            points[output++]=(float)(center.y()+Math.cos(phi));
            points[output++]=(float)(center.z()+Math.sin(phi)*Math.sin(theta));
        }return points;
    }
    private static int[] sphereTriangles(int latitudes,int longitudes){
        int[] triangles=new int[longitudes*(latitudes-1)*6];int output=0;
        for(int latitude=0;latitude<latitudes;latitude++)for(int longitude=0;longitude<longitudes;longitude++){
            int a=latitude*longitudes+longitude,b=(latitude+1)*longitudes+longitude;
            int c=(latitude+1)*longitudes+(longitude+1)%longitudes,d=latitude*longitudes+(longitude+1)%longitudes;
            if(latitude<latitudes-1){triangles[output++]=a;triangles[output++]=c;triangles[output++]=b;}
            if(latitude>0){triangles[output++]=a;triangles[output++]=d;triangles[output++]=c;}
        }return triangles;
    }
    private static double support(float[] points,Vector3 direction,Vector3 center){
        double support=Double.NEGATIVE_INFINITY;
        for(int i=0;i<points.length;i+=3)support=Math.max(support,(points[i]-center.x())*direction.x()+(points[i+1]-center.y())*direction.y()+(points[i+2]-center.z())*direction.z());
        return support;
    }
}
