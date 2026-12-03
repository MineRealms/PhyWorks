package cn.minerealms.phyworks;

import cn.minerealms.assimploader.collision.*;
import cn.minerealms.assimploader.core.*;
import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.backend.physx.PhysXBackend;
import cn.minerealms.phyworks.ballistics.*;
import cn.minerealms.phyworks.compat.tacz.TaczProjectilePresets;
import cn.minerealms.phyworks.geometry.*;
import cn.minerealms.phyworks.minecraft.PhysicsMaterials;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class WoodFractureDynamicsTest {
    @Test void configuredWeakWoodFracturesAndFallsUnderARepresentativeFiftyCaliberImpactWithoutATestKick()throws Exception{
        Path root=Path.of(System.getProperty("phyworks.fixtureDir"));
        var scene=new AssimpModelLoader().loadModel(root.resolve("data/assimpshowcase/assimp_collision_models/showcase/physics_wood_column.glb"),ModelImportMode.DYNAMIC);
        var definition=MeshCollisionProfile.fromJson(net.minecraft.resources.ResourceLocation.tryParse("assimpshowcase:showcase/physics_wood_column"),
                JsonParser.parseString(Files.readString(root.resolve("data/assimpshowcase/assimp_mesh_collisions/showcase/physics_wood_column.json"))).getAsJsonObject()).definition();
        var source=MeshCollisionFitter.physicsMeshes(scene,definition).get(0);
        var surface=new SurfaceMesh(source.vertices(),source.triangles(),source.normals(),source.texCoords(),source.colors());
        var wood=PhysicsMaterials.presets().get("phyworks:wood");
        var projectile=TaczProjectilePresets.all().get("tacz:50bmg");
        Vector3 entry=new Vector3(0,.65,-.32),exit=new Vector3(0,.65,.32),incoming=new Vector3(0,0,850);
        var impact=ImpactSolver.solve(projectile,wood,incoming,new Vector3(0,0,-1),.64,BallisticSettings.DEFAULT);
        double deposited=impact.incomingEnergyJ()-impact.remainingEnergyJ();
        assertTrue(deposited>290&&deposited<310,"Representative wood deposition: "+deposited);
        // This is an explicitly weakened/destructible section, not a claim for an intact 0.64m timber.
        FractureSettings settings;
        try(var stream=Objects.requireNonNull(getClass().getResourceAsStream("/data/assimpshowcase/phyworks_destruction/showcase/physics_wood_column.json"))){
            settings=cn.minerealms.phyworks.minecraft.DestructionProfiles.parse(JsonParser.parseString(new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject()).fracture();
        }
        var low=ImpactSolver.solve(TaczProjectilePresets.all().get("tacz:9mm"),wood,new Vector3(0,0,400),new Vector3(0,0,-1),.64,BallisticSettings.DEFAULT);
        var lowPlan=ImpactPlans.solve(wood,TaczProjectilePresets.all().get("tacz:9mm"),low,new Vector3(0,0,1),new Vector3(0,0,-1),.64);
        var highPlan=ImpactPlans.solve(wood,projectile,impact,new Vector3(0,0,1),new Vector3(0,0,-1),.64);
        try(var solid=SolidGeometry.mesh(source.vertices(),source.triangles());var projector=new SurfaceProjector(surface)){
            var lowLoad=new FractureLoad(settings,lowPlan.structuralEnergyJ(),wood.densityKgM3(),entry,new Vector3(0,0,1),low.impulseNs(),18,8,lowPlan.localFailure());
            var lowResult=FractureEngine.fracture(solid,projector,lowLoad,lowLoad.depositedJ(),0,1,1,8);
            assertFalse(lowResult.changed(),"Low energy should not initiate structural failure");
        }
        try(var instance=new MeshDamageInstance("wood-fixture",surface,10);var world=new PhysXBackend().createWorld(WorldSettings.defaults())){
            world.performance(PerformanceMode.ULTRA);
            var cut=new MeshDamageInstance.Cut(entry,exit,highPlan.entryRadiusM(),highPlan.exitRadiusM(),16,highPlan.spallDepthM());
            var load=new FractureLoad(settings,highPlan.structuralEnergyJ(),wood.densityKgM3(),entry,new Vector3(0,0,1),impact.impulseNs(),18,8,highPlan.localFailure());
            assertTrue(instance.request(0,cut,null,load,0,Runnable::run));assertTrue(instance.commitReady(next->{}));
            var revision=instance.snapshot();assertTrue(revision.fragments().size()>1,"highPlan="+highPlan);
            double volume=revision.topology().volumeM3()+revision.fragments().stream().mapToDouble(p->p.topology().volumeM3()).sum();
            Vector3 totalImpulse=Vector3.ZERO;double fragmentEnergy=0,baseEnergy=0;
            double dynamicVolume=revision.fragments().stream().mapToDouble(p->p.topology().volumeM3()).sum();
            for(var fragment:revision.fragments()){
                totalImpulse=totalImpulse.add(fragment.impulse());
                fragmentEnergy+=FractureEngine.impulseEnergy(fragment.topology(),wood.densityKgM3(),fragment.impulse(),fragment.contact());
                baseEnergy+=FractureEngine.impulseEnergy(fragment.topology(),wood.densityKgM3(),impact.impulseNs().scale(fragment.topology().volumeM3()/dynamicVolume),fragment.contact());
            }
            assertEquals(impact.impulseNs().x(),totalImpulse.x(),1e-9);assertEquals(impact.impulseNs().y(),totalImpulse.y(),1e-9);assertEquals(impact.impulseNs().z(),totalImpulse.z(),1e-9);
            assertTrue(fragmentEnergy-baseEnergy<=settings.separationEnergyFraction()*deposited+1e-6);
            assertTrue(fragmentEnergy<=highPlan.structuralEnergyJ()+1e-6,"Total initial fragment motion must fit the structural remainder");
            try(var perforated=SolidGeometry.mesh(source.vertices(),source.triangles())){
                perforated.cutTunnel(cut.entry(),cut.exit(),cut.entryRadiusM(),cut.entryRadiusM(),cut.segments());
                if(cut.spallDepthM()>0)perforated.cutTunnel(cut.exit().subtract(new Vector3(0,0,cut.spallDepthM())),cut.exit(),cut.entryRadiusM(),cut.exitRadiusM(),cut.segments());
                assertEquals(perforated.volumeM3(),volume,1e-6);
            }
            Vector3 origin=new Vector3(0,1,0);
            world.addBody(BodyDefinition.box(BodyType.STATIC,new Vector3(0,.5,0),new Vector3(20,.5,20),1));
            world.addBody(new BodyDefinition(BodyType.STATIC,origin,Rotation.IDENTITY,List.of(),
                    List.of(new TriangleMeshCollider("stump",wood,revision.topology().vertices(),revision.topology().triangles())),wood.contact(),1));
            List<BodyHandle> bodies=new ArrayList<>();List<Double> initialHeights=new ArrayList<>();
            double actualRigidWork=0;
            for(var fragment:revision.fragments()){
                var body=world.addBody(new BodyDefinition(BodyType.DYNAMIC,origin.add(fragment.center()),Rotation.IDENTITY,List.of(),List.of(),
                        List.of(new ConvexMeshCollider("wood",wood,SupportFracture.convexPoints(fragment))),wood.contact(),
                        (float)(fragment.topology().volumeM3()*wood.densityKgM3())));
                double budget=FractureEngine.impulseEnergy(fragment.topology(),wood.densityKgM3(),fragment.impulse(),fragment.contact());
                actualRigidWork+=world.impulseAtLimited(body,origin.add(fragment.contact()),fragment.impulse(),budget);
                bodies.add(body);initialHeights.add(world.state(body).position().y());
            }
            assertTrue(actualRigidWork<=highPlan.structuralEnergyJ()+1e-5,"Actual convex-body inertia must obey the same work limit");
            boolean[] tipped=new boolean[bodies.size()],descended=new boolean[bodies.size()];BodyState last=null;
            for(int i=0;i<2400;i++){
                world.advance(1.0/120);
                for(int p=0;p<bodies.size();p++){
                    last=world.state(bodies.get(p));double upY=1-2*(last.rotation().x()*last.rotation().x()+last.rotation().z()*last.rotation().z());
                    tipped[p]|=Math.abs(upY)<.65;descended[p]|=last.position().y()<initialHeights.get(p)-.4;
                }
            }
            double toppledVolume=0,fallenVolume=0;
            for(int p=0;p<bodies.size();p++){
                double v=revision.fragments().get(p).topology().volumeM3();if(tipped[p])toppledVolume+=v;if(descended[p])fallenVolume+=v;
            }
            assertTrue(toppledVolume>dynamicVolume*.5,"Majority of released mass did not topple: "+last);
            assertTrue(fallenVolume>dynamicVolume*.5,"Majority of released mass did not fall: "+last);assertEquals(0,world.stats().nativeErrors());
            System.out.println("WOOD_FRACTURE_DYNAMICS_PASS depositedJ="+deposited+" impulseNs="+impact.impulseNs()+" pieces="+bodies.size()+" toppledFraction="+(toppledVolume/dynamicVolume)+" fallenFraction="+(fallenVolume/dynamicVolume)+" final="+last);
        }
    }
}
