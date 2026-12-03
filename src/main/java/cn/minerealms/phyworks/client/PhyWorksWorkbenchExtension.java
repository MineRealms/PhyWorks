package cn.minerealms.phyworks.client;

import cn.minerealms.assimploader.collision.MeshCollisionDefinition;
import cn.minerealms.assimploader.collision.MeshCollisionFitter;
import cn.minerealms.assimploader.collision.MeshCollisionPhysicsMesh;
import cn.minerealms.assimploader.model.AssimpScene;
import cn.minerealms.assimploader.workbench.client.WorkbenchExtensions;
import cn.minerealms.assimploader.workbench.client.WorkbenchExtensions.Panel;
import cn.minerealms.assimploader.workbench.client.WorkbenchExtensions.Inspector;
import cn.minerealms.assimploader.workbench.client.WorkbenchExtensions.Overlay;
import cn.minerealms.assimploader.workbench.client.WorkbenchExtensions.ExportOption;
import cn.minerealms.assimploader.workbench.client.ModelWorkbenchScreen;
import cn.minerealms.phyworks.api.PhysicsMaterial;
import cn.minerealms.phyworks.ballistics.*;
import cn.minerealms.phyworks.compat.assimploader.PhysicsGeometryExport;
import cn.minerealms.phyworks.minecraft.BallisticsData;
import cn.minerealms.phyworks.minecraft.PhysicsMaterials;
import cn.minerealms.phyworks.minecraft.DestructionProfiles;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** LookDev authoring for collision, material, ballistic, and cached debug geometry. */
public final class PhyWorksWorkbenchExtension implements WorkbenchExtensions.Extension {
    private static final String KEY = "phyworks";
    private static final ThreadPoolExecutor PREVIEW = new ThreadPoolExecutor(1,1,30,TimeUnit.SECONDS,new ArrayBlockingQueue<>(2),r -> {
        Thread thread = new Thread(r, "PhyWorks-lookdev"); thread.setDaemon(true); return thread;
    },new ThreadPoolExecutor.AbortPolicy());
    private static boolean registered;
    private static String selectedMaterial = "";
    private static final int[] COLORS = {0xff54d5bd, 0xffffca6b, 0xff79aaff, 0xffff8394};

    private record DebugCache(AssimpScene scene, String fingerprint, MeshCollisionDefinition.PhysicsMode mode,
                              List<float[]> vertices, List<int[]> indices, List<float[]> boxes) { }
    private static volatile DebugCache debugCache;
    private static volatile Prepared prepared;
    private static Object overlaySession;
    private static long overlayRevision=-1;
    private static boolean overlayEnabled;
    private static int overlayBudget;
    private static String overlayFingerprint="";
    private record Prepared(AssimpScene scene, JsonObject config, Map<String,byte[]> files) { }

    public static void register() {
        if (registered) return;
        registered = true;
        cn.minerealms.assimploader.workbench.client.WorkbenchExtensions.register(new PhyWorksWorkbenchExtension());
        PhyWorksWorkspace.register();
    }

    @Override public String id() { return KEY; }
    @Override public String title() { return "PhyWorks"; }
    @Override public boolean supports(WorkbenchExtensions.Context context) { return context != null && context.scene() != null; }
    @Override public Screen open(WorkbenchExtensions.Context context) { return context.parent(); }
    @Override public cn.minerealms.assimploader.client.ui.WorkbenchPageRegistry.Key navigationPage(){return PhyWorksWorkspace.COLLISION;}

    @Override public List<Panel> panels(WorkbenchExtensions.Context context) {
        return List.of(new CollisionPanel(), new MaterialPanel(), new BallisticsPanel(), new DestructionPanel(), new DebugPanel());
    }

    @Override public List<ExportOption> exportOptions(WorkbenchExtensions.Context context) {
        if(!context.session().document().extensions().has(KEY))return List.of();
        return List.of(new ExportOption("phyworks:collision", "Collision profile and geometry", true),
                new ExportOption("phyworks:materials", "Physical materials", true),
                new ExportOption("phyworks:ballistics", "Ballistics settings", true),
                new ExportOption("phyworks:destruction", "Mesh destruction policy", true));
    }

    @Override public Map<String, byte[]> packageFiles(WorkbenchExtensions.Context context, Set<String> selected) {
        if(!context.session().document().extensions().has(KEY))return Map.of();
        Prepared ready=prepared;
        if(ready==null||ready.scene()!=context.scene()||!ready.config().equals(config(context)))
            throw new IllegalStateException("Physics export was not prepared for this project");
        Map<String,byte[]> result=new LinkedHashMap<>();
        result.put("extensions/phyworks/datapack/",new byte[0]);
        ready.files().forEach((path,bytes)->{
            boolean collision=path.contains("/assimp_mesh_collisions/")||path.contains("/assimp_collision_models/");
            boolean materials=path.contains("/phyworks_materials/");
            boolean ballistics=path.contains("/phyworks_ballistics/");
            boolean destruction=path.contains("/phyworks_destruction/");
            if(collision&&selected.contains("phyworks:collision")||materials&&selected.contains("phyworks:materials")
                    ||ballistics&&selected.contains("phyworks:ballistics")||destruction&&selected.contains("phyworks:destruction")||path.equals("pack.mcmeta"))
                result.put("extensions/phyworks/datapack/"+path,bytes);
        });
        return result;
    }

