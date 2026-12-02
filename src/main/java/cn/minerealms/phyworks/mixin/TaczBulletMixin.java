package cn.minerealms.phyworks.mixin;

import cn.minerealms.phyworks.compat.tacz.TaczPhysicsBridge;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tacz.guns.entity.EntityKineticBullet", remap = false)
public abstract class TaczBulletMixin {
    @Shadow private ResourceLocation ammoId;
    @Shadow private ResourceLocation gunId;
    @Shadow private boolean explosion;
    @Shadow private float shotDamageMultiplier;
    @Shadow protected abstract void onBulletTick();
    @Unique private final TaczPhysicsBridge.Shot phyworks$shot = new TaczPhysicsBridge.Shot();
    @Unique private float phyworks$appliedScale = 1;
    @Unique private boolean phyworks$continuing;

    @Inject(method = {"tick", "m_8119_"}, at = @At("HEAD"))
    private void phyworks$beginTick(CallbackInfo ci) { TaczPhysicsBridge.beginTick(phyworks$shot); }

    @ModifyVariable(method = "onBulletTick", at = @At("STORE"), ordinal = 0)
    private Vec3 phyworks$segmentStart(Vec3 original) { return TaczPhysicsBridge.segmentStart(phyworks$shot, original); }

    @Redirect(method = "onBulletTick", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/phys/Vec3;add(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 phyworks$segmentEnd(Vec3 start, Vec3 velocity) {
        return TaczPhysicsBridge.segmentEnd(phyworks$shot, start.add(velocity));
    }

    @Inject(method = "onBulletTick", at = @At("RETURN"))
    private void phyworks$remainingSegments(CallbackInfo ci) {
        if (phyworks$continuing) return;
        phyworks$continuing = true;
        try {
            while (TaczPhysicsBridge.nextSegment((Projectile) (Object) this, phyworks$shot)) onBulletTick();
        } finally {
            phyworks$continuing = false;
            TaczPhysicsBridge.finishSegments(phyworks$shot);
        }
    }

    @Redirect(method = "onBulletTick", at = @At(value = "INVOKE", target =
            "Lcom/tacz/guns/util/block/BlockRayTrace;rayTraceBlocks(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private BlockHitResult phyworks$trace(Level level, ClipContext context) {
        return TaczPhysicsBridge.trace((Projectile) (Object) this, context, phyworks$shot);
    }

    // The TaCZ cancelable event and vanilla projectile callback run before the impact adapter.
    @Inject(method = "onHitBlock", at = @At(value = "FIELD", target =
            "Lcom/tacz/guns/entity/EntityKineticBullet;explosion:Z", opcode = org.objectweb.asm.Opcodes.GETFIELD), cancellable = true)
    private void phyworks$hit(BlockHitResult result, Vec3 start, Vec3 end, CallbackInfo ci) {
        float scale = TaczPhysicsBridge.hit((Projectile) (Object) this, result, phyworks$shot,
                String.valueOf(ammoId), String.valueOf(gunId), explosion);
        if (scale < 0) return;
        if (phyworks$appliedScale > 0) shotDamageMultiplier *= scale / phyworks$appliedScale;
        phyworks$appliedScale = scale;
        ci.cancel();
    }

    @Inject(method = {"tick", "m_8119_"}, at = @At("RETURN"))
    private void phyworks$settle(CallbackInfo ci) {
        TaczPhysicsBridge.afterTick((Projectile) (Object) this, phyworks$shot);
    }
}
