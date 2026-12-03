package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

public final class R6DeployAnimHelper {

    public static final ResourceLocation SOLID_TEX =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/reinforcement_solid.png");

    private R6DeployAnimHelper() {}

    public static float[] computeBarricadeRig(float progress) {
        float p = Mth.clamp(progress, 0.0F, 1.0F);
        if (p < 0.42F) {
            float t = p / 0.42F;
            float y = Mth.lerp(t, 0.40F, -0.16F);
            return new float[] { -0.26F, y, -0.50F, 8.0F, 0.26F, y, -0.50F, 0.0F };
        }

        float phase = (p - 0.42F) / 0.58F;
        int strikeIdx = Math.min(2, (int) (phase * 3.0F));
        float local = (phase * 3.0F) - strikeIdx;

        float targetX = (strikeIdx == 0) ? 0.12F : (strikeIdx == 1 ? 0.30F : 0.18F);
        float targetY = (strikeIdx == 0) ? -0.14F : (strikeIdx == 1 ? -0.02F : -0.26F);

        float thrust;
        float impact = 0.0F;
        if (local < 0.40F) {
            thrust = -0.14F * (local / 0.40F);
        } else if (local < 0.62F) {
            float k = (local - 0.40F) / 0.22F;
            thrust = Mth.lerp(k, -0.14F, 0.16F);
            impact = Mth.sin(k * Mth.PI);
        } else {
            float k = (local - 0.62F) / 0.38F;
            thrust = Mth.lerp(k, 0.16F, 0.0F);
        }

        float leftX = -0.10F;
        float leftY = 0.16F + impact * 0.015F;
        float leftZ = -0.44F;
        float leftRoll = -48.0F;

        float rightX = targetX;
        float rightY = targetY + impact * 0.025F;
        float rightZ = -0.50F - thrust;

        return new float[] { leftX, leftY, leftZ, leftRoll, rightX, rightY, rightZ, impact };
    }

    public static float[] computeReinforcementRig(float progress) {
        float p = Mth.clamp(progress, 0.0F, 1.0F);
        if (p < 0.38F) {
            float t = p / 0.38F;
            float y = Mth.lerp(t, -0.36F, 0.06F);
            float spread = Mth.lerp(t, 0.14F, 0.28F);
            return new float[] { -spread, y, -0.50F, spread, y, -0.50F, Mth.lerp(t, 14.0F, 0.0F) };
        } else if (p < 0.72F) {
            float t = (p - 0.38F) / 0.34F;
            float y = Mth.lerp(t, -0.10F, 0.24F);
            return new float[] { -0.09F, y, -0.48F, 0.09F, y + 0.02F, -0.48F, Mth.lerp(t, 0.0F, -10.0F) };
        } else {
            float t = (p - 0.72F) / 0.28F;
            float leverArc = Mth.clamp(t * 1.15F, 0.0F, 1.0F);
            float rightY = Mth.lerp(leverArc, 0.26F, -0.16F);
            float rightX = Mth.lerp(leverArc, 0.34F, 0.22F);
            float rightZ = Mth.lerp(Mth.sin(leverArc * Mth.PI), -0.46F, -0.34F);
            return new float[] { -0.30F, -0.22F, -0.46F, rightX, rightY, rightZ, Mth.lerp(leverArc, -6.0F, 4.0F) };
        }
    }

    public static void renderWorldReinforcement(
            PoseStack ps, MultiBufferSource buffer,
            int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
            Direction frontFace, float progress
    ) {
        float p = Mth.clamp(progress, 0.0F, 1.0F);
        float wallHeight = (maxY - minY + 1.0F);
        float riseFrac = p < 0.38F
                ? Mth.lerp(p / 0.38F, 0.08F, 0.52F)
                : (p < 0.72F ? Mth.lerp((p - 0.38F) / 0.34F, 0.52F, 1.00F) : 1.00F);
        float currentTopY = minY + wallHeight * riseFrac;

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(SOLID_TEX));
        Matrix4f mat = ps.last().pose();
        int light = LightTexture.FULL_BRIGHT;

        emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, 0.03,
                minY, currentTopY, 0.0F, 1.0F, 0.23F, 0.25F, 0.28F, light);

        double barBottom = Math.max(minY, currentTopY - 0.36);
        emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, 0.045,
                barBottom, currentTopY, 0.0F, 1.0F, 0.64F, 0.20F, 0.18F, light);

        emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, 0.060,
                currentTopY - 0.18, currentTopY - 0.08, 0.38F, 0.62F, 0.44F, 0.34F, 0.26F, light);

        if (riseFrac > 0.30F) {
            for (float h = 0.25F; h < riseFrac - 0.14F; h += 0.28F) {
                double hy = minY + wallHeight * h;
                emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, 0.052,
                        hy - 0.07, hy + 0.07, 0.12F, 0.34F, 0.62F, 0.20F, 0.18F, light);
                emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, 0.052,
                        hy - 0.07, hy + 0.07, 0.66F, 0.88F, 0.62F, 0.20F, 0.18F, light);
            }
        }

        if (p >= 0.70F) {
            float lockT = Mth.clamp((p - 0.72F) / 0.26F, 0.0F, 1.0F);
            double midY = minY + wallHeight * 0.50;

            emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, 0.09,
                    midY - 0.11, midY + 0.11, 0.30F, 0.68F, 0.35F, 0.41F, 0.31F, light);

            float rodLeft = Mth.lerp(lockT, 0.24F, 0.03F);
            emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, 0.085,
                    midY - 0.05, midY + 0.05, rodLeft, 0.31F, 0.74F, 0.77F, 0.80F, light);

            double leverTop = Mth.lerp(lockT, midY + 0.68, midY - 0.04);
            double leverBot = Mth.lerp(lockT, midY + 0.02, midY - 0.58);
            double leverOut = 0.14 + Mth.sin(lockT * Mth.PI) * 0.22;
            emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, leverOut,
                    Math.min(leverBot, leverTop), Math.max(leverBot, leverTop),
                    0.76F, 0.85F, 0.82F, 0.68F, 0.22F, light);
            emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, leverOut + 0.015,
                    Math.min(leverBot, leverTop) + 0.24, Math.max(leverBot, leverTop),
                    0.75F, 0.86F, 0.72F, 0.18F, 0.16F, light);
        }
    }

    private static void emitWallQuad(
            VertexConsumer vc, Matrix4f mat,
            int minX, int maxX, int minZ, int maxZ,
            Direction face, double proud,
            double y0, double y1, float uFrac0, float uFrac1,
            float r, float g, float b, int light
    ) {
        if (y1 <= y0 + 1e-4) return;
        double x0, x1, z0, z1;
        float nx = face.getStepX(), ny = 0.0F, nz = face.getStepZ();

        if (face == Direction.NORTH || face == Direction.SOUTH) {
            double span = (maxX + 1.0) - minX;
            x0 = minX + span * uFrac0;
            x1 = minX + span * uFrac1;
            z0 = z1 = (face == Direction.NORTH) ? (minZ - proud) : (maxZ + 1.0 + proud);
        } else {
            double span = (maxZ + 1.0) - minZ;
            z0 = minZ + span * uFrac0;
            z1 = minZ + span * uFrac1;
            x0 = x1 = (face == Direction.WEST) ? (minX - proud) : (maxX + 1.0 + proud);
        }

        vc.addVertex(mat, (float) x0, (float) y0, (float) z0).setColor(r, g, b, 1.0F).setUv(0.0F, 1.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(mat, (float) x1, (float) y0, (float) z1).setColor(r, g, b, 1.0F).setUv(1.0F, 1.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(mat, (float) x1, (float) y1, (float) z1).setColor(r, g, b, 1.0F).setUv(1.0F, 0.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(mat, (float) x0, (float) y1, (float) z0).setColor(r, g, b, 1.0F).setUv(0.0F, 0.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
    }
}