    @Override public CompletableFuture<Void> prepareExportAsync(WorkbenchExtensions.Context context) {
        if(!context.session().document().extensions().has(KEY))return CompletableFuture.completedFuture(null);
        if(prepared!=null&&prepared.scene()==context.scene()&&prepared.config().equals(config(context)))return CompletableFuture.completedFuture(null);
        var snapshot=new WorkbenchExtensions.Context(context.scene(),
                new cn.minerealms.assimploader.workbench.model.WorkbenchSession(context.session().document()),context.parent());
        var result=new CompletableFuture<Void>();
        CompletableFuture.supplyAsync(()->new Prepared(snapshot.scene(),config(snapshot),buildFiles(snapshot)),PREVIEW)
                .whenComplete((value,error)->Minecraft.getInstance().execute(()->{
                    if(error==null){prepared=value;result.complete(null);}else result.completeExceptionally(error);
                }));
        return result;
    }

    private static Map<String, byte[]> buildFiles(WorkbenchExtensions.Context context) {
        JsonObject data = config(context);
        Map<String, byte[]> files = new LinkedHashMap<>();
        String profile = profileId(context, data);
        ResourceLocation id = resourceId(profile);
        {
            JsonObject definition = definition(data);
            var fit = MeshCollisionDefinition.fromJson(definition);
            definition.addProperty("model", id.getNamespace()+":assimp_collision_models/" + id.getPath() + ".gltf");
            JsonObject resource = new JsonObject(); resource.addProperty("version", 1);
            for (var entry : definition.entrySet()) resource.add(entry.getKey(), entry.getValue());
            String profilePath = "data/" + id.getNamespace() + "/assimp_mesh_collisions/" + id.getPath() + ".json";
            files.put(profilePath, resource.toString().getBytes(StandardCharsets.UTF_8));
            List<MeshCollisionPhysicsMesh> parts = MeshCollisionFitter.physicsMeshes(context.scene(), fit);
            if(!context.session().document().transform().equals(cn.minerealms.assimploader.workbench.model.ModelTransform.IDENTITY)
                    ||!context.session().document().nodes().isEmpty())
                throw new IllegalArgumentException("Bake model/node edits into the source before collision export");
            files.putAll(PhysicsGeometryExport.gltf(parts, "data/"+id.getNamespace()+"/assimp_collision_models/" + id.getPath()));
        }
        {
            JsonObject materials = data.getAsJsonObject("materials");
            if (materials != null) for (var entry : materials.entrySet()) {
                String key = entry.getKey(); ResourceLocation material = resourceId(key);
                PhysicsMaterials.parse(key,entry.getValue().getAsJsonObject());
                files.put("data/" + material.getNamespace() + "/phyworks_materials/" + material.getPath() + ".json",
                        entry.getValue().toString().getBytes(StandardCharsets.UTF_8));
            }
        }
        {
            JsonObject ballistic = data.getAsJsonObject("ballistics");
            if (ballistic != null) {
                JsonObject settings = ballistic.getAsJsonObject("settings");
                if (settings != null) {BallisticsData.parseSettings(settings);files.put("data/phyworks/phyworks_ballistics/settings.json",
                        settings.toString().getBytes(StandardCharsets.UTF_8));}
                for(var entry:projectiles(ballistic).entrySet()){
                    ResourceLocation ammoId=resourceId(entry.getKey());JsonObject projectile=entry.getValue().getAsJsonObject();
                    BallisticsData.parseAmmo(projectile);
                    files.put("data/"+ammoId.getNamespace()+"/phyworks_ballistics/"+ammoId.getPath()+".json",projectile.toString().getBytes(StandardCharsets.UTF_8));
                }
            }
        }
        if(data.has("destruction")){
            JsonObject destruction=data.getAsJsonObject("destruction");
            var policy=DestructionProfiles.parse(destruction);
            if(policy.enabled()&&mode(data)!=MeshCollisionDefinition.PhysicsMode.MESH)
                throw new IllegalArgumentException("Mesh destruction requires MESH physics mode");
            files.put("data/"+id.getNamespace()+"/phyworks_destruction/"+id.getPath()+".json",destruction.toString().getBytes(StandardCharsets.UTF_8));
        }
        JsonObject pack=new JsonObject(),meta=new JsonObject();
        //? if forge {
        meta.addProperty("pack_format",15);
        //?}
        //? if neoforge {
        /*meta.addProperty("pack_format",48);*///?}
        meta.addProperty("description","PhyWorks "+profile);pack.add("pack",meta);
        files.put("pack.mcmeta",pack.toString().getBytes(StandardCharsets.UTF_8));
        return Map.copyOf(files);
    }

    @Override public void overlay(WorkbenchExtensions.Context context, Overlay overlay) {
        if(overlaySession!=context.session()||overlayRevision!=context.session().revision()){
            JsonObject data=config(context);overlaySession=context.session();overlayRevision=context.session().revision();
            overlayEnabled=bool(data,"debugEnabled",false)&&bool(data,"drawCollision",false);
            overlayBudget=integer(data,"debugBudget",1024);overlayFingerprint=fingerprint(data);
        }
        if (!overlayEnabled) return;
        DebugCache preview = debugCache;
        if (preview == null || preview.scene() != context.scene() || !preview.fingerprint().equals(overlayFingerprint)) return;
        int budget = Math.max(12,Math.min(4096,overlayBudget));
        if (preview.mode() == MeshCollisionDefinition.PhysicsMode.MESH) {
            int remaining = Math.min(budget, 6000), part = 0;
            for (int p = 0; p < preview.vertices().size() && remaining > 0; p++) {
                float[] vertices = preview.vertices().get(p); int[] indices = preview.indices().get(p);
                int color = COLORS[part++ % COLORS.length];
                for (int i=0; i+2<indices.length && remaining>0; i+=3) {
                    line(overlay, vertices, indices[i], indices[i+1], color); remaining--;
                    if (remaining == 0) break;
                    line(overlay, vertices, indices[i+1], indices[i+2], color); remaining--;
                    if (remaining == 0) break;
                    line(overlay, vertices, indices[i+2], indices[i], color); remaining--;
                }
            }
        } else {
            int count = Math.min(budget/12, preview.boxes().size());
            for (int i=0;i<count;i++) drawBox(overlay, preview.boxes().get(i*preview.boxes().size()/count), COLORS[i % COLORS.length]);
        }
    }

