package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.List;

/**
 * Renders the opaque dark reflective one-way mirror face on the attacker/outside side of every intact Mira Window.
 * Completely invisible from the Defender / canister side (frontFace), completely opaque from the outside (backDir).
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class MiraOneWayClientRenderer {
    private static final ResourceLocation BACKING_TEX =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/mira_oneway_backing.png");

    private MiraOneWayClientRenderer() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        MiraClientState.clear();
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;

        List<MiraSyncPayload.WindowEntry> windows = MiraClientState.getWindows();
        if (windows.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;

        Vec3 camPos = event.getCamera().getPosition();
        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        VertexConsumer vc = null;

        for (MiraSyncPayload.WindowEntry win : windows) {
            List<BlockPos> blocks = win.blocks();
            if (blocks.isEmpty()) continue;
            if (!level.isLoaded(blocks.get(0))) continue;

            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
            for (BlockPos p : blocks) {
                if (p.getX() < minX) minX = p.getX();
                if (p.getY() < minY) minY = p.getY();
                if (p.getZ() < minZ) minZ = p.getZ();
                if (p.getX() > maxX) maxX = p.getX();
                if (p.getY() > maxY) maxY = p.getY();
                if (p.getZ() > maxZ) maxZ = p.getZ();
            }

            Direction backDir = win.frontFace().getOpposite();
            float nx = backDir.getStepX();
            float ny = backDir.getStepY();
            float nz = backDir.getStepZ();

            double inset = 0.115;
            double x0 = minX + inset;
            double x1 = maxX + 1.0 - inset;
            double y0 = minY + inset;
            double y1 = maxY + 1.0 - inset;
            double z0 = minZ + inset;
            double z1 = maxZ + 1.0 - inset;

            double planeX = (minX + maxX + 1.0) * 0.5;
            double planeY = (minY + maxY + 1.0) * 0.5;
            double planeZ = (minZ + maxZ + 1.0) * 0.5;

            switch (backDir) {
                case NORTH -> planeZ = minZ + 0.425;
                case SOUTH -> planeZ = maxZ + 0.575;
                case WEST  -> planeX = minX + 0.425;
                case EAST  -> planeX = maxX + 0.575;
                default -> { continue; }
            }

            double sideDot = (camPos.x - planeX) * nx + (camPos.y - planeY) * ny + (camPos.z - planeZ) * nz;
            if (sideDot <= 0.01) {
                continue;
            }

            if (vc == null) {
                ps.pushPose();
                ps.translate(-camPos.x, -camPos.y, -camPos.z);
                vc = buffer.getBuffer(RenderType.entityCutoutNoCull(BACKING_TEX));
            }

            Matrix4f mat = ps.last().pose();
            int light = LightTexture.FULL_BRIGHT;

            switch (backDir) {
                case NORTH -> emitQuad(vc, mat,
                        (float) x1, (float) y0, (float) planeZ,
                        (float) x0, (float) y0, (float) planeZ,
                        (float) x0, (float) y1, (float) planeZ,
                        (float) x1, (float) y1, (float) planeZ,
                        nx, ny, nz, light);
                case SOUTH -> emitQuad(vc, mat,
                        (float) x0, (float) y0, (float) planeZ,
                        (float) x1, (float) y0, (float) planeZ,
                        (float) x1, (float) y1, (float) planeZ,
                        (float) x0, (float) y1, (float) planeZ,
                        nx, ny, nz, light);
                case WEST -> emitQuad(vc, mat,
                        (float) planeX, (float) y0, (float) z0,
                        (float) planeX, (float) y0, (float) z1,
                        (float) planeX, (float) y1, (float) z1,
                        (float) planeX, (float) y1, (float) z0,
                        nx, ny, nz, light);
                case EAST -> emitQuad(vc, mat,
                        (float) planeX, (float) y0, (float) z1,
                        (float) planeX, (float) y0, (float) z0,
                        (float) planeX, (float) y1, (float) z0,
                        (float) planeX, (float) y1, (float) z1,
                        nx, ny, nz, light);
                default -> {}
            }
        }

        if (vc != null) {
            ps.popPose();
            buffer.endBatch(RenderType.entityCutoutNoCull(BACKING_TEX));
        }
    }

    private static void emitQuad(
            VertexConsumer vc, Matrix4f mat,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float nx, float ny, float nz,
            int light
    ) {
        vc.addVertex(mat, x0, y0, z0).setColor(255, 255, 255, 255).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(mat, x1, y1, z1).setColor(255, 255, 255, 255).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(mat, x2, y2, z2).setColor(255, 255, 255, 255).setUv(1.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(mat, x3, y3, z3).setColor(255, 255, 255, 255).setUv(0.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
    }
}
