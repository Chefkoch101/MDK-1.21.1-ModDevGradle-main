package com.example.breachable;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Registers Wave 2 client entity renderers (Demolition Drone & Holographic Decoy). */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class Wave2ClientRenderers {
    private Wave2ClientRenderers() {}

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Breachable.DEMO_DRONE_ENTITY.get(), DemolitionDroneRenderer::new);
        event.registerEntityRenderer(Breachable.HOLO_DECOY_ENTITY.get(), HoloDecoyRenderer::new);
    }
}
