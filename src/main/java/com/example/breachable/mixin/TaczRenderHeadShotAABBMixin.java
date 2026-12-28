package com.example.breachable.mixin;

import com.example.breachable.DynamicHitboxManager;
import com.tacz.guns.client.event.RenderHeadShotAABB;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Suppresses TaCZ's legacy un-leaned / un-proned purple headshot debug box on Players
 * so F3+B displays only the accurate leaning/prone limb hitboxes.
 */
@Mixin(value = RenderHeadShotAABB.class, remap = false)
public abstract class TaczRenderHeadShotAABBMixin {

    @Inject(method = "onRenderEntity", at = @At("HEAD"), cancellable = true, remap = false)
    private static void breachable$hideLegacyHeadshotBox(RenderLivingEvent.Post<?, ?> event, CallbackInfo ci) {
        if (event.getEntity() instanceof Player && DynamicHitboxManager.isEnabled()) {
            ci.cancel();
        }
    }
}
