package com.example.breachable;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector4f;

/**
 * Client HUD & 3D Sacrifice Warning Beacon for Regicide (Wave 28a).
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class RegicideClientHud {
    private static final Matrix4f LAST_MV = new Matrix4f();
    private static final Matrix4f LAST_PROJ = new Matrix4f();
    private static Vec3 lastCamPos = Vec3.ZERO;
    private static boolean hasMatrix = false;

    private RegicideClientHud() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        RegicideClientState.clear();
        hasMatrix = false;
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        RegicideSyncPayload p = RegicideClientState.getLatest();
        if (!p.hasBeacon()) return;

        LAST_MV.set(event.getModelViewMatrix());
        LAST_PROJ.set(event.getProjectionMatrix());
        lastCamPos = event.getCamera().getPosition();
        hasMatrix = true;

        Matrix4fStack mvStack = RenderSystem.getModelViewStack();
        mvStack.pushMatrix();
        mvStack.set(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();

        try {
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShader(GameRenderer::getRendertypeLinesShader);
            RenderSystem.lineWidth(2.6F);

            PoseStack ps = event.getPoseStack();
            ps.pushPose();
            ps.translate(-lastCamPos.x, -lastCamPos.y, -lastCamPos.z);
            Matrix4f mat = ps.last().pose();

            float pulse = 0.5F + 0.5F * Mth.sin(System.currentTimeMillis() * 0.018F);
            float r = 0.34F + pulse * 0.14F;

            BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL);
            // Pulsing crimson-gold through-wall diamond beacon above sacrificing Regicide
            emitDiamond(buf, mat, p.beaconX(), p.beaconY(), p.beaconZ(), r, 1.0F, 0.22F, 0.18F, 0.96F);
            emitDiamond(buf, mat, p.beaconX(), p.beaconY(), p.beaconZ(), r * 0.55F, 1.0F, 0.82F, 0.22F, 0.96F);
            MeshData mesh = buf.build();
            if (mesh != null) {
                BufferUploader.drawWithShader(mesh);
            }
            ps.popPose();
        } finally {
            RenderSystem.lineWidth(1.0F);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            mvStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        RegicideSyncPayload p = RegicideClientState.getLatest();
        if (!p.isAnyActive()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;

        GuiGraphics gg = event.getGuiGraphics();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int cx = sw / 2;
        int cy = sh / 2;
        long now = System.currentTimeMillis();
        float pulse = 0.5F + 0.5F * Mth.sin(now * 0.015F);

        // 1. Regicide's own tactical HUD (Locking / Locked / Sacrificing)
        if (p.ownState() == 1) {
            // Live lock-on progress bar below crosshair
            int bw = 132;
            int bx = cx - bw / 2;
            int by = cy + 26;
            gg.fill(bx - 2, by - 14, bx + bw + 2, by + 12, 0xCC0D0A10);
            gg.renderOutline(bx - 2, by - 14, bw + 4, 26, p.targetIsKing() ? 0xEEFFCC33 : 0xCCFF3B47);

            String tag = (p.targetIsKing() ? "§6♔ " : "§c♜ ") + p.targetName()
                    + (p.throughMira() ? " §b[MIRA]" : "");
            gg.drawCenteredString(mc.font, tag, cx, by - 11, 0xFFFFFF);

            gg.fill(bx, by, bx + bw, by + 6, 0xFF1F161A);
            int fillW = Math.round(bw * Mth.clamp(p.lockProgress(), 0.0F, 1.0F));
            int barCol = p.targetIsKing() ? 0xFFFFCC22 : 0xFFFF3344;
            gg.fill(bx, by, bx + fillW, by + 6, barCol);
        } else if (p.ownState() == 2) {
            // Completed lock badge (bottom-center above hotbar)
            int bw = 200;
            int bx = cx - bw / 2;
            int by = sh - 66;
            gg.fill(bx, by, bx + bw, by + 22, 0xCC160A0D);
            gg.renderOutline(bx, by, bw, 22, p.targetIsKing() ? 0xEEFFCC22 : 0xDDFF3344);
            String line1 = I18n.get("hud.breachable.regicide.locked_target", p.targetName())
                    + (p.targetIsKing() ? " §6[♔ KING]" : "");
            gg.drawCenteredString(mc.font, line1, cx, by + 3, 0xFFFFDD66);
            gg.drawCenteredString(mc.font, I18n.get("hud.breachable.regicide.sacrifice_hint"), cx, by + 13, 0xFFCCCCCC);
        } else if (p.ownState() == 3) {
            // Dramatic 2.5s Sacrifice Countdown Bar
            int bw = 186;
            int bx = cx - bw / 2;
            int by = cy + 30;
            float frac = 1.0F - Mth.clamp(p.sacrificeRemTicks() / (float) Math.max(1, p.sacrificeMaxTicks()), 0.0F, 1.0F);
            String secs = String.format("%.1fs", p.sacrificeRemTicks() / 20.0F);
            gg.fill(bx - 3, by - 16, bx + bw + 3, by + 14, 0xDD1A0608);
            gg.renderOutline(bx - 3, by - 16, bw + 6, 30, 0xFFFF3322);
            gg.drawCenteredString(mc.font, I18n.get("hud.breachable.regicide.sacrificing_bar", secs), cx, by - 12, 0xFFFFCC33);
            gg.fill(bx, by, bx + bw, by + 7, 0xFF280D10);
            gg.fill(bx, by, bx + Math.round(bw * frac), by + 7, 0xFFFF3828);
        }

        // 2. Victim Warnings (Being Locked / Locked / Incoming Sacrifice!)
        if (p.enemySacrificing()) {
            int bw = 236;
            int bx = cx - bw / 2;
            int by = 32;
            int border = (pulse > 0.5F) ? 0xFFFF2222 : 0xFFFFCC22;
            gg.fill(bx, by, bx + bw, by + 28, 0xDD240508);
            gg.renderOutline(bx, by, bw, 28, border);
            String secs = String.format("%.1fs", p.enemySacrificeRemTicks() / 20.0F);
            gg.drawCenteredString(mc.font, I18n.get("hud.breachable.regicide.incoming_sacrifice", p.enemyRegicideName(), secs), cx, by + 5, 0xFFFF4444);
            gg.drawCenteredString(mc.font, I18n.get("hud.breachable.regicide.interrupt_hint"), cx, by + 16, 0xFFFFEE88);

            // Project 3D beacon text tag onto screen
            if (p.hasBeacon() && hasMatrix) {
                Vector4f clip = new Vector4f(
                        (float) (p.beaconX() - lastCamPos.x),
                        (float) (p.beaconY() + 0.35 - lastCamPos.y),
                        (float) (p.beaconZ() - lastCamPos.z),
                        1.0F
                );
                LAST_MV.transform(clip);
                LAST_PROJ.transform(clip);
                if (clip.w > 0.08F) {
                    float ndcX = clip.x / clip.w;
                    float ndcY = clip.y / clip.w;
                    if (ndcX >= -1.05F && ndcX <= 1.05F && ndcY >= -1.05F && ndcY <= 1.05F) {
                        int sx = (int) ((ndcX * 0.5F + 0.5F) * sw);
                        int sy = (int) ((1.0F - (ndcY * 0.5F + 0.5F)) * sh);
                        String lbl = "§c§l♜ REGICIDE [" + secs + "]";
                        int tw = mc.font.width(lbl);
                        gg.fill(sx - tw / 2 - 3, sy - 2, sx + tw / 2 + 3, sy + 10, 0xAA240406);
                        gg.drawCenteredString(mc.font, lbl, sx, sy, 0xFFFF5544);
                    }
                }
            }
        } else if (p.beingLockedByEnemy()) {
            int bw = 200;
            int bx = cx - bw / 2;
            int by = 34;
            gg.fill(bx, by, bx + bw, by + 24, 0xCC22060A);
            gg.renderOutline(bx, by, bw, 24, (pulse > 0.5F) ? 0xFFFF3344 : 0xAAFF3344);
            gg.drawCenteredString(mc.font, I18n.get("hud.breachable.regicide.being_locked"), cx, by + 4, 0xFFFF5555);
            gg.fill(bx + 8, by + 16, bx + bw - 8, by + 20, 0xFF2B1014);
            gg.fill(bx + 8, by + 16, bx + 8 + Math.round((bw - 16) * Mth.clamp(p.enemyLockProgress(), 0.0F, 1.0F)), by + 20, 0xFFFF3344);
        } else if (p.lockedByEnemy()) {
            int bw = 206;
            int bx = cx - bw / 2;
            int by = 34;
            gg.fill(bx, by, bx + bw, by + 16, 0xBB1E070A);
            gg.renderOutline(bx, by, bw, 16, 0xCCFF3B47);
            gg.drawCenteredString(mc.font, I18n.get("hud.breachable.regicide.locked_warning"), cx, by + 4, 0xFFFF7766);
        }
    }

    private static void emitDiamond(BufferBuilder buf, Matrix4f mat, double x, double y, double z, float r, float cr, float cg, float cb, float ca) {
        float fx = (float) x, fy = (float) y, fz = (float) z;
        emitLine(buf, mat, fx, fy + r, fz, fx + r, fy, fz, cr, cg, cb, ca);
        emitLine(buf, mat, fx, fy + r, fz, fx - r, fy, fz, cr, cg, cb, ca);
        emitLine(buf, mat, fx, fy + r, fz, fx, fy, fz + r, cr, cg, cb, ca);
        emitLine(buf, mat, fx, fy + r, fz, fx, fy, fz - r, cr, cg, cb, ca);
        emitLine(buf, mat, fx, fy - r, fz, fx + r, fy, fz, cr, cg, cb, ca);
        emitLine(buf, mat, fx, fy - r, fz, fx - r, fy, fz, cr, cg, cb, ca);
        emitLine(buf, mat, fx, fy - r, fz, fx, fy, fz + r, cr, cg, cb, ca);
        emitLine(buf, mat, fx, fy - r, fz, fx, fy, fz - r, cr, cg, cb, ca);
        emitLine(buf, mat, fx + r, fy, fz, fx, fy, fz + r, cr, cg, cb, ca);
        emitLine(buf, mat, fx, fy, fz + r, fx - r, fy, fz, cr, cg, cb, ca);
        emitLine(buf, mat, fx - r, fy, fz, fx, fy, fz - r, cr, cg, cb, ca);
        emitLine(buf, mat, fx, fy, fz - r, fx + r, fy, fz, cr, cg, cb, ca);
    }

    private static void emitLine(BufferBuilder buf, Matrix4f mat, float x1, float y1, float z1, float x2, float y2, float z2, float r, float g, float b, float a) {
        float dx = x2 - x1, dy = y2 - y1, dz = z2 - z1;
        float len = Mth.sqrt(dx * dx + dy * dy + dz * dz);
        float nx = len > 1e-5F ? dx / len : 0.0F;
        float ny = len > 1e-5F ? dy / len : 1.0F;
        float nz = len > 1e-5F ? dz / len : 0.0F;
        buf.addVertex(mat, x1, y1, z1).setColor(r, g, b, a).setNormal(nx, ny, nz);
        buf.addVertex(mat, x2, y2, z2).setColor(r, g, b, a).setNormal(nx, ny, nz);
    }
}
