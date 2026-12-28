package com.example.breachable.mixin;

import com.example.breachable.BadDoctorClientState;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Crash-safe in-memory mouse sensitivity scaling for "The Bad Doctor" Disease #2 (Sensitivity Drift).
 * Never writes to options.txt — immediately returns to exact 1.0x when cured, eliminated, or logged out!
 */
@Mixin(Entity.class)
public abstract class BadDoctorSensitivityMixin {

    @ModifyVariable(method = "turn(DD)V", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private double breachable$scaleTurnY(double yRot) {
        if ((Object) this instanceof LocalPlayer) {
            float mult = BadDoctorClientState.getSensitivityMultiplier();
            if (mult != 1.0F) {
                return yRot * mult;
            }
        }
        return yRot;
    }

    @ModifyVariable(method = "turn(DD)V", at = @At("HEAD"), ordinal = 1, argsOnly = true)
    private double breachable$scaleTurnX(double xRot) {
        if ((Object) this instanceof LocalPlayer) {
            float mult = BadDoctorClientState.getSensitivityMultiplier();
            if (mult != 1.0F) {
                return xRot * mult;
            }
        }
        return xRot;
    }
}
