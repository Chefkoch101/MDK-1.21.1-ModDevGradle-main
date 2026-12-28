package com.example.breachable.mixin;

import com.example.breachable.DynamicHitboxManager;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Optional MedSystem compatibility mixin (only loaded by BreachMixinPlugin when medsystem is installed).
 * Uses string target + Object return so Breachable compiles with ZERO hard dependency on medsystem.
 */
@Mixin(
        targets = "tnt.tarkovcraft.medsystem.common.health.EntityHitboxContainer$LimbHitboxDefinition",
        remap = false
)
public abstract class MedSystemLimbHitboxMixin {

    @Inject(
            method = "getWithTransforms(Lnet/minecraft/world/entity/LivingEntity;)Ltnt/tarkovcraft/medsystem/common/health/calc/PositionedAABB;",
            at = @At("RETURN"),
            cancellable = true,
            remap = false
    )
    private void breachable$applyDynamicLimbTransform(LivingEntity entity, CallbackInfoReturnable<Object> cir) {
        Object original = cir.getReturnValue();
        if (original == null) return;
        Object updated = DynamicHitboxManager.transformMedSystemLimbBox(entity, original);
        if (updated != null && updated != original) {
            cir.setReturnValue(updated);
        }
    }
}