    private static void line(Overlay overlay, float[] xyz, int a, int b, int color) {
        overlay.line(new Vector3f(xyz[a*3],xyz[a*3+1],xyz[a*3+2]),
                new Vector3f(xyz[b*3],xyz[b*3+1],xyz[b*3+2]), color);
    }
    private static void drawBox(Overlay overlay,float[] b,int color) {
        float[][] p={{b[0],b[1],b[2]},{b[3],b[1],b[2]},{b[0],b[4],b[2]},{b[3],b[4],b[2]},
                {b[0],b[1],b[5]},{b[3],b[1],b[5]},{b[0],b[4],b[5]},{b[3],b[4],b[5]}};
        int[][] e={{0,1},{0,2},{1,3},{2,3},{4,5},{4,6},{5,7},{6,7},{0,4},{1,5},{2,6},{3,7}};
        for(int[] edge:e) overlay.line(new Vector3f(p[edge[0]][0],p[edge[0]][1],p[edge[0]][2]),
                new Vector3f(p[edge[1]][0],p[edge[1]][1],p[edge[1]][2]),color);
    }

    private static final class CollisionPanel implements Panel {
        @Override public String id() { return "collision"; }
        @Override public String title() { return "Collision"; }
        @Override public void build(Inspector ui) {
            var context=ui.context(); JsonObject data=config(context);
            ui.label("Profile ID"); ui.text("namespace:path",profileId(context,data),value->edit(context,d->{d.addProperty("profile",value);return d;}));
            ui.select("Physics mode",List.of("CUBE","MESH"),mode(data).name(),value->edit(context,d->{d.addProperty("physicsMode",value);return d;}));
            ui.number("Cube size (blocks)",(float)number(data,"cubeSize",.125),value->edit(context,d->{d.addProperty("cubeSize",clamp(value,1f/64,1));return d;}));
            ui.select("Surface fill",List.of("SOLID","SURFACE"),string(data,"fill","SOLID"),value->edit(context,d->{d.addProperty("fill",value);return d;}));
            ui.number("Max boxes",integer(data,"maxBoxes",4096),value->edit(context,d->{d.addProperty("maxBoxes",Math.max(1,Math.min(4096,value.intValue())));return d;}));
            ui.number("Vertex budget",integer(data,"maxVertices",250000),value->edit(context,d->{d.addProperty("maxVertices",Math.max(3,Math.min(2000000,value.intValue())));return d;}));
            ui.number("Voxel budget",integer(data,"maxVoxels",1000000),value->edit(context,d->{d.addProperty("maxVoxels",Math.max(64,Math.min(4000000,value.intValue())));return d;}));
            ui.toggle("Merge adjacent boxes",()->bool(data,"mergeBoxes",false),()->edit(context,d->{d.addProperty("mergeBoxes",!bool(d,"mergeBoxes",false));return d;}));
            ui.text("Mesh includes (comma globs)",string(data,"meshIncludes","*"),value->edit(context,d->{strings(d,"meshIncludes",value);return d;}));
            ui.text("Mesh excludes (comma globs)",string(data,"meshExcludes",""),value->edit(context,d->{strings(d,"meshExcludes",value);return d;}));
            ui.text("Node includes (comma globs)",string(data,"nodeIncludes",""),value->edit(context,d->{strings(d,"nodeIncludes",value);return d;}));
            ui.text("Node excludes (comma globs)",string(data,"nodeExcludes",""),value->edit(context,d->{strings(d,"nodeExcludes",value);return d;}));
            String selector=string(data,"surfaceSelector","MESH");
            ui.select("Assignment target",List.of("MESH","SOURCE_MATERIAL"),selector,value->edit(context,d->{d.addProperty("surfaceSelector",value);return d;}));
            List<String> sources=selector.equals("MESH")?meshNames(context.scene()):materials(context.scene());if(!sources.contains(selectedMaterial))selectedMaterial=sources.get(0);
            ui.select(selector.equals("MESH")?"Mesh":"Source material",sources,selectedMaterial,
                    value->selectedMaterial=value);
            String target=(selector.equals("MESH")?"mesh/":"material/")+selectedMaterial;
            if(selector.equals("MESH")){
                JsonObject sizes=data.has("meshSizes")?data.getAsJsonObject("meshSizes"):new JsonObject();
                ui.number("Mesh cube size",(float)number(sizes,selectedMaterial,number(data,"cubeSize",.125)),value->edit(context,d->{
                    JsonObject updated=d.has("meshSizes")?d.getAsJsonObject("meshSizes"):new JsonObject();
                    updated.addProperty(selectedMaterial,clamp(value,1f/64,1));d.add("meshSizes",updated);return d;}));
            }
            var mapping=mappings(data); String surface=mapping.has(target)?mapping.get(target).getAsString():"phyworks:default";
            ui.select("Surface key",surfaceKeys(),surface,value->{
                edit(context,d->{JsonObject map=mappings(d);map.addProperty(target,value);d.add("surfaceMap",map);return d;});
            });
            ui.text("Surface resource key",surface,value->edit(context,d->{JsonObject map=mappings(d);map.addProperty(target,value);d.add("surfaceMap",map);return d;}));
            ui.action("Build debug geometry",()->buildDebug(ui.context()));
            ui.action("Export server data pack",()->exportPack(context));
        }
    }

