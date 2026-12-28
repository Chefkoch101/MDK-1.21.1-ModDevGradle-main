package com.example.breachable.mixin;

import com.example.breachable.LeanManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Offsets Entity.getEyePosition() for leaning players on both client and server
 * so raycasts, TaCZ aiming/headshot box, Breach Sniper shots, and sightlines use the leaned peek eye,
 * while keeping Entity.isInWall() evaluated at the raw unleaned eye so leaning near walls never triggers suffocation.
 */
@Mixin(Entity.class)
public abstract class LeanEyePositionMixin {

    @Inject(method = "isInWall()Z", at = @At("HEAD"))
    private void breachable$beforeIsInWall(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof Player) {
            LeanManager.enterRawEyeCheck();
        }
    }

    @Inject(method = "isInWall()Z", at = @At("RETURN"))
    private void breachable$afterIsInWall(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof Player) {
            LeanManager.exitRawEyeCheck();
        }
    }

    @Inject(method = "getEyePosition()Lnet/minecraft/world/phys/Vec3;", at = @At("RETURN"), cancellable = true)
    private void breachable$leanEyePos(CallbackInfoReturnable<Vec3> cir) {
        if ((Object) this instanceof Player player && !LeanManager.isRawEyeCheckActive()) {
            Vec3 offset = LeanManager.getActiveLeanOffset(player, 1.0F);
            if (offset.lengthSqr() > 1.0E-6) {
                cir.setReturnValue(cir.getReturnValue().add(offset));
            }
        }
    }

    @Inject(method = "getEyePosition(F)Lnet/minecraft/world/phys/Vec3;", at = @At("RETURN"), cancellable = true)
    private void breachable$leanEyePosPartial(float partialTicks, CallbackInfoReturnable<Vec3> cir) {
        if ((Object) this instanceof Player player && !LeanManager.isRawEyeCheckActive()) {
            Vec3 offset = LeanManager.getActiveLeanOffset(player, partialTicks);
            if (offset.lengthSqr() > 1.0E-6) {
                cir.setReturnValue(cir.getReturnValue().add(offset));
            }
        }
    }
}
