package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.Vector3;
import cn.minerealms.phyworks.geometry.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.util.*;
import java.util.zip.DeflaterOutputStream;
import static org.junit.jupiter.api.Assertions.*;

class FractureEngineTest {
    private static final float[] V={-.5f,-.5f,-.5f,.5f,-.5f,-.5f,.5f,.5f,-.5f,-.5f,.5f,-.5f,
            -.5f,-.5f,.5f,.5f,-.5f,.5f,.5f,.5f,.5f,-.5f,.5f,.5f};
    private static final int[] T={0,2,1,0,3,2,4,5,6,4,6,7,0,1,5,0,5,4,3,7,6,3,6,2,0,4,7,0,7,3,1,2,6,1,6,5};
    private static SurfaceMesh source(){return new SurfaceMesh(V,T,null,null,null);}
    private static FractureLoad load(FractureSettings settings,double energy){
        return new FractureLoad(settings,energy,700,new Vector3(0,.1,-.5),new Vector3(0,0,1),new Vector3(0,1,3),824,settings.maxPieces());
    }
    private static FractureSettings settings(boolean anchored,int pieces,int generation){return new FractureSettings(anchored,200,100,1e-5,pieces,generation,.05);}

    @Test void lowEnergyWoodStaysAnchoredAndHighEnergyBreaksAtTheImpactHeight(){
        try(var instance=new MeshDamageInstance("wood",source(),10)){
            var policy=settings(true,4,4);
            assertTrue(instance.request(0,null,null,load(policy,40),0,Runnable::run));
            assertTrue(instance.commitReady(next->{assertTrue(next.fragments().isEmpty());assertEquals(0,next.supportEnergyJ());}));
            // Remote subcritical hits cannot charge a global fracture-energy reservoir.
            assertTrue(instance.request(1,null,null,load(policy,40),0,Runnable::run));
            assertTrue(instance.commitReady(next->{assertTrue(next.fragments().isEmpty());assertEquals(0,next.supportEnergyJ());}));
            assertTrue(instance.request(2,null,null,load(policy,2000),0,Runnable::run));
            assertTrue(instance.commitReady(next->{
                assertFalse(next.fragments().isEmpty());assertFalse(next.surface().isEmpty());
                assertTrue(next.topology().volumeM3()>0&&next.topology().volumeM3()<.6);
                assertEquals(1,next.topology().volumeM3()+next.fragments().stream().mapToDouble(f->f.topology().volumeM3()).sum(),1e-5);
                for(var fragment:next.fragments())assertTrue(fragment.center().y()+.85*fragment.center().z()>.1-.85*.5-1e-5);
            }));
        }
    }

    @Test void anUnanchoredLowEnergyObjectMovesAndItsEmptyAnchorRoundTrips(){
        try(var instance=new MeshDamageInstance("can",source(),10)){
            assertTrue(instance.request(0,null,null,load(settings(false,8,4),.1),0,Runnable::run));
            assertTrue(instance.commitReady(next->{assertTrue(next.surface().isEmpty());assertEquals(1,next.fragments().size());assertEquals(0,next.topology().volumeM3());}));
            var decoded=DamageMeshCodec.decode(instance.snapshot().encoded());
            assertTrue(decoded.surface().isEmpty());assertEquals(1,decoded.fragments().size());
            assertEquals(new Vector3(0,1,3),decoded.fragment().impulse());
            assertEquals(1,decoded.fragment().topology().volumeM3(),1e-6);
            assertTrue(Double.isInfinite(instance.exit(Vector3.ZERO,new Vector3(1,0,0),3)));
            assertFalse(instance.request(1,null,null,load(settings(false,8,4),1),0,Runnable::run));
            try(var restored=new MeshDamageInstance("can",source(),10)){
                assertTrue(restored.restore(1,instance.snapshot().encoded(),Runnable::run));
                assertTrue(restored.commitReady(next->assertTrue(next.surface().isEmpty())));
                assertTrue(Double.isInfinite(restored.exit(Vector3.ZERO,new Vector3(1,0,0),3)));
            }
        }
    }