    private static final class MaterialPanel implements Panel {
        @Override public String id(){return "materials";}
        @Override public String title(){return "Materials";}
        @Override public void build(Inspector ui){
            var context=ui.context();JsonObject data=config(context);JsonObject maps=materialConfigs(data);
            var ids=new ArrayList<String>(PhysicsMaterials.presets().keySet());
            for(String id:maps.keySet())if(!ids.contains(id))ids.add(id);
            ids.sort(String::compareTo);
            String selected=string(data,"selectedPhysicalMaterial",ids.get(0));
            ui.select("Physical preset",ids,selected,value->edit(context,d->{d.addProperty("selectedPhysicalMaterial",value);return d;}));
            ui.text("Custom material ID",selected, value->edit(context,d->{d.addProperty("selectedPhysicalMaterial",value);return d;}));
            PhysicsMaterial value=maps.has(selected)?PhysicsMaterials.parse(selected,maps.getAsJsonObject(selected)):
                    PhysicsMaterials.presets().getOrDefault(selected,PhysicsMaterial.DEFAULT);
            ui.number("Static friction",value.contact().staticFriction(),v->material(context,selected,"staticFriction",v));
            ui.number("Dynamic friction",value.contact().dynamicFriction(),v->material(context,selected,"dynamicFriction",v));
            ui.number("Restitution",value.contact().restitution(),v->material(context,selected,"restitution",v));
            ui.number("Density kg/m3",value.densityKgM3(),v->material(context,selected,"densityKgM3",v));
            ui.number("Hardness MPa",value.hardnessMPa(),v->material(context,selected,"hardnessMPa",v));
            ui.number("Yield strength MPa",value.yieldStrengthMPa(),v->material(context,selected,"yieldStrengthMPa",v));
            ui.number("Penetration resistance",value.penetrationResistance(),v->material(context,selected,"penetrationResistance",v));
            ui.number("Ricochet angle degrees",value.ricochetAngleDegrees(),v->material(context,selected,"ricochetAngleDegrees",v));
            ui.number("Spall factor",value.spallFactor(),v->material(context,selected,"spallFactor",v));
            ui.number("Fragment threshold J",value.fragmentationThresholdJ(),v->material(context,selected,"fragmentationThresholdJ",v));
            ui.select("Damage response",List.of("SOFT","WOOD","STONE","GLASS","METAL"),value.damage().kind().name(),
                    v->damageMaterial(context,selected,"kind",new JsonPrimitive(v)));
            ui.number("Tensile strength MPa",(float)value.damage().tensileStrengthMPa(),v->damageMaterial(context,selected,"tensileStrengthMPa",new JsonPrimitive(v)));
            ui.number("Cohesive fracture J/m2",(float)value.damage().fractureEnergyJm2(),v->damageMaterial(context,selected,"fractureEnergyJm2",new JsonPrimitive(v)));
            ui.number("Specific heat J/kg/K",(float)value.damage().specificHeatJkgK(),v->damageMaterial(context,selected,"specificHeatJkgK",new JsonPrimitive(v)));
            ui.number("Melting onset K",(float)value.damage().meltingKelvin(),v->damageMaterial(context,selected,"meltingKelvin",new JsonPrimitive(v)));
            ui.select("Impact particles",Arrays.stream(PhysicsMaterial.ImpactEffect.values()).map(Enum::name).toList(),value.impactEffect().name(),v->edit(context,d->{
                JsonObject values=materialConfigs(d);JsonObject changed=values.has(selected)?values.getAsJsonObject(selected).deepCopy():PhysicsMaterials.json(value);
                changed.addProperty("impactEffect",v);PhysicsMaterials.parse(selected,changed);values.add(selected,changed);d.add("materials",values);return d;}));
        }
    }

    private static final class BallisticsPanel implements Panel {
        @Override public String id(){return "ballistics";}
        @Override public String title(){return "Ballistics";}
        @Override public void build(Inspector ui){
            var context=ui.context();JsonObject ballistic=ballistics(config(context));
            String ammoId=string(ballistic,"ammoId","tacz:9mm");JsonObject presets=projectiles(ballistic);
            JsonObject settings=ballistic.getAsJsonObject("settings"),projectile=presets.has(ammoId)?presets.getAsJsonObject(ammoId):new JsonObject();
            ui.select("Projectile overrides",new ArrayList<>(presets.keySet()),ammoId,value->updateBallistic(context,"ammoId",value));
            ui.text("TaCZ ammo or gun ID",ammoId,value->updateBallistic(context,"ammoId",value));
            ui.number("Mass grams",(float)number(projectile,"massGrams",8),value->updateProjectile(context,"massGrams",value));
            ui.number("Diameter mm",(float)number(projectile,"diameterMm",9),value->updateProjectile(context,"diameterMm",value));
            ui.number("Penetration factor",(float)number(projectile,"penetrationFactor",1),value->updateProjectile(context,"penetrationFactor",value));
            ui.number("Ricochet energy retention",(float)number(projectile,"ricochetRetention",.45),value->updateProjectile(context,"ricochetRetention",value));
            for(String key:List.of("enabled","penetration","ricochet","impulse","particles","logHits"))
                ui.toggle(label(key),()->bool(settings,key,!key.equals("logHits")),()->updateSetting(context,key,!bool(settings,key,!key.equals("logHits"))));
            ui.number("Resistance scale",(float)number(settings,"resistanceScale",1),value->updateSetting(context,"resistanceScale",clamp(value,.001f,1000)));
            ui.number("Fallback thickness m",(float)number(settings,"fallbackThicknessM",.02),value->updateSetting(context,"fallbackThicknessM",clamp(value,.0001f,10)));
            ui.number("Maximum thickness m",(float)number(settings,"maxThicknessM",4),value->updateSetting(context,"maxThicknessM",clamp(value,.0001f,64)));
            ui.number("Minimum energy J",(float)number(settings,"minEnergyJ",1),value->updateSetting(context,"minEnergyJ",clamp(value,0,1_000_000)));
            ui.number("Max trace m",(float)number(settings,"maxTraceM",256),value->updateSetting(context,"maxTraceM",clamp(value,1,2048)));
            ui.number("Max interactions",integer(settings,"maxInteractions",8),value->updateSetting(context,"maxInteractions",Math.max(1,Math.min(64,value.intValue()))));
            ui.action("Remove projectile override",()->edit(context,d->{JsonObject b=ballistics(d);projectiles(b).remove(ammoId);d.add("ballistics",b);return d;}));
        }
    }

