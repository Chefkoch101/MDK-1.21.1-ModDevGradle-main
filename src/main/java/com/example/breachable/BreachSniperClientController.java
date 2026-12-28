package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Upgraded Client Controller for the Blacksteel-style M99-HE Breaching Sniper:
 * - Smooth frame-rate-independent ADS blend (physically lifts the 3D cyan ladder sight to eye before fading into scope!)
 * - Weighty mouse-turn inertia sway, sprint low-ready blend, draw animation & spring-damped recoil kick
 * - Synchronized mechanical bolt-action reload sound cues (unlock, brass casing clink, shell insert, bolt slam)
 * - Futuristic cyan mil-dot & U-chevron optic + toggleable [V] Thermal Vision (strict LOS including Chisel holes)
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class BreachSniperClientController {

    private record Tracer(Vec3 start, Vec3 end, long createdMs) {}

    private static final List<Tracer> TRACERS = new ArrayList<>();
    private static final Matrix4f LAST_MODEL_VIEW = new Matrix4f();
    private static final Matrix4f LAST_PROJECTION = new Matrix4f();
    private static Vec3 lastCamPos = Vec3.ZERO;
    private static boolean hasMatrix = false;

    private static volatile boolean reloading = false;
    private static volatile long reloadStartMs = 0L;
    private static volatile long reloadEndMs = 0L;
    private static volatile int reloadSoundStage = 0;

    private static volatile long lastShotMs = 0L;
    private static volatile long lastHitmarkerMs = 0L;
    private static volatile boolean lastHitHeadshot = false;
    private static volatile boolean thermalActive = false;
    private static volatile boolean thermalInitialized = false;

    // Smooth animation state tracked every render/tick frame
    private static boolean wasHoldingSniper = false;
    private static long equipStartMs = 0L;
    private static float currentAdsBlend = 0.0F;
    private static float currentSprintBlend = 0.0F;
    private static float swayYaw = 0.0F;
    private static float swayPitch = 0.0F;
    private static float lastPlayerYaw = 0.0F;
    private static float lastPlayerPitch = 0.0F;
    private static boolean hasLastAngles = false;
    private static long lastFrameNs = 0L;

    private BreachSniperClientController() {}

    public static void handleStatePayload(BreachSniperStatePayload p) {
        long now = System.currentTimeMillis();
        switch (p.event()) {
            case "SHOT" -> {
                lastShotMs = now;
                TRACERS.add(new Tracer(new Vec3(p.startX(), p.startY(), p.startZ()), new Vec3(p.endX(), p.endY(), p.endZ()), now));
            }
            case "TRACER" -> TRACERS.add(new Tracer(new Vec3(p.startX(), p.startY(), p.startZ()), new Vec3(p.endX(), p.endY(), p.endZ()), now));
            case "RELOAD_START" -> {
                reloading = true;
                reloadStartMs = now;
                reloadEndMs = now + Math.max(250L, p.durationMs());
                reloadSoundStage = 0;
                if (Wave8Config.LEAN_CANCEL_ON_RELOAD.get()) {
                    LeanClientController.cancelLocalLeanNow();
                }
            }
            case "RELOAD_END", "RELOAD_CANCEL" -> {
                reloading = false;
                reloadEndMs = 0L;
                reloadSoundStage = 0;
            }
            case "HIT" -> {
                lastHitmarkerMs = now;
                lastHitHeadshot = p.headshot();
            }
            default -> {}
        }
    }

    public static boolean isReloading() {
        if (!reloading) return false;
        if (System.currentTimeMillis() > reloadEndMs + 350L) {
            reloading = false;
            return false;
        }
        return true;
    }

    public static float getReloadProgress() {
        if (!isReloading()) return 0.0F;
        long total = Math.max(1L, reloadEndMs - reloadStartMs);
        return Mth.clamp((System.currentTimeMillis() - reloadStartMs) / (float) total, 0.0F, 1.0F);
    }

    public static boolean isMuzzleFlashActive() {
        return (System.currentTimeMillis() - lastShotMs) < 95L;
    }

    /** Snappy kickback with slight damped spring overshoot settle (~420ms). */
    public static float getRecoilKick() {
        long dt = System.currentTimeMillis() - lastShotMs;
        if (dt < 0L || dt > 440L) return 0.0F;
        float t = dt / 440.0F;
        float attack = Mth.clamp(t / 0.08F, 0.0F, 1.0F);
        float decay = (float) Math.exp(-t * 5.8) * Mth.cos(t * 7.5F);
        return attack * decay * Wave8Config.SNIPER_RECOIL_MULT.get().floatValue();
    }

    public static float getAdsBlend() {
        return currentAdsBlend;
    }

    public static float getSprintBlend() {
        return currentSprintBlend;
    }

    public static float getEquipFraction() {
        long dt = System.currentTimeMillis() - equipStartMs;
        if (dt < 0L || dt >= 320L) return 1.0F;
        float t = dt / 320.0F;
        return 1.0F - (1.0F - t) * (1.0F - t) * (1.0F - t); // easeOutCubic
    }

    public static float getSwayYaw() {
        return swayYaw;
    }

    public static float getSwayPitch() {
        return swayPitch;
    }

    public static boolean isScopeOverlayOpaque() {
        return currentAdsBlend > 0.84F && isLocalScoped();
    }

    public static boolean isLocalScoped() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.screen != null || !p.isAlive() || p.isSpectator()) return false;
        if (isReloading()) return false;
        return p.isUsingItem() && p.getUseItem().is(Breachable.BREACH_SNIPER_ITEM.get());
    }

    /** Updates smooth frame-rate-independent ADS, sprint, equip & mouse-inertia blends. */
    public static void updateFrameSmoothing(LocalPlayer player) {
        long nowNs = System.nanoTime();
        float dt = (lastFrameNs == 0L) ? 0.016F : Mth.clamp((nowNs - lastFrameNs) / 1_000_000_000.0F, 0.001F, 0.06F);
        lastFrameNs = nowNs;

        boolean holding = player.getMainHandItem().is(Breachable.BREACH_SNIPER_ITEM.get());
        if (holding && !wasHoldingSniper) {
            equipStartMs = System.currentTimeMillis();
            currentAdsBlend = 0.0F;
        }
        wasHoldingSniper = holding;
        if (!holding) {
            currentAdsBlend = 0.0F;
            currentSprintBlend = 0.0F;
            hasLastAngles = false;
            return;
        }

        float adsTarget = isLocalScoped() ? 1.0F : 0.0F;
        float adsRate = (adsTarget > currentAdsBlend) ? 11.5F : 13.5F;
        currentAdsBlend = Mth.lerp(1.0F - (float) Math.exp(-adsRate * dt), currentAdsBlend, adsTarget);
        if (Math.abs(currentAdsBlend - adsTarget) < 0.002F) currentAdsBlend = adsTarget;

        boolean sprint = player.isSprinting() && !isLocalScoped() && !isReloading() && getRecoilKick() < 0.05F;
        float sprintTarget = sprint ? 1.0F : 0.0F;
        currentSprintBlend = Mth.lerp(1.0F - (float) Math.exp(-9.0F * dt), currentSprintBlend, sprintTarget);

        // Mouse-look inertia lag (heavy rifle weight!)
        float curYaw = player.getYRot();
        float curPitch = player.getXRot();
        if (!hasLastAngles) {
            lastPlayerYaw = curYaw;
            lastPlayerPitch = curPitch;
            hasLastAngles = true;
        } else {
            float dYaw = Mth.wrapDegrees(curYaw - lastPlayerYaw);
            float dPitch = curPitch - lastPlayerPitch;
            lastPlayerYaw = curYaw;
            lastPlayerPitch = curPitch;
            float damp = 1.0F - currentAdsBlend * 0.72F;
            swayYaw = Mth.clamp(swayYaw + dYaw * 0.0026F * damp, -0.055F, 0.055F);
            swayPitch = Mth.clamp(swayPitch + dPitch * 0.0024F * damp, -0.045F, 0.045F);
            float decay = (float) Math.exp(-10.5F * dt);
            swayYaw *= decay;
            swayPitch *= decay;
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null) return;

        // Play synchronized crisp mechanical bolt-action & brass casing foley on the shooter's client
        if (isReloading()) {
            float p = getReloadProgress();
            if (reloadSoundStage < 1 && p >= 0.14F) {
                reloadSoundStage = 1; // Bolt handle lift click
                level.playLocalSound(player.getX(), player.getY(), player.getZ(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.PLAYERS, 0.55f, 1.55f, false);
            } else if (reloadSoundStage < 2 && p >= 0.34F) {
                reloadSoundStage = 2; // Brass casing eject ping!
                level.playLocalSound(player.getX(), player.getY(), player.getZ(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.22f, 1.95f, false);
            } else if (reloadSoundStage < 3 && p >= 0.68F) {
                reloadSoundStage = 3; // Heavy Explosive Shell seated
                level.playLocalSound(player.getX(), player.getY(), player.getZ(), SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.PLAYERS, 0.60f, 0.78f, false);
            } else if (reloadSoundStage < 4 && p >= 0.85F) {
                reloadSoundStage = 4; // Bolt lock latch snap
                level.playLocalSound(player.getX(), player.getY(), player.getZ(), SoundEvents.TRIPWIRE_CLICK_OFF, SoundSource.PLAYERS, 0.60f, 1.35f, false);
            }
        }
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        reloading = false;
        reloadStartMs = 0L;
        reloadEndMs = 0L;
        reloadSoundStage = 0;
        lastShotMs = 0L;
        lastHitmarkerMs = 0L;
        thermalActive = false;
        thermalInitialized = false;
        wasHoldingSniper = false;
        currentAdsBlend = 0.0F;
        currentSprintBlend = 0.0F;
        swayYaw = 0.0F;
        swayPitch = 0.0F;
        hasLastAngles = false;
        TRACERS.clear();
        hasMatrix = false;
    }

    @SubscribeEvent
    public static void onMouseClick(InputEvent.MouseButton.Pre event) {
        if (event.getAction() != GLFW.GLFW_PRESS || event.getButton() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.screen != null || !player.isAlive() || player.isSpectator()) return;
        if (!player.getMainHandItem().is(Breachable.BREACH_SNIPER_ITEM.get())) return;
        if (!Wave8Config.SNIPER_ENABLED.get()) return;

        PacketDistributor.sendToServer(new BreachSniperActionPayload("FIRE"));
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onKeyInput(InputEvent.Key event) {
        if (event.getAction() != GLFW.GLFW_PRESS) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.screen != null || !player.isAlive() || player.isSpectator()) return;
        if (!player.getMainHandItem().is(Breachable.BREACH_SNIPER_ITEM.get())) return;
        if (!Wave8Config.SNIPER_ENABLED.get()) return;

        if (event.getKey() == GLFW.GLFW_KEY_R) {
            PacketDistributor.sendToServer(new BreachSniperActionPayload("RELOAD"));
        } else if (event.getKey() == GLFW.GLFW_KEY_V && Wave8Config.SNIPER_THERMAL_ENABLED.get()) {
            if (!thermalInitialized) {
                thermalActive = Wave8Config.SNIPER_THERMAL_DEFAULT_ON.get();
                thermalInitialized = true;
            }
            thermalActive = !thermalActive;
            if (mc.level != null) {
                mc.level.playLocalSound(player.getX(), player.getY(), player.getZ(),
                        SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.45f, thermalActive ? 1.65f : 0.95f, false);
            }
        }
    }

    @SubscribeEvent
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            updateFrameSmoothing(mc.player);
        }
        if (currentAdsBlend > 0.005F) {
            double zoomMult = Mth.clamp(Wave8Config.SNIPER_SCOPE_FOV_MULT.get(), 0.08, 0.85);
            double mult = Mth.lerp(currentAdsBlend * currentAdsBlend, 1.0, zoomMult);
            event.setFOV(event.getFOV() * mult);
        }
    }

    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !player.getMainHandItem().is(Breachable.BREACH_SNIPER_ITEM.get())) return;

        // Snappy vertical recoil kick + subtle roll on shot (configurable)
        float recoil = getRecoilKick();
        if (Math.abs(recoil) > 0.001F) {
            event.setPitch(event.getPitch() - recoil * 4.4F);
            event.setRoll(event.getRoll() + recoil * 1.5F);
        }

        // Subtle tactical camera bump when slamming the bolt shut during reload
        if (isReloading()) {
            float rp = getReloadProgress();
            if (rp >= 0.78F && rp <= 0.91F) {
                float slam = Mth.sin(((rp - 0.78F) / 0.13F) * Mth.PI);
                event.setPitch(event.getPitch() + slam * 0.65F);
                event.setRoll(event.getRoll() - slam * 0.55F);
            }
        }

        // Subtle tactical breathing sway while scoped
        if (currentAdsBlend > 0.55F) {
            float swayScale = Wave8Config.SNIPER_SCOPE_SWAY.get().floatValue();
            if (swayScale > 0.001F) {
                float t = (System.currentTimeMillis() % 60000L) * 0.001F;
                float swayP = Mth.sin(t * 1.55F) * 0.13F * swayScale * currentAdsBlend;
                float swayY = Mth.cos(t * 1.10F) * 0.10F * swayScale * currentAdsBlend;
                event.setPitch(event.getPitch() + swayP);
                event.setYaw(event.getYaw() + swayY);
            }
        }
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;

        if (currentAdsBlend > 0.35F) {
            LAST_MODEL_VIEW.set(event.getModelViewMatrix());
            LAST_PROJECTION.set(event.getProjectionMatrix());
            lastCamPos = event.getCamera().getPosition();
            hasMatrix = true;
        }

        if (TRACERS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        long now = System.currentTimeMillis();
        Vec3 camPos = event.getCamera().getPosition();
        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();

        ps.pushPose();
        ps.translate(-camPos.x, -camPos.y, -camPos.z);
        Matrix4f mat = ps.last().pose();
        VertexConsumer vc = buffers.getBuffer(RenderType.lines());

        Iterator<Tracer> it = TRACERS.iterator();
        while (it.hasNext()) {
            Tracer tr = it.next();
            long age = now - tr.createdMs();
            if (age > 480L) {
                it.remove();
                continue;
            }
            float alpha = Mth.clamp(1.0F - (age / 480.0F), 0.0F, 1.0F);
            Vec3 d = tr.end().subtract(tr.start()).normalize();
            vc.addVertex(mat, (float) tr.start().x, (float) tr.start().y, (float) tr.start().z)
                    .setColor(0.32F, 0.96F, 1.0F, alpha)
                    .setNormal((float) d.x, (float) d.y, (float) d.z);
            vc.addVertex(mat, (float) tr.end().x, (float) tr.end().y, (float) tr.end().z)
                    .setColor(1.0F, 0.85F, 0.35F, alpha * 0.55F)
                    .setNormal((float) d.x, (float) d.y, (float) d.z);
        }

        ps.popPose();
        buffers.endBatch(RenderType.lines());
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui || player.isSpectator()) return;
        ItemStack main = player.getMainHandItem();
        if (!main.is(Breachable.BREACH_SNIPER_ITEM.get())) return;

        GuiGraphics gg = event.getGuiGraphics();
        int w = gg.guiWidth();
        int h = gg.guiHeight();
        int cx = w / 2;
        int cy = h / 2;

        int loaded = BreachSniperItem.getLoadedAmmo(main);
        int maxMag = BreachSniperManager.getMaxMag();
        int reserve = BreachSniperManager.countReserveShells(player);

        if (currentAdsBlend > 0.72F && isLocalScoped()) {
            if (!thermalInitialized) {
                thermalActive = Wave8Config.SNIPER_THERMAL_DEFAULT_ON.get();
                thermalInitialized = true;
            }
            boolean echoBlocksThermal = Wave8Config.ECHO_VISOR_BLOCK_THERMAL_SCOPES.get() && EchoVisorClientState.isBlindActive();
            boolean thermal = !echoBlocksThermal && thermalActive && Wave8Config.SNIPER_THERMAL_ENABLED.get();
            float fade = Mth.clamp((currentAdsBlend - 0.72F) / 0.24F, 0.0F, 1.0F);
            int maskAlpha = Math.round(fade * 0xEA) << 24;

            // 1. Thermal Blue-Shift + Heat Signatures (or crisp Blacksteel subtle glass tint)
            if (thermal) {
                int tintA = Math.round(fade * 0x4A) << 24;
                gg.fill(0, 0, w, h, tintA | 0x061A36);
                if (hasMatrix && mc.level != null && fade > 0.45F) {
                    renderThermalSignatures(gg, mc, player, w, h);
                }
            } else {
                int tintA = Math.round(fade * 0x16) << 24;
                gg.fill(0, 0, w, h, tintA | 0x051218);
            }

            // 2. Scope Outer Circular Mask
            int scopeR = Math.min(w, h) * 44 / 100;
            int bezelCol = maskAlpha | 0x05080D;
            gg.fill(0, 0, w, Math.max(0, cy - scopeR), bezelCol);
            gg.fill(0, Math.min(h, cy + scopeR), w, h, bezelCol);
            gg.fill(0, Math.max(0, cy - scopeR), Math.max(0, cx - scopeR), Math.min(h, cy + scopeR), bezelCol);
            gg.fill(Math.min(w, cx + scopeR), Math.max(0, cy - scopeR), w, Math.min(h, cy + scopeR), bezelCol);

            int diagSteps = 22;
            for (int i = 0; i < diagSteps; i++) {
                float frac = (i + 0.5F) / diagSteps;
                int dy = Math.round(frac * scopeR);
                int allowedX = (int) Math.sqrt(Math.max(0, scopeR * scopeR - dy * dy));
                int bandH = Math.max(1, scopeR / diagSteps + 1);
                int yTop = cy - dy - bandH;
                gg.fill(cx - scopeR, yTop, cx - allowedX, yTop + bandH, bezelCol);
                gg.fill(cx + allowedX, yTop, cx + scopeR, yTop + bandH, bezelCol);
                int yBot = cy + dy;
                gg.fill(cx - scopeR, yBot, cx - allowedX, yBot + bandH, bezelCol);
                gg.fill(cx + allowedX, yBot, cx + scopeR, yBot + bandH, bezelCol);
            }

            // 3. Futuristic Blacksteel Cyan Mil-Dot + Center U-Notch Reticle
            int lineCol = thermal ? 0xCC66EEFF : 0xBB1AE8DC;
            int centerCol = thermal ? 0xFFFF7A22 : 0xFF38FFF5;
            gg.fill(cx - scopeR, cy, cx - 7, cy + 1, lineCol);
            gg.fill(cx + 8, cy, cx + scopeR, cy + 1, lineCol);
            gg.fill(cx, cy - scopeR, cx + 1, cy - 7, lineCol);
            gg.fill(cx, cy + 8, cx + 1, cy + scopeR, lineCol);
            // Center illuminated cyan dot + signature mini U-cradle underneath
            gg.fill(cx - 1, cy - 1, cx + 2, cy + 2, centerCol);
            gg.fill(cx - 4, cy + 4, cx + 5, cy + 5, centerCol);
            gg.fill(cx - 5, cy + 1, cx - 4, cy + 5, centerCol);
            gg.fill(cx + 4, cy + 1, cx + 5, cy + 5, centerCol);

            for (int m = 1; m <= 4; m++) {
                int off = m * 18;
                int tick = (m % 2 == 0) ? 5 : 3;
                gg.fill(cx - off, cy - tick, cx - off + 1, cy + tick + 1, lineCol);
                gg.fill(cx + off, cy - tick, cx + off + 1, cy + tick + 1, lineCol);
                gg.fill(cx - tick, cy + off, cx + tick + 1, cy + off + 1, lineCol);
            }

            // 4. Live Laser Rangefinder + Scope Telemetry
            String rangeStr = computeRangefinderText(mc.level, player);
            int hudColor = thermal ? 0xFF66EEFF : 0xFF42F5E9;
            gg.drawString(mc.font, "RNG " + rangeStr, cx + 16, cy + 16, hudColor, true);
            String ammoCol = loaded > 0 ? "§b" : "§c";
            gg.drawString(mc.font, "HE " + ammoCol + loaded + "§7/" + maxMag + "  §8[§f" + (reserve >= 999 ? "INF" : reserve) + "§8]", cx - 92, cy + 16, 0xFFFFFF, true);

            if (Wave8Config.SNIPER_THERMAL_ENABLED.get()) {
                String thermLabel = echoBlocksThermal
                        ? "§c" + I18n.get("hud.breachable.echo_visor.ir_blocked")
                        : (thermal
                                ? "§b[V] " + I18n.get("hud.breachable.sniper_thermal_on")
                                : "§7[V] " + I18n.get("hud.breachable.sniper_thermal_off"));
                gg.drawCenteredString(mc.font, thermLabel, cx, cy - scopeR + 12, 0xFFFFFF);
            }
        } else {
            // Compact bottom-right Blacksteel weapon/ammo HUD pill when unscoped
            int boxW = 136;
            int boxH = isReloading() ? 36 : 28;
            int bx = w - boxW - 10;
            int by = h - boxH - 10;
            gg.fill(bx, by, bx + boxW, by + boxH, 0xCC0D121D);
            gg.renderOutline(bx, by, boxW, boxH, 0xFF28D8CE);
            gg.drawString(mc.font, "§b§lM99-HE", bx + 6, by + 5, 0xFFFFFF, false);
            String ammoTxt = (loaded > 0 ? "§f" : "§c") + loaded + "§7/" + maxMag + " §8| §e" + (reserve >= 999 ? "INF" : reserve);
            gg.drawString(mc.font, ammoTxt, bx + boxW - mc.font.width(ammoTxt) - 6, by + 5, 0xFFFFFF, false);

            if (isReloading()) {
                float p = getReloadProgress();
                gg.drawString(mc.font, "§b" + I18n.get("hud.breachable.sniper_reloading"), bx + 6, by + 16, 0xFFFFFF, false);
                int barW = boxW - 12;
                gg.fill(bx + 6, by + 27, bx + 6 + barW, by + 31, 0xFF1A2233);
                gg.fill(bx + 6, by + 27, bx + 6 + Math.round(barW * p), by + 31, 0xFF28F0E6);
            } else {
                String hint = I18n.get("hud.breachable.sniper_hint");
                gg.drawString(mc.font, "§7" + hint, bx + 6, by + 16, 0xAAAAAA, false);
            }
        }

        // Crisp hitmarker X on direct hit
        long hitAge = System.currentTimeMillis() - lastHitmarkerMs;
        if (hitAge >= 0L && hitAge < 220L) {
            int col = lastHitHeadshot ? 0xFFFF3333 : 0xFF38FFF5;
            for (int d = 4; d <= 9; d++) {
                gg.fill(cx - d, cy - d, cx - d + 1, cy - d + 1, col);
                gg.fill(cx + d, cy - d, cx + d + 1, cy - d + 1, col);
                gg.fill(cx - d, cy + d, cx - d + 1, cy + d + 1, col);
                gg.fill(cx + d, cy + d, cx + d + 1, cy + d + 1, col);
            }
        }
    }

    private static void renderThermalSignatures(GuiGraphics gg, Minecraft mc, LocalPlayer viewer, int w, int h) {
        ClientLevel level = mc.level;
        if (level == null) return;
        double range = Wave8Config.SNIPER_THERMAL_RANGE.get();
        double rangeSq = range * range;
        boolean throughWalls = Wave8Config.SNIPER_THERMAL_THROUGH_WALLS.get();
        Vec3 eye = viewer.getEyePosition();
        AABB box = new AABB(eye, eye).inflate(range);

        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (target == viewer || !target.isAlive() || target.isSpectator()) continue;
            if (target instanceof ReconDroneEntity) continue;
            if (!(target instanceof Player) && !(target instanceof SquadMinionEntity)) continue;
            if (target.position().distanceToSqr(eye) > rangeSq) continue;

            Vec3 head = target.getEyePosition();
            Vec3 chest = target.position().add(0.0, target.getBbHeight() * 0.55, 0.0);
            if (!throughWalls) {
                if (!hasVisualLos(level, viewer, eye, head) && !hasVisualLos(level, viewer, eye, chest)) {
                    continue;
                }
            }

            int[] topPx = project(target.position().add(0.0, target.getBbHeight() + 0.05, 0.0), w, h);
            int[] botPx = project(target.position(), w, h);
            if (topPx == null || botPx == null) continue;

            int midX = (topPx[0] + botPx[0]) / 2;
            int minY = Math.min(topPx[1], botPx[1]);
            int maxY = Math.max(topPx[1], botPx[1]);
            int boxH = Mth.clamp(maxY - minY, 10, 190);
            int boxW = Math.max(6, Math.round(boxH * 0.42F));
            int x0 = midX - boxW / 2;
            int x1 = midX + boxW / 2;
            int y0 = minY;
            int y1 = minY + boxH;

            gg.fill(x0 - 1, y0 - 1, x1 + 1, y1 + 1, 0x55FF4500);
            gg.fill(x0, y0, x1, y1, 0x99FF9911);
            int corePadX = Math.max(1, boxW / 5);
            int corePadY = Math.max(2, boxH / 6);
            gg.fill(x0 + corePadX, y0 + corePadY, x1 - corePadX, y1 - corePadY, 0xCCFFF4B0);
            int headH = Math.max(3, boxH / 5);
            gg.fill(midX - Math.max(2, boxW / 4), y0 + 1, midX + Math.max(2, boxW / 4), y0 + 1 + headH, 0xEEFFFFFF);
        }
    }

    private static boolean hasVisualLos(ClientLevel level, LocalPlayer viewer, Vec3 from, Vec3 to) {
        double dist = from.distanceTo(to);
        BlockHitResult clip = level.clip(new ClipContext(
                from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, viewer
        ));
        if (clip.getType() == HitResult.Type.MISS) return true;
        return clip.getLocation().distanceTo(from) + 0.35 >= dist;
    }

    private static int[] project(Vec3 worldPos, int w, int h) {
        Vector4f clip = new Vector4f(
                (float) (worldPos.x - lastCamPos.x),
                (float) (worldPos.y - lastCamPos.y),
                (float) (worldPos.z - lastCamPos.z),
                1.0f
        );
        clip.mul(LAST_MODEL_VIEW);
        clip.mul(LAST_PROJECTION);
        if (clip.w <= 0.05f) return null;
        float invW = 1.0f / clip.w;
        float ndcX = clip.x * invW;
        float ndcY = clip.y * invW;
        if (Math.abs(ndcX) > 1.1f || Math.abs(ndcY) > 1.1f) return null;
        int sx = Math.round((ndcX * 0.5f + 0.5f) * w);
        int sy = Math.round((0.5f - ndcY * 0.5f) * h);
        return new int[]{sx, sy};
    }

    private static String computeRangefinderText(ClientLevel level, LocalPlayer player) {
        if (level == null) return "---";
        double maxR = Wave8Config.SNIPER_MAX_RANGE.get();
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().normalize().scale(maxR));
        BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() == HitResult.Type.MISS) return ">120m";
        double d = eye.distanceTo(hit.getLocation());
        return String.format("%.1fm", d);
    }
}
