package com.example.breachable;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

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
        PsychologistTabletPayload psychTablet = PsychologistClientState.consumePendingTablet();
        if (psychTablet != null) {
            mc.setScreen(new NeuraLinkTabletScreen(psychTablet));
            return;
        }
        DeimosMenuPayload deimosMenu = DeimosClientState.consumePendingMenu();
        if (deimosMenu != null) {
            mc.setScreen(new DeathmarkMenuScreen(deimosMenu));
            return;
        }
        if (WeaponModClientState.consumePendingOpen()) {
            mc.setScreen(new WeaponModScreen());
            return;
        }
        if (MatchClientState.consumePendingOpen()) {
            mc.setScreen(new MatchMenuScreen());
        }
    }

    /**
     * While an eliminated ATK/DEF player is spectate-locked onto teammates,
     * Left-Click / Right-Click smoothly cycles between living allies (and suppresses spectator teleport hotbar).
     */
    @SubscribeEvent
    public static void onMouseButtonPre(InputEvent.MouseButton.Pre event) {
        if (event.getAction() != GLFW.GLFW_PRESS) return;
        int btn = event.getButton();
        if (btn != GLFW.GLFW_MOUSE_BUTTON_LEFT && btn != GLFW.GLFW_MOUSE_BUTTON_RIGHT) return;
        if (!Wave8Config.SPECTATE_LOCK_ENABLED.get()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || !mc.player.isSpectator()) return;

        MatchSyncPayload st = MatchClientState.getLatest();
        if (st == null) return;
        String team = st.myTeam();
        if (!team.equals("ATK") && !team.equals("DEF")) return;

        String phase = st.phase();
        if (!phase.equals("PREP") && !phase.equals("ACTION") && !phase.equals("PLANTED")) return;

        PacketDistributor.sendToServer(new MatchActionPayload(
                "SPECTATE_CYCLE",
                btn == GLFW.GLFW_MOUSE_BUTTON_RIGHT ? "NEXT" : "PREV",
                ""
        ));
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        MatchClientState.clear();
        ArenaMapClientState.clear();
        ArenaMapClientTexture.clear();
        MatchRosterClientState.clear();
        SquadClientState.clear();
        CareerStatsClientState.clear();
        PsychologistClientState.clear();
        WeaponModClientState.clear();
        LeanClientState.clear();
        DeimosClientState.clear();
        TacticalRadarClientState.clear();
        MotionScannerClientState.clear();
        BombSiteClientState.clear();
    }
}
