package cn.minerealms.phyworks.client;

import cn.minerealms.phyworks.PhyWorks;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.*;

/** Cached eight-face solids in one ordinary entity batch, compatible with the active shader pipeline. */
@Mod.EventBusSubscriber(modid=PhyWorks.MOD_ID,value=Dist.CLIENT)
public final class DebrisRenderer {
    private static final float[][] POINTS={{1,0,0},{0,0,1},{-1,0,0},{0,0,-1},{0,1,0},{0,-1,0}};
    private static final int[][] FACES={{4,1,0},{4,2,1},{4,3,2},{4,0,3},{5,0,1},{5,1,2},{5,2,3},{5,3,0}};
    private static final RenderType TYPE=RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS);
    private static final Quaternionf ROTATION=new Quaternionf();
    private static final Vector3f A=new Vector3f(),B=new Vector3f(),C=new Vector3f(),NORMAL=new Vector3f();
    @SubscribeEvent public static void render(RenderLevelStageEvent event){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES)return;
        if(net.minecraftforge.fml.ModList.get().isLoaded("assimploader")
                &&cn.minerealms.assimploader.compat.OculusCompat.isRenderingShadowPass())return;
        DebrisClient.advance(System.nanoTime());var mc=Minecraft.getInstance();if(mc.level==null||DebrisClient.active()==0)return;
        var camera=event.getCamera().getPosition();var poses=event.getPoseStack();var buffers=mc.renderBuffers().bufferSource();var out=buffers.getBuffer(TYPE);
        int submitted=0;
        for(var visual:DebrisClient.visuals()){
            var p=visual.particle;var position=p.position;
            double dx=position.x()-camera.x,dy=position.y()-camera.y,dz=position.z()-camera.z;if(dx*dx+dy*dy+dz*dz>64*64)continue;
            double radius=p.initial.halfExtents().length();
            if(!event.getFrustum().isVisible(new AABB(position.x()-radius,position.y()-radius,position.z()-radius,
                    position.x()+radius,position.y()+radius,position.z()+radius)))continue;
            var block=switch(visual.burst.kind()){case WOOD->Blocks.OAK_PLANKS;case STONE->Blocks.GRAY_CONCRETE;case GLASS->Blocks.GLASS;case METAL->Blocks.IRON_BLOCK;};
            TextureAtlasSprite sprite=mc.getBlockRenderer().getBlockModelShaper().getParticleIcon(block.defaultBlockState());
            int light=LevelRenderer.getLightColor(mc.level,BlockPos.containing(position.x(),position.y(),position.z()));
            if(visual.burst.kind()==cn.minerealms.phyworks.network.DebrisBurstPacket.Kind.METAL&&visual.burst.heatKelvin()>1000
                    &&mc.level.getGameTime()-visual.bornTick<4)light=LightTexture.FULL_BRIGHT;
            poses.pushPose();poses.translate(position.x()-camera.x,position.y()-camera.y,position.z()-camera.z);
            ROTATION.rotationXYZ((float)p.rotation.x(),(float)p.rotation.y(),(float)p.rotation.z());poses.mulPose(ROTATION);
            var size=p.initial.halfExtents();
            for(var face:FACES){
                point(A,POINTS[face[0]],size);point(B,POINTS[face[1]],size);point(C,POINTS[face[2]],size);
                B.sub(A,NORMAL);C.sub(A,C);NORMAL.cross(C).normalize();C.add(A);
                vertex(out,poses,A,sprite.getU0(),sprite.getV0(),light,NORMAL);
                vertex(out,poses,B,sprite.getU1(),sprite.getV0(),light,NORMAL);
                vertex(out,poses,C,sprite.getU0(),sprite.getV1(),light,NORMAL);
                // Standard entity render types consume quads; a repeated final vertex emits one triangle.
                vertex(out,poses,C,sprite.getU0(),sprite.getV1(),light,NORMAL);
            }
            poses.popPose();
            submitted++;
        }
        buffers.endBatch(TYPE);
        DebrisClient.submittedDraw(submitted);
    }
    private static void point(Vector3f target,float[] point,cn.minerealms.phyworks.api.Vector3 size){target.set((float)(point[0]*size.x()),(float)(point[1]*size.y()),(float)(point[2]*size.z()));}
    private static void vertex(VertexConsumer out,PoseStack poses,Vector3f p,float u,float v,int light,Vector3f normal){
        //? if forge {
        out.vertex(poses.last().pose(),p.x,p.y,p.z).color(255,255,255,255).uv(u,v).overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(light).normal(poses.last().normal(),normal.x,normal.y,normal.z).endVertex();
        //?}
        //? if neoforge {
        /*out.addVertex(poses.last().pose(),p.x,p.y,p.z).setColor(255,255,255,255).setUv(u,v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(poses.last(),normal.x,normal.y,normal.z);*///?}
    }
    private DebrisRenderer(){}
}
