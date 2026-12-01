package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.List;

/**
 * Renders directional glowing 3D boot prints on the floor (red = fresh, yellow = medium, teal = old)
 * plus the violet Eyenox visor HUD with damage/Mute/EMP interference.
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class FootprintClientRenderer {
    private static final ResourceLocation WHITE_TEX =
            ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");

    private FootprintClientRenderer() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        FootprintClientState.clear();
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        if (!FootprintClientState.isFresh()) return;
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
            float age = Mth.clamp(pr.ageFrac(), 0.0f, 1.0f);
            int[] rgba = resolveAgeColor(age, pulse);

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
        if (!FootprintClientState.isFresh()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;

        GuiGraphics gg = event.getGuiGraphics();
        int w = gg.guiWidth();
        int h = gg.guiHeight();
        boolean jammed = FootprintClientState.isJammed();
        boolean emp = FootprintClientState.isEmpDisabled();
        boolean dmgStatic = FootprintClientState.isDamageStatic();
        long now = System.currentTimeMillis();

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

        if (!emp) {
            String legend = I18n.get("hud.breachable.visor.legend");
            gg.drawCenteredString(mc.font, legend, w / 2, h - 22, 0xCCBBDD);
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