    @Test void highEnergyProducesSeveralMassConservingPiecesWithBoundedSeparationEnergy(){
        try(var instance=new MeshDamageInstance("can",source(),10)){
            var impact=load(settings(false,8,4),5000);
            assertTrue(instance.request(0,null,null,impact,0,Runnable::run));instance.commitReady(next->{});
            var fragments=instance.snapshot().fragments();assertEquals(8,fragments.size());
            assertEquals(1,fragments.stream().mapToDouble(f->f.topology().volumeM3()).sum(),1e-5);
            Vector3 momentum=Vector3.ZERO;double finalEnergy=0,baseEnergy=0;
            double volume=fragments.stream().mapToDouble(f->f.topology().volumeM3()).sum();
            for(var fragment:fragments){
                momentum=momentum.add(fragment.impulse());
                finalEnergy+=FractureEngine.impulseEnergy(fragment.topology(),impact.densityKgM3(),fragment.impulse(),fragment.contact());
                baseEnergy+=FractureEngine.impulseEnergy(fragment.topology(),impact.densityKgM3(),impact.impulse().scale(fragment.topology().volumeM3()/volume),fragment.contact());
                assertEquals(0,fragment.parentId());assertEquals(1,fragment.generation());
            }
            assertEquals(impact.impulse().x(),momentum.x(),1e-10);assertEquals(impact.impulse().y(),momentum.y(),1e-10);assertEquals(impact.impulse().z(),momentum.z(),1e-10);
            assertTrue(finalEnergy-baseEnergy<=impact.depositedJ()*impact.settings().separationEnergyFraction()+1e-6,"energy="+(finalEnergy-baseEnergy));
            var decoded=DamageMeshCodec.decode(instance.snapshot().encoded());assertEquals(8,decoded.fragments().size());
            assertEquals(8,decoded.fragments().stream().map(SupportFracture.Fragment::id).distinct().count());
        }
    }

    @Test void fragmentsCanBeHitAgainAndGenerationAndPieceBudgetsRemainBounded(){
        try(var instance=new MeshDamageInstance("can",source(),30)){
            var policy=settings(false,2,2);
            instance.request(0,null,null,load(policy,1000),0,Runnable::run);instance.commitReady(next->{});
            var old=instance.snapshot().fragments();assertEquals(2,old.size());var target=old.get(0);int untouched=old.get(1).id();
            double volume=old.stream().mapToDouble(f->f.topology().volumeM3()).sum();
            assertTrue(instance.request(1,null,null,load(policy,2000),target.id(),Runnable::run));
            instance.commitReady(next->{
                assertEquals(3,next.fragments().size());assertTrue(next.fragments().stream().anyMatch(f->f.id()==untouched));
                assertTrue(next.fragments().stream().noneMatch(f->f.id()==target.id()));
                var children=next.fragments().stream().filter(f->f.parentId()==target.id()).toList();assertEquals(2,children.size());
                for(var child:children)assertEquals(2,child.generation());
                assertEquals(volume,next.fragments().stream().mapToDouble(f->f.topology().volumeM3()).sum(),1e-5);
            });
            var child=instance.snapshot().fragments().stream().filter(f->f.generation()==2).findFirst().orElseThrow();
            assertTrue(instance.request(2,null,null,load(policy,1e6),child.id(),Runnable::run));
            instance.commitReady(next->{assertEquals(3,next.fragments().size());assertTrue(next.fragments().stream().anyMatch(f->f.id()==child.id()));});
        }
    }

    @Test void cutOnlyMovingFragmentRetainsIdentityWithoutReapplyingTheOldImpulse(){
        try(var instance=new MeshDamageInstance("can",source(),10)){
            instance.request(0,null,null,load(settings(false,2,3),.1),0,Runnable::run);instance.commitReady(next->{});
            var old=instance.snapshot().fragment();
            var cut=new MeshDamageInstance.Cut(new Vector3(-.5,0,0),new Vector3(.5,0,0),.03,.06,16);
            assertTrue(instance.request(1,cut,null,null,old.id(),Runnable::run));instance.commitReady(next->{});
            var changed=instance.snapshot().fragment();assertEquals(old.id(),changed.id());assertEquals(old.generation(),changed.generation());
            assertTrue(changed.topology().volumeM3()<old.topology().volumeM3());assertEquals(Vector3.ZERO,changed.impulse());
        }
    }

