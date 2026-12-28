package com.example.breachable.mixin;

import com.example.breachable.LeanClientController;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tilts ONLY the 3rd-person upper body (torso, head, arms — automatically copied to PlayerModel jacket/hat/sleeves)
 * cleanly around the waist pivot while keeping both legs straight and planted, and NEVER perturbing 1st-person hands.
 */
@Mixin(HumanoidModel.class)
public abstract class LeanHumanoidModelMixin<T extends LivingEntity> {

    @Shadow @Final public ModelPart head;
    @Shadow @Final public ModelPart body;
    @Shadow @Final public ModelPart rightArm;
    @Shadow @Final public ModelPart leftArm;

    @Inject(
            method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V",
            at = @At("HEAD")
    )
    private void breachable$resetLeanUpperBody(
            T entity,
            float limbSwing,
            float limbSwingAmount,
            float ageInTicks,
            float netHeadYaw,
            float headPitch,
            CallbackInfo ci
    ) {
        if (entity instanceof Player) {
            this.head.x = 0.0F;
            this.head.zRot = 0.0F;
            this.body.x = 0.0F;
            this.body.zRot = 0.0F;
            this.rightArm.x = -5.0F;
            this.rightArm.zRot = 0.0F;
            this.leftArm.x = 5.0F;
            this.leftArm.zRot = 0.0F;
        }
    }

    @Inject(
            method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V",
            at = @At("TAIL")
    )
    private void breachable$applyLeanUpperBody(
            T entity,
            float limbSwing,
            float limbSwingAmount,
            float ageInTicks,
            float netHeadYaw,
            float headPitch,
            CallbackInfo ci
    ) {
        if (!(entity instanceof Player player)) return;
        // Never tilt arms during 1st-person hand rendering (Vanilla or TaCZ LeftHandRender/RightHandRender)
        if (LeanClientController.isFirstPersonHandRender()) return;
        if (limbSwing == 0.0F && limbSwingAmount == 0.0F && ageInTicks == 0.0F && netHeadYaw == 0.0F && headPitch == 0.0F) {
            return;
        }
        LeanClientController.applyUpperBodyModelLean(player, this.head, this.body, this.rightArm, this.leftArm);
    }
}