    private static final class DestructionPanel implements Panel {
        @Override public String id(){return "destruction";}
        @Override public String title(){return "Destruction";}
        @Override public void build(Inspector ui){
            var context=ui.context();JsonObject policy=destruction(config(context));
            ui.toggle("Enable Mesh destruction",()->bool(policy,"enabled",false),()->edit(context,d->{
                JsonObject changed=destruction(d);changed.addProperty("enabled",!bool(changed,"enabled",false));d.add("destruction",changed);return d;}));
            List<String> meshes=new ArrayList<>();for(var item:policy.getAsJsonArray("meshes"))meshes.add(item.getAsString());
            ui.text("Mesh globs",String.join(",",meshes),value->edit(context,d->{
                JsonObject changed=destruction(d);JsonArray selectors=new JsonArray();
                for(String item:value.split(","))if(!item.isBlank())selectors.add(item.trim());
                changed.add("meshes",selectors);DestructionProfiles.parse(changed);d.add("destruction",changed);return d;}));
            ui.number("Minimum deposited energy J",(float)number(policy,"minDepositedEnergyJ",1),value->updateDestruction(context,"minDepositedEnergyJ",clamp(value,0,1e9f)));
            ui.number("Entry radius scale",(float)number(policy,"entryScale",1),value->updateDestruction(context,"entryScale",clamp(value,.1f,100)));
            ui.number("Exit spall scale",(float)number(policy,"exitScale",4),value->updateDestruction(context,"exitScale",clamp(value,0,100)));
            ui.number("Maximum radius m",(float)number(policy,"maxRadiusM",.25),value->updateDestruction(context,"maxRadiusM",clamp(value,.001f,1)));
            ui.number("Tunnel sides",integer(policy,"segments",16),value->updateDestruction(context,"segments",Math.max(8,Math.min(64,value.intValue()))));
            ui.number("Maximum revisions",integer(policy,"maxRevisions",256),value->updateDestruction(context,"maxRevisions",Math.max(1,Math.min(4096,value.intValue()))));
            ui.number("Pending cuts per Mesh",integer(policy,"maxPendingCuts",16),value->updateDestruction(context,"maxPendingCuts",Math.max(1,Math.min(64,value.intValue()))));
            ui.toggle("Dynamic fracture",()->policy.has("fracture"),()->edit(context,d->{
                JsonObject changed=destruction(d);if(changed.has("fracture"))changed.remove("fracture");else changed.add("fracture",new JsonObject());
                DestructionProfiles.parse(changed);d.add("destruction",changed);return d;}));
            if(policy.has("fracture")){
                JsonObject fracture=policy.getAsJsonObject("fracture");
                ui.toggle("Fixed structure",()->bool(fracture,"anchored",true),()->updateFracture(context,"anchored",!bool(fracture,"anchored",true)));
                ui.number("Fracture toughness J/m2",(float)number(fracture,"toughnessJm2",1000),value->updateFracture(context,"toughnessJm2",Math.max(.001f,value)));
                ui.number("Fracture energy J",(float)number(fracture,"minimumEnergyJ",90),value->updateFracture(context,"minimumEnergyJ",Math.max(0,value)));
                ui.number("Fracture initiation J",(float)number(fracture,"activationEnergyJ",number(fracture,"minimumEnergyJ",90)),value->updateFracture(context,"activationEnergyJ",Math.max(0,value)));
                ui.number("Min piece volume m3",(float)number(fracture,"minVolumeM3",.000001),value->updateFracture(context,"minVolumeM3",Math.max(.0000000001f,value)));
                ui.number("Pieces per impact",integer(fracture,"maxPieces",8),value->updateFracture(context,"maxPieces",Math.max(2,Math.min(16,value.intValue()))));
                ui.number("Fracture generations",integer(fracture,"maxGeneration",4),value->updateFracture(context,"maxGeneration",Math.max(1,Math.min(8,value.intValue()))));
                ui.number("Separation energy fraction",(float)number(fracture,"separationEnergyFraction",.05),value->updateFracture(context,"separationEnergyFraction",clamp(value,0,.25f)));
            }
            ui.toggle("Authored support plane",()->policy.has("support"),()->edit(context,d->{
                JsonObject changed=destruction(d);if(changed.has("support"))changed.remove("support");else{
                    JsonObject support=new JsonObject();JsonArray normal=new JsonArray();normal.add(0);normal.add(1);normal.add(0);support.add("normal",normal);changed.add("support",support);
                }DestructionProfiles.parse(changed);d.add("destruction",changed);return d;}));
            if(policy.has("support")){
                JsonObject support=policy.getAsJsonObject("support");JsonArray normal=support.getAsJsonArray("normal");
                for(int axis=0;axis<3;axis++){int index=axis;
                    ui.number("Support normal "+"XYZ".charAt(axis),normal.get(axis).getAsFloat(),value->edit(context,d->{
                        JsonObject changed=destruction(d);changed.getAsJsonObject("support").getAsJsonArray("normal").set(index,new JsonPrimitive(value));
                        DestructionProfiles.parse(changed);d.add("destruction",changed);return d;}));
                }
                ui.number("Support offset m",(float)number(support,"offsetM",0),value->updateSupport(context,"offsetM",value));
                ui.number("Bond toughness J/m2",(float)number(support,"toughnessJm2",10000),value->updateSupport(context,"toughnessJm2",Math.max(0,value)));
                ui.number("Fracture minimum energy J",(float)number(support,"minimumEnergyJ",250),value->updateSupport(context,"minimumEnergyJ",Math.max(0,value)));
                ui.number("Bond influence m",(float)number(support,"influenceM",.5),value->updateSupport(context,"influenceM",Math.max(.001f,value)));
                ui.number("Minimum fragment volume m3",(float)number(support,"minVolumeM3",.00001),value->updateSupport(context,"minVolumeM3",Math.max(.0000001f,value)));
            }
            ui.action("Export physics data pack",()->exportPack(context));
        }
    }

