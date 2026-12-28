package com.example.breachable.mixin;

import com.example.breachable.LeanClientController;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Shifts the first-person camera position directly at the end of Camera.setup()
 * so corner peeking takes effect BEFORE frustum culling, Iris shaders, and TaCZ scope/hand rendering.
 */
@Mixin(Camera.class)
public abstract class LeanCameraMixin {

    @Shadow
    public abstract Vec3 getPosition();

    @Shadow
    public abstract float getYRot();

    @Shadow
    protected abstract void setPosition(Vec3 pos);

    @Inject(method = "setup", at = @At("TAIL"))
    private void breachable$applyLeanCameraOffset(
            BlockGetter level,
            Entity entity,
            boolean detached,
            boolean thirdPersonReverse,
            float partialTick,
            CallbackInfo ci
    ) {
        if (detached) return;
        Vec3 shifted = LeanClientController.computeShiftedCameraPosition(entity, this.getYRot(), this.getPosition(), partialTick);
        if (shifted != null) {
            this.setPosition(shifted);
        }
    }
}
