package com.example.breachable;

import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Registers Wave 1 client entity renderers (Cluster Puck, Sticky Cam, Gas Canister). */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class Wave1ClientRenderers {
    private Wave1ClientRenderers() {}

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Breachable.CLUSTER_PUCK_ENTITY.get(), ThrownItemRenderer::new);
        event.registerEntityRenderer(Breachable.STICKY_CAM_PROJECTILE_ENTITY.get(), ThrownItemRenderer::new);
        event.registerEntityRenderer(Breachable.STICKY_CAM_ENTITY.get(), StickyCamRenderer::new);
        event.registerEntityRenderer(Breachable.GAS_CANISTER_ENTITY.get(), ThrownItemRenderer::new);
    }
}
