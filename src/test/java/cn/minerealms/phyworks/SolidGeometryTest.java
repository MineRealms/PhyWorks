package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.Vector3;
import cn.minerealms.phyworks.geometry.FrozenGeometry;
import cn.minerealms.phyworks.geometry.NativeGeometry;
import cn.minerealms.phyworks.geometry.SolidGeometry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class SolidGeometryTest {
    private static final float[] CUBE = {-.5f,-.5f,-.5f, .5f,-.5f,-.5f, .5f,.5f,-.5f, -.5f,.5f,-.5f,
            -.5f,-.5f,.5f, .5f,-.5f,.5f, .5f,.5f,.5f, -.5f,.5f,.5f};
    private static final int[] FACES = {0,2,1,0,3,2,4,5,6,4,6,7,0,1,5,0,5,4,3,7,6,3,6,2,0,4,7,0,7,3,1,2,6,1,6,5};

    @Test void nativeTunnelCreatesRealOpeningAndClosedFragments() {
        assumeTrue(NativeGeometry.available(), NativeGeometry.status());
        try (SolidGeometry solid = SolidGeometry.mesh(CUBE, FACES)) {
            assertEquals(1, solid.volumeM3(), 1e-6);
            double volume = solid.cutTunnel(new Vector3(-.5,0,0), new Vector3(.5,0,0), .02, .08, 24);
            assertTrue(volume > .95 && volume < 1);
            var mesh = solid.snapshot();
            try (FrozenGeometry query = FrozenGeometry.mesh(mesh.vertices(), mesh.triangles())) {
                assertTrue(Double.isInfinite(query.exit(new Vector3(-.6,0,0), new Vector3(1,0,0), 2)));
                assertTrue(Double.isFinite(query.exit(new Vector3(-.49,.3,0), new Vector3(1,0,0), 2)));
            }
            var pieces = solid.splitByPlane(new Vector3(0,1,0), 0);
            try (SolidGeometry top = pieces.get(0); SolidGeometry bottom = pieces.get(1)) {
                assertEquals(volume, top.volumeM3() + bottom.volumeM3(), 1e-6);
                for (var fragment : pieces) {
                    var snapshot = fragment.snapshot();
                    try (SolidGeometry rebuilt = SolidGeometry.mesh(snapshot.vertices(), snapshot.triangles())) {
                        assertEquals(fragment.volumeM3(), rebuilt.volumeM3(), 1e-6);
                    }
                }
            }
            assertThrows(IllegalArgumentException.class,
                    () -> solid.cutTunnel(Vector3.ZERO, Vector3.ZERO, .01, .02, 24));
            assertEquals(volume, solid.volumeM3(), 1e-9);
        }
    }

    @Test void openSurfaceFailsWithoutProducingNativeHandle() {
        assumeTrue(NativeGeometry.available(), NativeGeometry.status());
        assertThrows(IllegalArgumentException.class, () -> SolidGeometry.mesh(new float[]{0,0,0,1,0,0,0,1,0}, new int[]{0,1,2}));
        SolidGeometry solid = SolidGeometry.mesh(CUBE, FACES);
        solid.close();
        solid.close();
        assertThrows(IllegalStateException.class, solid::snapshot);
    }
}