    private static final class DebugPanel implements Panel {
        @Override public String id(){return "debug";}
        @Override public String title(){return "Debug";}
        @Override public void build(Inspector ui){
            var context=ui.context();JsonObject data=config(context);
            ui.label("Server performance: "+ClientPerformance.modeLabel());
            ui.select("Local impact effects",List.of("FULL","REDUCED","MINIMAL"),ClientPerformance.effects().name(),ClientPerformance::effects);
            ui.toggle("Show collision geometry",()->bool(data,"debugEnabled",false),()->edit(context,d->{d.addProperty("debugEnabled",!bool(d,"debugEnabled",false));return d;}));
            ui.toggle("Draw profile shapes",()->bool(data,"drawCollision",false),()->edit(context,d->{d.addProperty("drawCollision",!bool(d,"drawCollision",false));return d;}));
            ui.select("Line budget",List.of("256","1024","4096"),Integer.toString(integer(data,"debugBudget",1024)),value->edit(context,d->{d.addProperty("debugBudget",Integer.parseInt(value));return d;}));
            ui.action("Build or refresh preview",()->buildDebug(context));
            DebugCache preview=debugCache;
            ui.label(preview!=null&&preview.scene()==context.scene()&&preview.fingerprint().equals(fingerprint(data))
                    ? "Cached preview ready: "+(preview.mode()==MeshCollisionDefinition.PhysicsMode.MESH?preview.indices().stream().mapToInt(v->v.length/3).sum()+" triangles":preview.boxes().size()+" cubes")
                    : "Preview is not built for this profile.");
            ui.action("Open collision settings",()->{if(context.parent() instanceof ModelWorkbenchScreen editor)editor.showExtension(KEY,"collision");});
            ui.action("Open materials",()->{if(context.parent() instanceof ModelWorkbenchScreen editor)editor.showExtension(KEY,"materials");});
            ui.action("Open ballistics",()->{if(context.parent() instanceof ModelWorkbenchScreen editor)editor.showExtension(KEY,"ballistics");});
            ui.action("Open destruction",()->{if(context.parent() instanceof ModelWorkbenchScreen editor)editor.showExtension(KEY,"destruction");});
        }
    }

    private static void buildDebug(WorkbenchExtensions.Context context) {
        JsonObject data=config(context);String fingerprint=fingerprint(data);AssimpScene scene=context.scene();
        if(context.parent() instanceof ModelWorkbenchScreen editor) {
            editor.runExtensionTask(context.session(),"Building collision preview",()->CompletableFuture.runAsync(()->{
                try {
                    var definition=MeshCollisionDefinition.fromJson(definition(data));
                    if(mode(data)==MeshCollisionDefinition.PhysicsMode.MESH) {
                        var parts=MeshCollisionFitter.physicsMeshes(scene,definition);
                        debugCache=new DebugCache(scene,fingerprint,mode(data),parts.stream().map(MeshCollisionPhysicsMesh::vertices).toList(),
                                parts.stream().map(MeshCollisionPhysicsMesh::triangles).toList(),List.of());
                    } else {
                        var boxes=MeshCollisionFitter.fit(scene,definition).boxes().stream().map(box->new float[]{box.minX(),box.minY(),box.minZ(),box.maxX(),box.maxY(),box.maxZ()}).toList();
                        debugCache=new DebugCache(scene,fingerprint,mode(data),List.of(),List.of(),boxes);
                    }
                } catch(Exception failure) { throw new java.util.concurrent.CompletionException(failure); }
            },PREVIEW).thenCompose(ignored->{var done=new CompletableFuture<Void>();Minecraft.getInstance().execute(()->done.complete(null));return done;}));
        }
    }

    private static void exportPack(WorkbenchExtensions.Context context) {
        if(context.projectPath()==null)throw new IllegalStateException("Save the project before exporting physics");
        var snapshot=new WorkbenchExtensions.Context(context.scene(),new cn.minerealms.assimploader.workbench.model.WorkbenchSession(context.session().document()),context.parent());
        var directory=context.projectPath().getParent().resolve("exports");
        context.runTask("Exporting physics data pack",()->CompletableFuture.runAsync(()->{
            try {
                Map<String,byte[]> files=buildFiles(snapshot);
                java.nio.file.Files.createDirectories(directory);
                var destination=java.nio.file.Files.createTempFile(directory,"phyworks-",".zip");
                try(var zip=new java.util.zip.ZipOutputStream(java.nio.file.Files.newOutputStream(destination))){
                    for(var entry:files.entrySet()){
                        zip.putNextEntry(new java.util.zip.ZipEntry(entry.getKey()));zip.write(entry.getValue());zip.closeEntry();
                    }
                }catch(Exception failure){java.nio.file.Files.deleteIfExists(destination);throw failure;}
                cn.minerealms.phyworks.PhyWorks.LOGGER.info("Exported PhyWorks server data pack: {}",destination);
                Minecraft.getInstance().execute(()->Minecraft.getInstance().keyboardHandler.setClipboard(destination.toString()));
            }catch(Exception failure){throw new java.util.concurrent.CompletionException(failure);}
        },PREVIEW).thenCompose(ignored->{var done=new CompletableFuture<Void>();Minecraft.getInstance().execute(()->done.complete(null));return done;}));
    }

