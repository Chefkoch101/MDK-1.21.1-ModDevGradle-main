package com.example.breachable;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * Renders directional glowing 3D boot prints on the floor (red = fresh, yellow = medium, teal = old),
 * handles Jackal hold-[G] footprint scanning (revealing enemy Kit + static location ping),
 * and projects static 3D location markers through walls for the scanner and teammates.
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class FootprintClientRenderer {
    private static final ResourceLocation WHITE_TEX =
            ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");

    public static final KeyMapping KEY_SCAN_FOOTPRINT = new KeyMapping(
            "key.breachable.scan_footprint",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_G,
            "key.categories.breachable"
    );

    private static final Matrix4f LAST_MODEL_VIEW = new Matrix4f();
    private static final Matrix4f LAST_PROJECTION = new Matrix4f();
    private static Vec3 lastCamPos = Vec3.ZERO;
    private static boolean hasMatrix = false;

    @Nullable private static FootprintSyncPayload.Print aimedPrint = null;
    private static int scanHoldTicks = 0;
    private static boolean scanSentThisHold = false;

    private FootprintClientRenderer() {}

    @EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModEvents {
        private ModEvents() {}

        @SubscribeEvent
        public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
            event.register(KEY_SCAN_FOOTPRINT);
        }
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        FootprintClientState.clear();
        hasMatrix = false;
        aimedPrint = null;
        scanHoldTicks = 0;
        scanSentThisHold = false;
    }

    private static boolean isScanKeyDown(Minecraft mc) {
        if (KEY_SCAN_FOOTPRINT.isUnbound()) return false;
        InputConstants.Key k = KEY_SCAN_FOOTPRINT.getKey();
        long win = mc.getWindow().getWindow();
        if (k.getType() == InputConstants.Type.KEYSYM) {
            return InputConstants.isKeyDown(win, k.getValue());
        } else if (k.getType() == InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(win, k.getValue()) == GLFW.GLFW_PRESS;
        }
        return false;
    }

    @Nullable
    private static FootprintSyncPayload.Print findAimedFootprint(LocalPlayer player) {
        List<FootprintSyncPayload.Print> prints = FootprintClientState.getPrints();
        if (prints.isEmpty()) return null;

        double maxRange = Wave8Config.JACKAL_SCAN_RANGE.get();
        double maxRangeSq = maxRange * maxRange;
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();

        FootprintSyncPayload.Print best = null;
        double bestScore = Double.MAX_VALUE;

        for (FootprintSyncPayload.Print pr : prints) {
            Vec3 pos = new Vec3(pr.x(), pr.y() + 0.04, pr.z());
            Vec3 to = pos.subtract(eye);
            double dSq = to.lengthSqr();
            if (dSq > maxRangeSq || dSq < 0.09) continue;
            double dist = Math.sqrt(dSq);
            double dot = to.scale(1.0 / dist).dot(look);
            // ~16-degree forgiving cone around crosshair
            if (dot < 0.960) continue;
            double anglePenalty = (1.0 - dot) * 40.0 + dist * 0.05;
            if (anglePenalty < bestScore) {
                bestScore = anglePenalty;
                best = pr;
            }
        }
        return best;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.screen != null || !Wave8Config.JACKAL_SCAN_ENABLED.get()
                || !FootprintClientState.isFresh()
                || FootprintClientState.isJammed()
                || FootprintClientState.isEmpDisabled()
                || FootprintClientState.isDamageStatic()) {
            aimedPrint = null;
            scanHoldTicks = 0;
            scanSentThisHold = false;
            return;
        }

        while (KEY_SCAN_FOOTPRINT.consumeClick()) {}

        aimedPrint = findAimedFootprint(player);
        boolean keyDown = isScanKeyDown(mc);
        if (!keyDown) {
            scanHoldTicks = 0;
            scanSentThisHold = false;
            return;
        }
        if (aimedPrint == null) {
            scanHoldTicks = 0;
            return;
        }
        if (scanSentThisHold) return;

        int required = Math.max(5, Wave8Config.JACKAL_SCAN_HOLD_TICKS.get());
        scanHoldTicks++;
        if (scanHoldTicks % 6 == 1 && mc.level != null) {
            float pitch = 0.95f + 0.65f * Mth.clamp(scanHoldTicks / (float) required, 0.0f, 1.0f);
            mc.level.playLocalSound(player.getX(), player.getY(), player.getZ(),
                    SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.35f, pitch, false);
        }

        if (scanHoldTicks >= required) {
            PacketDistributor.sendToServer(new FootprintScanActionPayload(
                    aimedPrint.x(), aimedPrint.y(), aimedPrint.z()
            ));
            scanHoldTicks = 0;
            scanSentThisHold = true;
        }
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;

        // Always record view matrices whenever either Visor OR team scan markers are active
        boolean visorFresh = FootprintClientState.isFresh();
        boolean hasMarkers = !FootprintClientState.getActiveMarkers().isEmpty();
        if (visorFresh || hasMarkers) {
            LAST_MODEL_VIEW.set(event.getModelViewMatrix());
            LAST_PROJECTION.set(event.getProjectionMatrix());
            lastCamPos = event.getCamera().getPosition();
            hasMatrix = true;
        }

        if (!visorFresh) return;
        if (FootprintClientState.isJammed() || FootprintClientState.isEmpDisabled() || FootprintClientState.isDamageStatic()) return;

        List<FootprintSyncPayload.Print> prints = FootprintClientState.getPrints();
        if (prints.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        PoseStack poseStack = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        RenderType rt = RenderType.entityTranslucent(WHITE_TEX);
        VertexConsumer vc = buffers.getBuffer(rt);

        long now = System.currentTimeMillis();
        float pulse = 0.88f + 0.12f * Mth.sin(now * 0.006f);

        for (FootprintSyncPayload.Print pr : prints) {
            boolean isAimed = aimedPrint != null
                    && Math.abs(pr.x() - aimedPrint.x()) < 0.001
                    && Math.abs(pr.z() - aimedPrint.z()) < 0.001;
            float age = Mth.clamp(pr.ageFrac(), 0.0f, 1.0f);
            int[] rgba = isAimed ? new int[]{80, 240, 255, 245} : resolveAgeColor(age, pulse);

            poseStack.pushPose();
            poseStack.translate(pr.x() - cam.x, pr.y() - cam.y + 0.024, pr.z() - cam.z);
            poseStack.mulPose(Axis.YP.rotationDegrees(-pr.yaw()));

            PoseStack.Pose pose = poseStack.last();
            Matrix4f mat = pose.pose();

            float toeShift = pr.leftFoot() ? 0.012f : -0.012f;
            drawFlatQuad(vc, mat, pose,
                    -0.078f + toeShift, 0.02f,
                     0.078f + toeShift, 0.02f,
                     0.064f + toeShift, 0.185f,
                    -0.064f + toeShift, 0.185f,
                    rgba[0], rgba[1], rgba[2], rgba[3]);

            drawFlatQuad(vc, mat, pose,
                    -0.062f, -0.135f,
                     0.062f, -0.135f,
                     0.066f, -0.015f,
                    -0.066f, -0.015f,
                    rgba[0], rgba[1], rgba[2], (int) (rgba[3] * 0.85f));

            poseStack.popPose();
        }

        buffers.endBatch(rt);
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;

        GuiGraphics gg = event.getGuiGraphics();
        int w = gg.guiWidth();
        int h = gg.guiHeight();
        long now = System.currentTimeMillis();

        // 1. Render static 3D Jackal scan ping markers (visible to scanner & teammates even with visor off!)
        List<FootprintClientState.ActiveMarker> markers = FootprintClientState.getActiveMarkers();
        if (!markers.isEmpty() && hasMatrix) {
            renderStaticScanMarkers(gg, mc, markers, w, h, now);
        }

        // 2. Render Eyenox visor overlay & hold-[G] scan progress bar when visor is active
        if (!FootprintClientState.isFresh()) return;

        boolean jammed = FootprintClientState.isJammed();
        boolean emp = FootprintClientState.isEmpDisabled();
        boolean dmgStatic = FootprintClientState.isDamageStatic();

        int tint = (jammed || dmgStatic) ? 0x362C0838 : (emp ? 0x260A1E30 : 0x1A220A3A);
        gg.fill(0, 0, w, h, tint);

        int scanCol = (jammed || dmgStatic) ? 0x24FFCCFF : 0x0CC888FF;
        for (int y = 0; y < h; y += 4) {
            gg.fill(0, y, w, y + 1, scanCol);
        }

        int border = emp ? 0xBB33CCFF : ((jammed || dmgStatic) ? 0xCCFF4488 : 0xAA9E5BFF);
        int pad = 12;
        int c = 18;
        gg.fill(pad, pad, pad + c, pad + 2, border);
        gg.fill(pad, pad, pad + 2, pad + c, border);
        gg.fill(w - pad - c, pad, w - pad, pad + 2, border);
        gg.fill(w - pad - 2, pad, w - pad, pad + c, border);
        gg.fill(pad, h - pad - 2, pad + c, h - pad, border);
        gg.fill(pad, h - pad - c, pad + 2, h - pad, border);
        gg.fill(w - pad - c, h - pad - 2, w - pad, h - pad, border);
        gg.fill(w - pad - 2, h - pad - c, w - pad, h - pad, border);

        String header;
        int headerCol;
        if (emp) {
            header = I18n.get("hud.breachable.visor.emp");
            headerCol = 0x55D8FF;
        } else if (jammed) {
            header = I18n.get("hud.breachable.visor.jammed");
            headerCol = 0xFF5577;
        } else if (dmgStatic) {
            header = I18n.get("hud.breachable.visor.static");
            headerCol = 0xFF66BB;
        } else {
            int count = FootprintClientState.getPrints().size();
            header = count > 0
                    ? I18n.get("hud.breachable.visor.tracking", count)
                    : I18n.get("hud.breachable.visor.active");
            headerCol = 0xCC88FF;
        }
        gg.drawCenteredString(mc.font, header, w / 2, 14, headerCol);

        if (jammed || dmgStatic) {
            int seed = (int) (now / 40L);
            for (int i = 0; i < 22; i++) {
                int hash = (seed * 37 + i * 101) * 0x9E3779B1;
                int sy = Math.abs(hash) % Math.max(1, h - 8);
                int sh = 2 + (Math.abs(hash >> 8) % 8);
                int alpha = 0x35 + (Math.abs(hash >> 16) % 0x55);
                int rgb = (i % 3 == 0) ? 0xD888FF : 0xE6E6EE;
                gg.fill(0, sy, w, Math.min(h, sy + sh), (alpha << 24) | rgb);
            }
            return;
        }

        // Crosshair footprint scan prompt & progress bar
        if (!emp && Wave8Config.JACKAL_SCAN_ENABLED.get() && aimedPrint != null) {
            int cx = w / 2;
            int cy = h / 2;
            String keyLbl = KEY_SCAN_FOOTPRINT.getTranslatedKeyMessage().getString().toUpperCase();
            if (scanHoldTicks > 0) {
                int req = Math.max(5, Wave8Config.JACKAL_SCAN_HOLD_TICKS.get());
                float frac = Mth.clamp(scanHoldTicks / (float) req, 0.0f, 1.0f);
                int bw = 86;
                int bx = cx - bw / 2;
                int by = cy + 18;
                gg.fill(bx - 1, by - 1, bx + bw + 1, by + 7, 0xCC0C1220);
                gg.fill(bx, by, bx + Math.round(bw * frac), by + 6, 0xFF44EEFF);
                gg.drawCenteredString(mc.font, I18n.get("hud.breachable.visor.scanning", Math.round(frac * 100.0f)), cx, by + 10, 0x77EEFF);
            } else {
                String prompt = I18n.get("hud.breachable.visor.scan_prompt", keyLbl);
                int pw = mc.font.width(prompt);
                gg.fill(cx - pw / 2 - 5, cy + 16, cx + pw / 2 + 5, cy + 28, 0xAA140A24);
                gg.drawCenteredString(mc.font, prompt, cx, cy + 18, 0xCC99FF);
            }
        }

        if (!emp) {
            String legend = I18n.get("hud.breachable.visor.legend");
            gg.drawCenteredString(mc.font, legend, w / 2, h - 42, 0xCCBBDD);
        }
    }

    private static void renderStaticScanMarkers(
            GuiGraphics gg,
            Minecraft mc,
            List<FootprintClientState.ActiveMarker> markers,
            int w,
            int h,
            long now
    ) {
        LocalPlayer player = mc.player;
        if (player == null) return;
        float pulse = 0.65f + 0.35f * Mth.sin(now * 0.01f);

        for (FootprintClientState.ActiveMarker m : markers) {
            float totalMs = Math.max(1000.0f, (float) (m.expiresMs() - m.createdMs()));
            float remFrac = Mth.clamp((m.expiresMs() - now) / totalMs, 0.0f, 1.0f);
            float dist = (float) player.getEyePosition().distanceTo(new Vec3(m.x(), m.y(), m.z()));

            Vector4f clip = new Vector4f(
                    (float) (m.x() - lastCamPos.x),
                    (float) (m.y() - lastCamPos.y),
                    (float) (m.z() - lastCamPos.z),
                    1.0f
            );
            clip.mul(LAST_MODEL_VIEW);
            clip.mul(LAST_PROJECTION);

            boolean behind = clip.w <= 0.05f;
            float invW = 1.0f / Math.max(0.05f, Math.abs(clip.w));
            float ndcX = clip.x * invW;
            float ndcY = clip.y * invW;
            if (behind) {
                ndcX = -ndcX;
                ndcY = -ndcY;
            }

            boolean onScreen = !behind && Math.abs(ndcX) <= 1.02f && Math.abs(ndcY) <= 1.02f;
            int sx = Math.round((ndcX * 0.5f + 0.5f) * w);
            int sy = Math.round((0.5f - ndcY * 0.5f) * h);

            int accent = Math.round(pulse * 220) << 24 | 0xFF3355;

            if (onScreen) {
                int r = 10;
                // Crisp red/violet static ping bracket
                gg.fill(sx - r, sy - r, sx + r + 1, sy - r + 1, accent);
                gg.fill(sx - r, sy + r, sx + r + 1, sy + r + 1, accent);
                gg.fill(sx - r, sy - r, sx - r + 1, sy + r + 1, accent);
                gg.fill(sx + r, sy - r, sx + r + 1, sy + r + 1, accent);
                gg.fill(sx - 2, sy - 2, sx + 3, sy + 3, 0xEEFF3355);
                gg.fill(sx - 1, sy - 1, sx + 2, sy + 2, 0xFFFFFFFF);

                // Kit Name + Player + Distance card above marker
                String kitLine = "§c✦ §6" + m.kitName().toUpperCase();
                String subLine = "§f" + m.targetName() + " §7" + String.format("%.1fm", dist);
                int cw = Math.max(mc.font.width(kitLine), mc.font.width(subLine)) + 10;
                int bx = sx - cw / 2;
                int by = sy - r - 25;
                gg.fill(bx, by, bx + cw, by + 22, 0xCC120A18);
                gg.renderOutline(bx, by, cw, 22, 0xCCFF4466);
                gg.drawCenteredString(mc.font, kitLine, sx, by + 2, 0xFFFFFF);
                gg.drawCenteredString(mc.font, subLine, sx, by + 12, 0xDDDDDD);
                // Timer bar along bottom edge of card
                gg.fill(bx + 1, by + 20, bx + 1 + Math.round((cw - 2) * remFrac), by + 21, 0xFFCC66FF);
            } else {
                // Edge indicator arrow + kit tag when marker is off-screen
                int cx = Mth.clamp(sx, 26, w - 26);
                int cy = Mth.clamp(sy, 32, h - 26);
                gg.fill(cx - 4, cy - 4, cx + 5, cy + 5, 0xDDFF3355);
                gg.fill(cx - 1, cy - 1, cx + 2, cy + 2, 0xFFFFFFFF);
                gg.drawCenteredString(mc.font, "§6" + m.kitName(), cx, cy + 7, 0xFFCC66);
            }
        }
    }

    private static int[] resolveAgeColor(float age, float pulse) {
        int r, g, b;
        if (age < 0.28f) {
            float t = age / 0.28f;
            r = 255;
            g = Math.round(Mth.lerp(t, 45.0f, 165.0f));
            b = Math.round(Mth.lerp(t, 50.0f, 25.0f));
        } else if (age < 0.62f) {
            float t = (age - 0.28f) / 0.34f;
            r = Math.round(Mth.lerp(t, 255.0f, 185.0f));
            g = Math.round(Mth.lerp(t, 165.0f, 235.0f));
            b = Math.round(Mth.lerp(t, 25.0f, 75.0f));
        } else {
            float t = (age - 0.62f) / 0.38f;
            r = Math.round(Mth.lerp(t, 185.0f, 45.0f));
            g = Math.round(Mth.lerp(t, 235.0f, 210.0f));
            b = Math.round(Mth.lerp(t, 75.0f, 195.0f));
        }
        float alphaFade = age > 0.75f ? Mth.clamp(1.0f - (age - 0.75f) / 0.25f, 0.12f, 1.0f) : 1.0f;
        int a = Mth.clamp(Math.round(215.0f * alphaFade * pulse), 25, 235);
        return new int[]{r, g, b, a};
    }

    private static void drawFlatQuad(
            VertexConsumer vc,
            Matrix4f mat,
            PoseStack.Pose pose,
            float x0, float z0,
            float x1, float z1,
            float x2, float z2,
            float x3, float z3,
            int r, int g, int b, int a
    ) {
        vc.addVertex(mat, x0, 0f, z0).setColor(r, g, b, a).setUv(0f, 1f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0f, 1f, 0f);
        vc.addVertex(mat, x1, 0f, z1).setColor(r, g, b, a).setUv(1f, 1f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0f, 1f, 0f);
        vc.addVertex(mat, x2, 0f, z2).setColor(r, g, b, a).setUv(1f, 0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0f, 1f, 0f);
        vc.addVertex(mat, x3, 0f, z3).setColor(r, g, b, a).setUv(0f, 0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0f, 1f, 0f);
    }
}
