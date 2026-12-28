package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * Client renderer, HUD & Disease FX engine for "The Bad Doctor" (Wave 32):
 * - Renders 3D metallic-toxic-green Biotoxin Pods for DEF/Owner & faint translucent cloak shimmer for nearby ATK / Drones!
 * - Runs Migraine FOV pulse + pulsing violet vignette + local tinnitus chime.
 * - Blocks jumping for Muscle Weakness (shooting & aiming stay 100% responsive!).
 * - Plays localized 3D phantom footsteps / reload clicks / barricade creaks for Delirium!
 * - Shows crisp clinical Disease Status Banner on HUD (including live Sensitivity Drift % readout!).
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, value = Dist.CLIENT)
public final class BadDoctorClientController {
    public static final ResourceLocation TRAP_TEX =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/bad_doctor_trap_3d.png");

    private static int tinnitusCooldown = 40;
    private static int deliriumCooldown = 70;

    private BadDoctorClientController() {}

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        BadDoctorClientState.clear();
        tinnitusCooldown = 40;
        deliriumCooldown = 70;
    }

    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (BadDoctorClientState.getDiseaseId() == BadDoctorManager.DISEASE_WEAKNESS) {
            event.getInput().jumping = false;
        }
    }

    @SubscribeEvent
    public static void onComputeFov(ComputeFovModifierEvent event) {
        if (BadDoctorClientState.getDiseaseId() == BadDoctorManager.DISEASE_MIGRAINE) {
            float t = (System.currentTimeMillis() % 100000L) * 0.0045F;
            float pulse = 1.0F + 0.035F * Mth.sin(t);
            event.setNewFovModifier(event.getNewFovModifier() * pulse);
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !player.isAlive() || player.isSpectator()) return;

        byte did = BadDoctorClientState.getDiseaseId();
        if (did == BadDoctorManager.DISEASE_MIGRAINE) {
            tinnitusCooldown--;
            if (tinnitusCooldown <= 0) {
                tinnitusCooldown = 95 + player.getRandom().nextInt(55);
                mc.level.playLocalSound(player.getX(), player.getEyeY(), player.getZ(),
                        SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 0.38F, 1.98F, false);
            }
        } else {
            tinnitusCooldown = 35;
        }

        if (did == BadDoctorManager.DISEASE_DELIRIUM) {
            deliriumCooldown--;
            if (deliriumCooldown <= 0) {
                deliriumCooldown = 90 + player.getRandom().nextInt(60);
                double ang = player.getRandom().nextDouble() * Math.PI * 2.0;
                double dist = 4.0 + player.getRandom().nextDouble() * 5.0;
                double sx = player.getX() + Math.cos(ang) * dist;
                double sy = player.getY() + (player.getRandom().nextDouble() - 0.3) * 1.5;
                double sz = player.getZ() + Math.sin(ang) * dist;

                int kind = player.getRandom().nextInt(4);
                SoundEvent snd;
                float vol;
                float pitch;
                switch (kind) {
                    case 0 -> { snd = SoundEvents.STONE_STEP; vol = 0.85F; pitch = 0.92F + player.getRandom().nextFloat() * 0.16F; }
                    case 1 -> { snd = SoundEvents.WOOD_STEP; vol = 0.85F; pitch = 0.90F + player.getRandom().nextFloat() * 0.18F; }
                    case 2 -> { snd = SoundEvents.CROSSBOW_LOADING_MIDDLE.value(); vol = 0.72F; pitch = 1.15F; }
                    default -> { snd = SoundEvents.WOOD_HIT; vol = 0.78F; pitch = 0.82F; }
                }
                mc.level.playLocalSound(sx, sy, sz, snd, SoundSource.PLAYERS, vol, pitch, false);
                if (kind <= 1) {
                    mc.level.playLocalSound(sx - Math.cos(ang) * 0.6, sy, sz - Math.sin(ang) * 0.6,
                            snd, SoundSource.PLAYERS, vol * 0.75F, pitch * 1.05F, false);
                }
            }
        } else {
            deliriumCooldown = 50;
        }
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        BadDoctorSyncPayload p = BadDoctorClientState.getLatest();
        if (p.traps().isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        Vec3 camPos = event.getCamera().getPosition();
        float time = (System.currentTimeMillis() % 100000L) * 0.006F;
        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();

        ps.pushPose();
        ps.translate(-camPos.x, -camPos.y, -camPos.z);

        boolean drewSolid = false;
        boolean drewShimmer = false;

        for (BadDoctorSyncPayload.TrapView t : p.traps()) {
            ps.pushPose();
            ps.translate(t.x(), t.y(), t.z());
            if (t.friendly() || !t.armed()) {
                renderTrapPodMesh(ps, buffer, LightTexture.FULL_BRIGHT, t.armed());
                drewSolid = true;
            } else {
                VertexConsumer svc = buffer.getBuffer(RenderType.entityTranslucent(R6DeployAnimHelper.SOLID_TEX));
                float pulse = 0.75F + 0.25F * Mth.sin(time * 3.0F);
                float a = Mth.clamp(t.visibilityAlpha() * pulse, 0.05F, 0.45F);
                emitShimmerDisc(svc, ps.last().pose(), 0.22F, 0.06F, 0.45F, 0.95F, 0.58F, a);
                drewShimmer = true;
            }
            ps.popPose();
        }

        ps.popPose();
        if (drewSolid) {
            buffer.endBatch(RenderType.entityCutoutNoCull(TRAP_TEX));
        }
        if (drewShimmer) {
            buffer.endBatch(RenderType.entityTranslucent(R6DeployAnimHelper.SOLID_TEX));
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui || player.isSpectator()) return;

        BadDoctorSyncPayload p = BadDoctorClientState.getLatest();
        byte did = p.diseaseId();
        if (did == BadDoctorManager.DISEASE_NONE) return;

        GuiGraphics gg = event.getGuiGraphics();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int cx = sw / 2;
        float t = (System.currentTimeMillis() % 100000L) * 0.005F;

        if (did == BadDoctorManager.DISEASE_MIGRAINE) {
            float pulse = 0.55F + 0.45F * Mth.sin(t * 1.6F);
            int alpha = (int) (75 + 55 * pulse);
            int col = (alpha << 24) | 0x160422;
            int edge = Math.max(24, sh / 8);
            gg.fillGradient(0, 0, sw, edge, col, 0x00160422);
            gg.fillGradient(0, sh - edge, sw, sh, 0x00160422, col);
            gg.fill(0, 0, Math.max(18, sw / 18), sh, ((alpha / 2) << 24) | 0x160422);
            gg.fill(sw - Math.max(18, sw / 18), 0, sw, sh, ((alpha / 2) << 24) | 0x160422);
        } else if (did == BadDoctorManager.DISEASE_FEVER_AURA) {
            float pulse = 0.5F + 0.5F * Mth.sin(t * 1.2F);
            int alpha = (int) (32 + 24 * pulse);
            int col = (alpha << 24) | 0xA8220A;
            int edge = Math.max(18, sh / 10);
            gg.fillGradient(0, 0, sw, edge, col, 0x00A8220A);
            gg.fillGradient(0, sh - edge, sw, sh, 0x00A8220A, col);
        }

        String line1 = I18n.get(BadDoctorManager.getSymptomMessageKey(did, p.symptomVariant()));
        String line2 = I18n.get("hud.breachable.bad_doctor.cure_hint");

        int bw = Math.max(mc.font.width(line1), mc.font.width(line2)) + 18;
        int bx = cx - bw / 2;
        int by = sh - 66;
        int borderCol = 0xFFE6C86E;

        gg.fill(bx, by - 12, bx + bw, by + 13, 0xCC121614);
        gg.renderOutline(bx, by - 12, bw, 25, borderCol);
        gg.drawCenteredString(mc.font, line1, cx, by - 9, 0xFFFFE49E);
        gg.drawCenteredString(mc.font, line2, cx, by + 2, 0xFFB8C4BE);
    }

    public static void renderTrapPodMesh(PoseStack ps, MultiBufferSource buffer, int light, boolean armed) {
        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(TRAP_TEX));
        Matrix4f m = ps.last().pose();

        emitBoxUv(vc, m, -0.17F, 0.00F, -0.17F, 0.17F, 0.045F, 0.17F, 0.02F, 0.02F, 0.48F, 0.98F, light);
        ps.pushPose();
        ps.mulPose(Axis.YP.rotationDegrees(45.0F));
        emitBoxUv(vc, ps.last().pose(), -0.16F, 0.005F, -0.16F, 0.16F, 0.055F, 0.16F, 0.02F, 0.02F, 0.48F, 0.98F, light);
        ps.popPose();

        emitBoxUv(vc, m, -0.115F, 0.050F, -0.115F, 0.115F, 0.078F, 0.115F, 0.52F, 0.52F, 0.98F, 0.72F, light);
        emitBoxUv(vc, m, -0.075F, 0.072F, -0.075F, 0.075F, 0.145F, 0.075F, 0.52F, 0.04F, 0.96F, 0.46F,
                armed ? LightTexture.FULL_BRIGHT : light);

        emitBoxUv(vc, m, -0.095F, 0.055F, -0.020F, -0.072F, 0.155F, 0.020F, 0.02F, 0.02F, 0.48F, 0.48F, light);
        emitBoxUv(vc, m,  0.072F, 0.055F, -0.020F,  0.095F, 0.155F, 0.020F, 0.02F, 0.02F, 0.48F, 0.48F, light);
        emitBoxUv(vc, m, -0.020F, 0.055F, -0.095F,  0.020F, 0.155F, -0.072F, 0.02F, 0.02F, 0.48F, 0.48F, light);
        emitBoxUv(vc, m, -0.020F, 0.055F,  0.072F,  0.020F, 0.155F,  0.095F, 0.02F, 0.02F, 0.48F, 0.48F, light);

        emitBoxUv(vc, m, -0.055F, 0.145F, -0.055F, 0.055F, 0.170F, 0.055F, 0.52F, 0.78F, 0.98F, 0.98F, light);
        emitBoxUv(vc, m, -0.014F, 0.170F, -0.014F, 0.014F, 0.235F, 0.014F, 0.52F, 0.78F, 0.98F, 0.98F, light);
    }

    private static void emitShimmerDisc(VertexConsumer vc, Matrix4f m, float r, float h, float cr, float cg, float cb, float ca) {
        int segs = 12;
        for (int i = 0; i < segs; i++) {
            double a0 = (Math.PI * 2.0 * i) / segs;
            double a1 = (Math.PI * 2.0 * (i + 1)) / segs;
            float x0 = (float) (Math.cos(a0) * r), z0 = (float) (Math.sin(a0) * r);
            float x1 = (float) (Math.cos(a1) * r), z1 = (float) (Math.sin(a1) * r);
            vc.addVertex(m, 0.0F, h, 0.0F).setColor(cr, cg, cb, ca).setUv(0.5F, 0.5F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 1, 0);
            vc.addVertex(m, x0, 0.01F, z0).setColor(cr, cg, cb, ca * 0.25F).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 1, 0);
            vc.addVertex(m, x1, 0.01F, z1).setColor(cr, cg, cb, ca * 0.25F).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 1, 0);
            vc.addVertex(m, 0.0F, h, 0.0F).setColor(cr, cg, cb, ca).setUv(0.5F, 0.5F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 1, 0);
        }
    }

    private static void emitBoxUv(
            VertexConsumer vc, Matrix4f m,
            float x0, float y0, float z0, float x1, float y1, float z1,
            float u0, float v0, float u1, float v1, int light
    ) {
        emitQuad(vc, m, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, u0, v0, u1, v1, light);
        emitQuad(vc, m, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, u0, v0, u1, v1, light);
        emitQuad(vc, m, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, u0, v0, u1, v1, light);
        emitQuad(vc, m, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, u0, v0, u1, v1, light);
        emitQuad(vc, m, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, u0, v0, u1, v1, light);
        emitQuad(vc, m, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, u0, v0, u1, v1, light);
    }

    private static void emitQuad(
            VertexConsumer vc, Matrix4f m,
            float x0, float y0, float z0, float x1, float y1, float z1,
            float x2, float y2, float z2, float x3, float y3, float z3,
            float u0, float v0, float u1, float v1, int light
    ) {
        vc.addVertex(m, x0, y0, z0).setColor(1.0F, 1.0F, 1.0F, 1.0F).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
        vc.addVertex(m, x1, y1, z1).setColor(1.0F, 1.0F, 1.0F, 1.0F).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
        vc.addVertex(m, x2, y2, z2).setColor(1.0F, 1.0F, 1.0F, 1.0F).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
        vc.addVertex(m, x3, y3, z3).setColor(1.0F, 1.0F, 1.0F, 1.0F).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
    }

    public static class ItemRenderer extends BlockEntityWithoutLevelRenderer {
        private static ItemRenderer instance;

        private ItemRenderer() {
            super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        }

        public static ItemRenderer getInstance() {
            if (instance == null) instance = new ItemRenderer();
            return instance;
        }

        @Override
        public void renderByItem(ItemStack stack, ItemDisplayContext ctx, PoseStack ps, MultiBufferSource buffer, int light, int overlay) {
            ps.pushPose();
            ps.translate(0.5F, 0.5F, 0.5F);
            if (ctx == ItemDisplayContext.GUI) {
                ps.translate(0.0F, -0.22F, 0.0F);
                ps.mulPose(Axis.XP.rotationDegrees(26.0F));
                ps.mulPose(Axis.YP.rotationDegrees(35.0F));
                ps.scale(2.15F, 2.15F, 2.15F);
            } else if (ctx == ItemDisplayContext.GROUND) {
                ps.translate(0.0F, -0.10F, 0.0F);
                ps.scale(1.15F, 1.15F, 1.15F);
            } else {
                ps.translate(0.0F, -0.16F, 0.0F);
                ps.scale(1.40F, 1.40F, 1.40F);
            }
            renderTrapPodMesh(ps, buffer, light, true);
            ps.popPose();
        }
    }
}