    private static void damageMaterial(WorkbenchExtensions.Context c,String id,String field,JsonPrimitive value){
        edit(c,d->{
            JsonObject all=materialConfigs(d),one=all.has(id)?all.getAsJsonObject(id).deepCopy():PhysicsMaterials.json(PhysicsMaterials.presets().getOrDefault(id,PhysicsMaterial.DEFAULT));
            JsonObject damage=one.has("damage")?one.getAsJsonObject("damage"):new JsonObject();
            damage.add(field,value);one.add("damage",damage);PhysicsMaterials.parse(id,one);all.add(id,one);d.add("materials",all);return d;
        });
    }
    private static void material(WorkbenchExtensions.Context c,String id,String field,Float value) {
        if(!Float.isFinite(value))return;
        edit(c,d->{JsonObject all=materialConfigs(d);JsonObject one=all.has(id)?all.getAsJsonObject(id).deepCopy():PhysicsMaterials.json(PhysicsMaterials.presets().getOrDefault(id,PhysicsMaterial.DEFAULT));
            one.addProperty(field,value);PhysicsMaterials.parse(id,one);all.add(id,one);d.add("materials",all);return d;});
    }
    private static void updateProjectile(WorkbenchExtensions.Context c,String key,float value) {
        edit(c,d->{JsonObject b=ballistics(d),all=projectiles(b);String id=string(b,"ammoId","tacz:9mm");resourceId(id);
            JsonObject p=all.has(id)?all.getAsJsonObject(id):new JsonObject();p.addProperty(key,value);BallisticsData.parseAmmo(p);all.add(id,p);b.add("projectiles",all);d.add("ballistics",b);return d;});
    }
    private static void updateSetting(WorkbenchExtensions.Context c,String key,Object value) {
        edit(c,d->{JsonObject b=ballistics(d),s=b.getAsJsonObject("settings");
            if(value instanceof Boolean v)s.addProperty(key,v);else if(value instanceof Number v)s.addProperty(key,v);
            BallisticsData.parseSettings(s);b.add("settings",s);d.add("ballistics",b);return d;});
    }
    private static void updateBallistic(WorkbenchExtensions.Context c,String key,String value) {
        edit(c,d->{JsonObject b=ballistics(d);b.addProperty(key,value);d.add("ballistics",b);return d;});
    }
    private static JsonObject ballistics(JsonObject d) {
        if(!d.has("ballistics")){JsonObject b=new JsonObject(),s=new JsonObject(),p=new JsonObject();
            s.addProperty("enabled",true);s.addProperty("penetration",true);s.addProperty("ricochet",true);s.addProperty("impulse",true);
            s.addProperty("particles",true);s.addProperty("logHits",false);s.addProperty("resistanceScale",1);
            s.addProperty("fallbackThicknessM",.02);s.addProperty("maxThicknessM",4);s.addProperty("minEnergyJ",1);
            s.addProperty("maxInteractions",8);s.addProperty("maxTraceM",256);
            p.addProperty("massGrams",8);p.addProperty("diameterMm",9);p.addProperty("penetrationFactor",1);p.addProperty("ricochetRetention",.45);
            b.addProperty("ammoId","tacz:9mm");b.add("settings",s);b.add("projectile",p);d.add("ballistics",b);}
        return d.getAsJsonObject("ballistics");
    }
    private static JsonObject projectiles(JsonObject b){
        if(!b.has("projectiles")){JsonObject values=new JsonObject();
            if(b.has("projectile"))values.add(string(b,"ammoId","tacz:9mm"),b.get("projectile").deepCopy());
            b.add("projectiles",values);b.remove("projectile");}
        return b.getAsJsonObject("projectiles");
    }
    private static JsonObject destruction(JsonObject data){
        if(data.has("destruction"))return data.getAsJsonObject("destruction");
        JsonObject result=new JsonObject();result.addProperty("enabled",false);JsonArray meshes=new JsonArray();meshes.add("*");result.add("meshes",meshes);
        return result;
    }
    private static void updateDestruction(WorkbenchExtensions.Context context,String name,Number value){
        edit(context,data->{JsonObject policy=destruction(data);policy.addProperty(name,value);DestructionProfiles.parse(policy);data.add("destruction",policy);return data;});
    }
    private static void updateSupport(WorkbenchExtensions.Context context,String name,Number value){
        edit(context,data->{JsonObject policy=destruction(data);policy.getAsJsonObject("support").addProperty(name,value);DestructionProfiles.parse(policy);data.add("destruction",policy);return data;});
    }
    private static void updateFracture(WorkbenchExtensions.Context context,String name,Object value){
        edit(context,data->{JsonObject policy=destruction(data),fracture=policy.getAsJsonObject("fracture");
            if(value instanceof Boolean b)fracture.addProperty(name,b);else fracture.addProperty(name,(Number)value);
            DestructionProfiles.parse(policy);data.add("destruction",policy);return data;});
    }
    private static JsonObject config(WorkbenchExtensions.Context context) {
        JsonObject ext=context.session().document().extensions().getAsJsonObject(KEY);
        if(ext==null){ext=new JsonObject();String path=context.scene().getSourceResource()==null?"model":context.scene().getSourceResource().getPath();
            String name=path.substring(path.lastIndexOf('/')+1);int dot=name.lastIndexOf('.');if(dot>0)name=name.substring(0,dot);
            ext.addProperty("profile","phyworks:"+slug(name));ext.addProperty("physicsMode","CUBE");ext.addProperty("cubeSize",.125);
            ext.addProperty("fill","SOLID");ext.addProperty("maxBoxes",4096);ext.addProperty("meshIncludes","*");
            ext.addProperty("meshExcludes","");ext.addProperty("nodeIncludes","");ext.addProperty("nodeExcludes","");ext.addProperty("mergeBoxes",false);
            ext.add("surfaceMap",new JsonObject());ext.add("materials",new JsonObject());}
        return ext;
    }
    private static JsonObject definition(JsonObject data) {
        JsonObject result=new JsonObject();result.addProperty("version",1);result.addProperty("physicsMode",mode(data).name());
        result.addProperty("cubeSize",number(data,"cubeSize",.125));result.addProperty("fill",string(data,"fill","SOLID"));
        result.addProperty("maxBoxes",integer(data,"maxBoxes",4096));result.addProperty("maxVertices",integer(data,"maxVertices",250000));result.addProperty("maxVoxels",integer(data,"maxVoxels",1000000));
        result.addProperty("mergeBoxes",bool(data,"mergeBoxes",false));
        for(String key:List.of("meshIncludes","meshExcludes","nodeIncludes","nodeExcludes")){
            JsonArray values=new JsonArray();for(String item:string(data,key,key.equals("meshIncludes")?"*":"").split(","))if(!item.isBlank())values.add(item.trim());result.add(key,values);}
        JsonArray meshRules=new JsonArray();
        if(data.has("meshSizes"))data.getAsJsonObject("meshSizes").entrySet().forEach(entry->{
            JsonObject rule=new JsonObject();rule.addProperty("mesh",entry.getKey());rule.add("cubeSize",entry.getValue());meshRules.add(rule);
        });
        result.add("meshRules",meshRules);
        JsonArray rules=new JsonArray();JsonObject map=mappings(data);
        map.entrySet().forEach(entry->{JsonObject rule=new JsonObject();String key=entry.getKey();
            if(key.startsWith("mesh/"))rule.addProperty("mesh",key.substring(5));
            else rule.addProperty("sourceMaterial",key.startsWith("material/")?key.substring(9):key);
            rule.addProperty("surface",entry.getValue().getAsString());rules.add(rule);});
        result.add("materialRules",rules);return result;
    }
    private static String profileId(WorkbenchExtensions.Context c,JsonObject data){return string(data,"profile","phyworks:model");}
    private static ResourceLocation resourceId(String value){
        ResourceLocation id=ResourceLocation.tryParse(value);
        if(id==null||!value.contains(":")||Arrays.stream(id.getPath().split("/",-1)).anyMatch(p->p.isEmpty()||p.equals(".")||p.equals("..")))
            throw new IllegalArgumentException("Resource ID must be namespace:path without empty or relative segments");
        return id;
    }
    private static MeshCollisionDefinition.PhysicsMode mode(JsonObject d){try{return MeshCollisionDefinition.PhysicsMode.valueOf(string(d,"physicsMode","CUBE"));}catch(Exception e){return MeshCollisionDefinition.PhysicsMode.CUBE;}}
    private static List<String> materials(AssimpScene scene){var values=new LinkedHashSet<String>();for(var material:scene.getMaterials())values.add(material.getName().isBlank()?"default":material.getName());if(values.isEmpty())values.add("default");return List.copyOf(values);}
    private static List<String> meshNames(AssimpScene scene){var values=new LinkedHashSet<String>();for(var mesh:scene.getMeshes())values.add(mesh.getName());if(values.isEmpty())values.add("*");return List.copyOf(values);}
    private static List<String> surfaceKeys(){var values=new ArrayList<>(PhysicsMaterials.presets().keySet());values.sort(String::compareTo);values.add("phyworks:custom");return values;}
    private static JsonObject mappings(JsonObject d){if(!d.has("surfaceMap"))d.add("surfaceMap",new JsonObject());return d.getAsJsonObject("surfaceMap");}
    private static JsonObject materialConfigs(JsonObject d){if(!d.has("materials"))d.add("materials",new JsonObject());return d.getAsJsonObject("materials");}
    private static String fingerprint(JsonObject data){return definition(data).toString();}
    private static void edit(WorkbenchExtensions.Context c,java.util.function.UnaryOperator<JsonObject> operation){
        JsonObject ext=c.session().document().extensions().getAsJsonObject(KEY);ext=ext==null?config(c):ext.deepCopy();JsonObject next=operation.apply(ext).deepCopy();
        JsonObject value=next;c.session().edit(document->document.withExtension(KEY,value));c.refresh();}
    private static String string(JsonObject data,String key,String fallback){return data.has(key)?data.get(key).getAsString():fallback;}
    private static double number(JsonObject data,String key,double fallback){return data.has(key)?data.get(key).getAsDouble():fallback;}
    private static int integer(JsonObject data,String key,int fallback){return data.has(key)?data.get(key).getAsInt():fallback;}
    private static boolean bool(JsonObject data,String key,boolean fallback){return data.has(key)?data.get(key).getAsBoolean():fallback;}
    private static void strings(JsonObject data,String key,String value){data.addProperty(key,value);}
    private static float clamp(float v,float min,float max){return Float.isFinite(v)?Math.max(min,Math.min(max,v)):min;}
    private static String slug(String value){String slug=value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_./-]+","_");return slug.isBlank()?"model":slug;}
    private static String label(String key){return switch(key){case "enabled"->"Enable impacts";case "penetration"->"Allow penetration";case "ricochet"->"Allow ricochet";case "impulse"->"Apply impact impulse";case "particles"->"Impact particles";case "logHits"->"Log every impact";default->key;};}
}
