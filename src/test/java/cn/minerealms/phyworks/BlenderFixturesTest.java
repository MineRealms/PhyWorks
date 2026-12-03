package cn.minerealms.phyworks;

import cn.minerealms.assimploader.collision.*;
import cn.minerealms.assimploader.core.*;
import cn.minerealms.phyworks.geometry.*;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class BlenderFixturesTest {
    @Test void allFiveBlenderExportsHaveClosedSolidsAndPreserveNamedMaterialRegions()throws Exception{
        Path root=Path.of(System.getProperty("phyworks.fixtureDir"));
        for(String name:new String[]{"wood_column","concrete_column","steel_plate","can","window"}){
            Path model=root.resolve("data/assimpshowcase/assimp_collision_models/showcase/physics_"+name+".glb");
            var scene=new AssimpModelLoader().loadModel(model,ModelImportMode.DYNAMIC);
            var definition=MeshCollisionProfile.fromJson(net.minecraft.resources.ResourceLocation.tryParse("assimpshowcase:showcase/physics_"+name),
                    JsonParser.parseString(Files.readString(root.resolve("data/assimpshowcase/assimp_mesh_collisions/showcase/physics_"+name+".json"))).getAsJsonObject()).definition();
            var meshes=MeshCollisionFitter.physicsMeshes(scene,definition);assertEquals(name.equals("window")?5:1,meshes.size(),name);
            for(var mesh:meshes){assertFalse(mesh.mesh().equals("Cube"),"Default Blender scene leaked into fixture");
                try(var solid=SolidGeometry.mesh(mesh.vertices(),mesh.triangles())){assertTrue(solid.volumeM3()>1e-6,name+"/"+mesh.mesh());}
            }
            if(name.equals("window"))assertEquals(4,meshes.stream().filter(m->m.surface().equals("phyworks:steel")).count());
            if(name.equals("wood_column")){
                var mesh=meshes.get(0);assertEquals("Wood_Column",mesh.mesh());float[] vertices=mesh.vertices();float top=-100;
                for(int i=1;i<vertices.length;i+=3)top=Math.max(top,vertices[i]);assertEquals(2.4,top,1e-5);
                assertTrue(mesh.texCoords().length>0,"Wood grain UVs missing");
            }
        }
    }
}
