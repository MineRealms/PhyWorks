package cn.minerealms.phyworks;

import cn.minerealms.assimploader.collision.*;
import cn.minerealms.assimploader.core.AssimpModelLoader;
import cn.minerealms.assimploader.core.ModelImportMode;
import cn.minerealms.phyworks.compat.assimploader.PhysicsGeometryExport;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class PhysicsGeometryExportTest {
    @TempDir Path directory;
    @Test void exportedSourceRoundTripsThroughAssimpWithBasisAndSurfaceSelectors() throws Exception {
        float[] vertices={1,2,3,2,2,3,1,3,3};int[] indices={0,1,2};
        var original=new MeshCollisionPhysicsMesh("glass_panel","window","Glass","phyworks:glass",vertices,indices);
        var files=PhysicsGeometryExport.gltf(List.of(original),"fixture");
        for(var entry:files.entrySet())Files.write(directory.resolve(entry.getKey()),entry.getValue());
        var scene=new AssimpModelLoader().loadModel(directory.resolve("fixture.gltf"),ModelImportMode.DYNAMIC);
        var definition=MeshCollisionDefinition.fromJson(JsonParser.parseString("""
                {"meshIncludes":["glass_panel"],"physicsMode":"MESH",
                 "materialRules":[{"mesh":"glass_panel","sourceMaterial":"Glass","surface":"phyworks:glass"}]}
                """).getAsJsonObject());
        var parts=MeshCollisionFitter.physicsMeshes(scene,definition);
        assertEquals(1,parts.size());var part=parts.get(0);
        assertEquals("glass_panel",part.mesh());assertEquals("Glass",part.sourceMaterial());assertEquals("phyworks:glass",part.surface());
        float[] actual=part.vertices();int[] faces=part.triangles();
        for(int i=0;i<indices.length;i++)for(int a=0;a<3;a++)assertEquals(vertices[indices[i]*3+a],actual[faces[i]*3+a],1e-6f);
    }
}
