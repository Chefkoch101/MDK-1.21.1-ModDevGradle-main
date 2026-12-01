package com.example.breachable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;

/**
 * Client-side stealth HUD and sound suppression for Silent Step.
 * Intercepts client-generated footstep sounds (e.g. Presence Footsteps) before Sound Physics Remastered
 * processes them, using Minecraft's synced Player#isSilent flag so other players stay muted too.
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class SilentStepClientHud {
    private SilentStepClientHud() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        SilentStepClientState.clear();
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onPlaySound(PlaySoundEvent event) {
        SoundInstance sound = event.getSound();
        if (sound == null) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        ResourceLocation loc = sound.getLocation();
        if (!isSuppressibleMovementSound(loc)) return;

        if (sound.isRelative()) {
            if (mc.player != null && (SilentStepClientState.isActive() || mc.player.isSilent())) {
                event.setSound(null);
            }
            return;
        }

        double sx = sound.getX();
        double sy = sound.getY();
        double sz = sound.getZ();

        for (Player p : mc.level.players()) {
            boolean silentPlayer = p.isSilent() || (p == mc.player && SilentStepClientState.isActive());
            if (!silentPlayer || !p.isAlive() || p.isSpectator()) continue;

            double dx = sx - p.getX();
            double dz = sz - p.getZ();
            if ((dx * dx + dz * dz) <= 2.25 && sy >= p.getY() - 1.25 && sy <= p.getY() + 2.25) {
                event.setSound(null);
                return;
            }
        }
    }

    private static boolean isSuppressibleMovementSound(ResourceLocation loc) {
        String ns = loc.getNamespace();
        // Never suppress gunshots or our own gadget audio
        if ("tacz".equals(ns) || "superbwarfare".equals(ns) || Breachable.MOD_ID.equals(ns)) return false;

        // Presence Footsteps generates all its step/foliage/armor rustle sounds under its own namespace
        if ("presencefootsteps".equals(ns) || ns.contains("footstep")) {
            return true;
        }

        String path = loc.getPath();
        return path.endsWith(".step")
                || path.contains(".step.")
                || path.endsWith(".fall")
                || path.contains("small_fall")
                || path.contains("big_fall")
                || path.contains("player.swim")
                || path.contains("player.splash")
                || path.contains("generic.swim")
                || path.contains("generic.splash");
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!SilentStepClientState.isVisible()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;

        GuiGraphics gg = event.getGuiGraphics();
        int w = gg.guiWidth();
        int h = gg.guiHeight();
        boolean active = SilentStepClientState.isActive();
        boolean emp = SilentStepClientState.isEmpDisabled();
        float frac = Mth.clamp(SilentStepClientState.getChargeFrac(), 0.0f, 1.0f);

        // Subtle stealth vignette around screen borders while active
        if (active) {
            int edge = 18;
            int col = 0x3A062620;
            gg.fill(0, 0, w, edge, col);
            gg.fill(0, h - edge, w, h, col);
            gg.fill(0, edge, edge, h - edge, col);
            gg.fill(w - edge, edge, w, h - edge, col);
        }

        int barW = 92;
        int barH = 5;
        int x = (w - barW) / 2;
        int y = h - 54;

        String label = emp
                ? I18n.get("hud.breachable.silent_step.emp")
                : I18n.get(active ? "hud.breachable.silent_step.active" : "hud.breachable.silent_step.recharging");
        int textCol = emp ? 0xFF5555 : (active ? 0x55FFCC : 0xAAAAAA);
        gg.drawCenteredString(mc.font, label, w / 2, y - 10, textCol);

        gg.fill(x - 1, y - 1, x + barW + 1, y + barH + 1, 0xAA000000);
        int fillW = Math.round(barW * frac);
        int barCol = emp ? 0xFFFF4444 : (active ? 0xFF2EE8A8 : 0xFF5A8A7A);
        gg.fill(x, y, x + fillW, y + barH, barCol);
    }
}