    @Test void inertiaIncludesOffCenterImpulseAndLegacyV2StillDecodes()throws Exception{
        var mesh=new SolidGeometry.Mesh(V,T,1);double energy=FractureEngine.impulseEnergy(mesh,12,new Vector3(2,0,0),new Vector3(0,.5,0));
        assertEquals(1.0/6+.25,energy,1e-10);
        var bytes=new ByteArrayOutputStream();
        try(var output=new DataOutputStream(new DeflaterOutputStream(bytes))){
            output.writeInt(0x50574432);legacyMesh(output,mesh,source());output.writeDouble(250);output.writeBoolean(true);
            legacyMesh(output,mesh,source());for(double value:new double[]{0,0,0,0,.5,0,2,0,0})output.writeDouble(value);
        }
        var decoded=DamageMeshCodec.decode(new DamageMeshCodec.Encoded(bytes.toByteArray()));
        assertEquals(250,decoded.supportEnergyJ());assertEquals(1,decoded.fragment().id());assertEquals(0,decoded.fragment().parentId());assertEquals(1,decoded.fragment().generation());
        assertEquals(new Vector3(2,0,0),decoded.fragment().impulse());
        assertThrows(IllegalArgumentException.class,()->DamageMeshCodec.encodeFragments(mesh,source(),0,List.of(decoded.fragment(),decoded.fragment())));
    }
    @Test void thinGlassCracksAcrossTheFaceWithARealisticSmallWorkBudget(){
        float[] glass=V.clone();for(int i=0;i<glass.length;i+=3){glass[i]*=.28f;glass[i+1]*=.35f;glass[i+2]*=.003f;}
        var surface=new SurfaceMesh(glass,T,null,null,null);
        var settings=new FractureSettings(false,8,.005,1e-9,8,4,.08);
        var impact=new FractureLoad(settings,.7,2500,new Vector3(0,0,-.0015),new Vector3(0,0,1),Vector3.ZERO,82,8);
        try(var instance=new MeshDamageInstance("thin-glass",surface,4)){
            assertTrue(instance.request(0,null,null,impact,0,Runnable::run));instance.commitReady(next->{});
            assertTrue(instance.snapshot().fragments().size()>=2);
            assertEquals(.28*.35*.003,instance.snapshot().fragments().stream().mapToDouble(f->f.topology().volumeM3()).sum(),1e-9);
        }
    }
    @Test void looseBodyCanMoveWithoutLocalMaterialFailureButCannotSplit(){
        var policy=settings(false,8,4);
        var load=new FractureLoad(policy,10000,700,new Vector3(0,.1,-.5),new Vector3(0,0,1),new Vector3(0,0,.01),1,8,false);
        try(var instance=new MeshDamageInstance("loose",source(),4)){
            instance.request(0,null,null,load,0,Runnable::run);instance.commitReady(next->{});
            assertEquals(1,instance.snapshot().fragments().size());
            assertEquals(1,instance.snapshot().fragment().topology().volumeM3(),1e-8);
        }
    }
    private static void legacyMesh(DataOutputStream output,SolidGeometry.Mesh mesh,SurfaceMesh surface)throws Exception{
        output.writeDouble(mesh.volumeM3());floats(output,mesh.vertices());indices(output,mesh.triangles());
        floats(output,surface.vertices());indices(output,surface.triangles());floats(output,surface.normals());floats(output,surface.texCoords());floats(output,surface.colors());
    }
    private static void floats(DataOutputStream output,float[] values)throws IOException{output.writeInt(values.length);for(float value:values)output.writeFloat(value);}
    private static void indices(DataOutputStream output,int[] values)throws IOException{output.writeInt(values.length);for(int value:values)output.writeInt(value);}
}
