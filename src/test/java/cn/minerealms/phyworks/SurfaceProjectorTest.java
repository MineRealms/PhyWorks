package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.Vector3;
import cn.minerealms.phyworks.geometry.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class SurfaceProjectorTest {
    @Test void repeatedCrossingTunnelsDoNotStretchRenderPositionsBeyondTheSolid() {
        assumeTrue(NativeGeometry.available(), NativeGeometry.status());
        float[] points={-.5f,-.5f,-.5f,.5f,-.5f,-.5f,.5f,.5f,-.5f,-.5f,.5f,-.5f,
                -.5f,-.5f,.5f,.5f,-.5f,.5f,.5f,.5f,.5f,-.5f,.5f,.5f};
        int[] faces={0,2,1,0,3,2,4,5,6,4,6,7,0,1,5,0,5,4,3,7,6,3,6,2,0,4,7,0,7,3,1,2,6,1,6,5};
        try(var solid=SolidGeometry.mesh(points,faces);var projector=new SurfaceProjector(new SurfaceMesh(points,faces,null,null,null))){
            for(int shot=0;shot<48;shot++){
                double y=-.35+(shot/8)*.14,z=-.35+(shot%8)*.1;
                solid.cutTunnel(new Vector3(-.5,y,z),new Vector3(.5,y+.04,z+.03),.018,.035,16);
            }
            var topology=solid.snapshot();var surface=projector.transfer(topology);
            float[] original=topology.vertices(),rendered=surface.vertices();int[] indices=topology.triangles();
            assertTrue(topology.triangleCount()>1000,"Exercise the accumulated high-detail render path");
            assertEquals(indices.length*3,rendered.length);
            for(int corner=0;corner<indices.length;corner++)for(int axis=0;axis<3;axis++){
                float coordinate=rendered[corner*3+axis];
                assertEquals(original[indices[corner]*3+axis],coordinate,0,"Projection must preserve each CSG triangle corner");
                assertTrue(coordinate>=-.50001f&&coordinate<=.50001f,"A subtractive cut cannot extend source bounds");
            }
            try(var rebuilt=SolidGeometry.mesh(rendered,surface.triangles())){
                assertEquals(topology.volumeM3(),rebuilt.volumeM3(),1e-6,"Projected render soup remains the same closed solid");
            }
        }
    }

    @Test void cutInteriorUsesNearestSourceUvAndGeometricNormalsAndRoundtripsAsSolid() {
        assumeTrue(NativeGeometry.available(), NativeGeometry.status());
        float[] points = {-.5f,-.5f,-.5f,.5f,-.5f,-.5f,.5f,.5f,-.5f,-.5f,.5f,-.5f,
                -.5f,-.5f,.5f,.5f,-.5f,.5f,.5f,.5f,.5f,-.5f,.5f,.5f};
        int[] faces = {0,2,1,0,3,2,4,5,6,4,6,7,0,1,5,0,5,4,3,7,6,3,6,2,0,4,7,0,7,3,1,2,6,1,6,5};
        float[] uv = new float[16], colors = new float[32];
        for (int i=0;i<8;i++) {
            uv[i*2]=points[i*3+1]+.5f; uv[i*2+1]=points[i*3+2]+.5f;
            colors[i*4]=.2f; colors[i*4+1]=.4f; colors[i*4+2]=.6f; colors[i*4+3]=1;
        }
        var source = new SurfaceMesh(points, faces, null, uv, colors);
        try (var solid = SolidGeometry.mesh(points, faces); var projector = new SurfaceProjector(source)) {
            solid.cutTunnel(new Vector3(-.5,0,0),new Vector3(.5,0,0),.03,.09,24);
            var transferred = projector.transfer(solid.snapshot());
            float[] vertices=transferred.vertices(), normals=transferred.normals(), mapped=transferred.texCoords();
            float[] tint=transferred.colors();
            int interior=0, exterior=0;
            for(int i=0;i<vertices.length/3;i++) {
                double x=vertices[i*3],y=vertices[i*3+1],z=vertices[i*3+2];
                assertEquals(1,Math.sqrt(normals[i*3]*normals[i*3]+normals[i*3+1]*normals[i*3+1]+normals[i*3+2]*normals[i*3+2]),1e-5);
                assertTrue(mapped[i*2]>=-1e-5 && mapped[i*2]<=1.00001);
                assertTrue(mapped[i*2+1]>=-1e-5 && mapped[i*2+1]<=1.00001);
                assertEquals(.2,tint[i*4],1e-6); assertEquals(1,tint[i*4+3],1e-6);
                if(Math.abs(normals[i*3])<.2 && Math.abs(y)<.2 && Math.abs(z)<.2) {
                    interior++;
                    assertTrue(normals[i*3+1]*y+normals[i*3+2]*z < 0,"Interior normals must face into the hole");
                } else if(Math.abs(x)>.4999) {
                    exterior++;
                    assertEquals(y+.5,mapped[i*2],1e-5); assertEquals(z+.5,mapped[i*2+1],1e-5);
                }
            }
            assertTrue(interior>0); assertTrue(exterior>0);
            try(var rebuilt=SolidGeometry.mesh(vertices,transferred.triangles())) {
                assertEquals(solid.volumeM3(),rebuilt.volumeM3(),1e-6);
            }
            var copy=transferred.vertices();copy[0]=99;assertNotEquals(99,transferred.vertices()[0]);
        }
    }

    @Test void invalidAttributesAndUseAfterCloseAreRejected() {
        assertThrows(IllegalArgumentException.class,()->new SurfaceMesh(new float[]{0,0,0,1,0,0,0,1,0},new int[]{0,1,2},null,new float[]{0},null));
        assumeTrue(NativeGeometry.available(), NativeGeometry.status());
        var mesh=new SurfaceMesh(new float[]{0,0,0,1,0,0,0,1,0},new int[]{0,1,2},null,null,null);
        var projector=new SurfaceProjector(mesh);projector.close();projector.close();
        assertThrows(IllegalStateException.class,()->projector.transfer(new SolidGeometry.Mesh(mesh.vertices(),mesh.triangles(),0)));
    }
}
