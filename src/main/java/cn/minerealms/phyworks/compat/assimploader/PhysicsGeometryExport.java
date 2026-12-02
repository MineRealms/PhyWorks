package cn.minerealms.phyworks.compat.assimploader;

import cn.minerealms.assimploader.collision.MeshCollisionPhysicsMesh;
import com.google.gson.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Minimal static glTF source, independent of the original model's textures and side files. */
public final class PhysicsGeometryExport {
    public static Map<String, byte[]> gltf(List<MeshCollisionPhysicsMesh> parts, String stem) {
        long count = parts.stream().mapToLong(part -> 12L * (part.vertexCount() + part.triangleCount())).sum();
        if (parts.isEmpty() || count > 64L * 1024 * 1024) throw new IllegalArgumentException("Collision export exceeds 64 MiB");
        ByteBuffer binary = ByteBuffer.allocate(Math.toIntExact(count)).order(ByteOrder.LITTLE_ENDIAN);
        JsonObject root = new JsonObject();
        JsonObject asset = new JsonObject(); asset.addProperty("version", "2.0"); asset.addProperty("generator", "PhyWorks"); root.add("asset", asset);
        JsonArray nodes = new JsonArray(), meshes = new JsonArray(), materials = new JsonArray();
        JsonArray views = new JsonArray(), accessors = new JsonArray(), sceneNodes = new JsonArray();
        for (var part : parts) {
            float[] vertices = part.vertices(); int[] indices = part.triangles();
            int positionOffset = binary.position();
            float[] min = {Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY};
            float[] max = {Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY};
            // glTF is right-handed; the imported physics asset is in Minecraft's reflected basis.
            for (int i = 0; i < vertices.length; i++) {
                float value = i % 3 == 2 ? -vertices[i] : vertices[i];
                binary.putFloat(value); min[i%3]=Math.min(min[i%3],value); max[i%3]=Math.max(max[i%3],value);
            }
            int positionView = views.size(); views.add(view(positionOffset, vertices.length * 4, 34962));
            JsonObject positions = accessor(positionView, 5126, part.vertexCount(), "VEC3");
            positions.add("min", new Gson().toJsonTree(min)); positions.add("max", new Gson().toJsonTree(max));
            int positionAccessor = accessors.size(); accessors.add(positions);
            int indexOffset = binary.position();
            for (int i=0;i<indices.length;i+=3) { binary.putInt(indices[i]); binary.putInt(indices[i+2]); binary.putInt(indices[i+1]); }
            int indexView = views.size(); views.add(view(indexOffset, indices.length * 4, 34963));
            int indexAccessor = accessors.size(); accessors.add(accessor(indexView, 5125, indices.length, "SCALAR"));
            JsonObject attributes = new JsonObject(); attributes.addProperty("POSITION", positionAccessor);
            JsonObject primitive = new JsonObject(); primitive.add("attributes", attributes); primitive.addProperty("indices", indexAccessor);
            primitive.addProperty("material", materials.size()); primitive.addProperty("mode", 4);
            JsonObject material = new JsonObject(); material.addProperty("name", part.sourceMaterial()); materials.add(material);
            JsonArray primitives = new JsonArray(); primitives.add(primitive);
            JsonObject mesh = new JsonObject(); mesh.addProperty("name", part.mesh()); mesh.add("primitives", primitives);
            JsonObject node = new JsonObject(); node.addProperty("name", part.node()); node.addProperty("mesh", meshes.size());
            sceneNodes.add(nodes.size()); nodes.add(node); meshes.add(mesh);
        }
        String filename=stem.substring(stem.lastIndexOf('/')+1);
        JsonObject buffer = new JsonObject(); buffer.addProperty("uri", filename + ".bin"); buffer.addProperty("byteLength", binary.position());
        JsonArray buffers = new JsonArray(); buffers.add(buffer);
        JsonObject scene = new JsonObject(); scene.add("nodes", sceneNodes); JsonArray scenes = new JsonArray(); scenes.add(scene);
        root.add("nodes", nodes); root.add("meshes", meshes); root.add("materials", materials);
        root.add("bufferViews", views); root.add("accessors", accessors); root.add("buffers", buffers); root.add("scenes", scenes); root.addProperty("scene", 0);
        return Map.of(stem + ".gltf", root.toString().getBytes(StandardCharsets.UTF_8), stem + ".bin", binary.array());
    }

    private static JsonObject view(int offset,int length,int target) {
        JsonObject value=new JsonObject();value.addProperty("buffer",0);value.addProperty("byteOffset",offset);
        value.addProperty("byteLength",length);value.addProperty("target",target);return value;
    }
    private static JsonObject accessor(int view,int component,int count,String type) {
        JsonObject value=new JsonObject();value.addProperty("bufferView",view);value.addProperty("componentType",component);
        value.addProperty("count",count);value.addProperty("type",type);return value;
    }
    private PhysicsGeometryExport() { }
}
