package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.Vector3;
import cn.minerealms.phyworks.geometry.FrozenGeometry;
import cn.minerealms.phyworks.geometry.NativeGeometry;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrozenGeometryTest {
    @Test void compoundUnionsTouchingCubesWithoutFillingGapsAndSupportsBatches() {
        if (System.getProperty("os.name").startsWith("Windows")&&!Boolean.getBoolean("phyworks.geometry.java"))
            assertTrue(NativeGeometry.available(),NativeGeometry.status());
        float[] bounds=new float[40*6];
        for(int i=0;i<40;i++) {int p=i*6;bounds[p]=i;bounds[p+1]=0;bounds[p+2]=0;bounds[p+3]=i+1;bounds[p+4]=1;bounds[p+5]=1;}
        try(var geometry=FrozenGeometry.boxes(bounds)) {
            for(int i=0;i<39;i++)assertEquals(40-i-.001,geometry.exit(new Vector3(i+.001,.5,.5),new Vector3(1,0,0),64),1e-6);
            assertArrayEquals(new double[]{39.999,39.999},geometry.exits(new double[]{.001,.5,.5,1,0,0,64,39.999,.5,.5,-1,0,0,64}),1e-6);
            assertEquals(Double.POSITIVE_INFINITY,geometry.exit(new Vector3(.001,.5,.5),new Vector3(1,0,0),4));
            assertThrows(IllegalArgumentException.class,()->geometry.exits(new double[]{0,0,0,0,0,0,4}));
        }
        var geometry=FrozenGeometry.boxes(new float[]{0,0,0,1,1,1,2,0,0,3,1,1});
        assertEquals(.999,geometry.exit(new Vector3(.001,.5,.5),new Vector3(1,0,0),4),1e-6);
        geometry.close();geometry.close();
        assertThrows(IllegalStateException.class,()->geometry.exit(Vector3.ZERO,new Vector3(1,0,0),4));
    }

    @Test void triangleBvhFindsOutgoingFacesAcrossBothDirections() {
        float[] vertices=new float[30*9];int[] indices=new int[30*3];
        for(int i=0;i<30;i++) {
            int p=i*9;vertices[p]=vertices[p+3]=vertices[p+6]=i;
            vertices[p+4]=1;vertices[p+8]=1;
            indices[i*3]=i*3;indices[i*3+1]=i*3+1;indices[i*3+2]=i*3+2;
        }
        try(var mesh=FrozenGeometry.mesh(vertices,indices)) {
            for(int i=0;i<29;i++)assertEquals(.999,mesh.exit(new Vector3(i+.001,.2,.2),new Vector3(1,0,0),4),1e-6);
            assertEquals(Double.POSITIVE_INFINITY,mesh.exit(new Vector3(.001,2,2),new Vector3(1,0,0),4));
            assertEquals(Double.POSITIVE_INFINITY,mesh.exit(new Vector3(.001,.2,.2),new Vector3(-1,0,0),4));
        }
        assertThrows(IllegalArgumentException.class,()->FrozenGeometry.mesh(new float[]{0,0,0,1,0,0,0,1,0},new int[]{0,1,99}));
    }
}
