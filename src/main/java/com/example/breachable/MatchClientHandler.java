package com.example.breachable;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class MatchClientHandler {
    private MatchClientHandler() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;

        SquadConfigPayload squadCfg = SquadClientState.consumePendingOpen();
        if (squadCfg != null) {
            mc.setScreen(new SquadConfigScreen(squadCfg));
            return;
        }
        if (MatchClientState.consumePendingOpen()) {
            mc.setScreen(new MatchMenuScreen());
        }
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        MatchClientState.clear();
        ArenaMapClientState.clear();
        ArenaMapClientTexture.clear();
        MatchRosterClientState.clear();
        SquadClientState.clear();
    }
}
