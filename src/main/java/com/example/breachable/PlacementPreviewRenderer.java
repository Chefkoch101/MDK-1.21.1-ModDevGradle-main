package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.List;

/**
 * Renders shader-safe 3D placement outlines in world space using the EXACT shared geometry methods
 * of ReinforcementManager, MiraManager, ThermiteManager, and BreachChargeManager (guaranteed 1:1 match).
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class PlacementPreviewRenderer {
    private PlacementPreviewRenderer() {}

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null || mc.options.hideGui) return;
        if (DroneClientController.isLocalPiloting() || player.isUsingItem()) return;
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;

        Item gadget = resolvePreviewGadget(player);
        if (gadget == null) return;

        BlockPos origin = hit.getBlockPos();
        Direction face = hit.getDirection();
        BlockState originState = level.getBlockState(origin);
        if (originState.isAir()) return;

        PoseStack poseStack = event.getPoseStack();
        Vec3 camPos = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        VertexConsumer lines = buffer.getBuffer(RenderType.lines());

        poseStack.pushPose();
        poseStack.translate(-camPos.x, -camPos.y, -camPos.z);

        if (gadget == Breachable.REINFORCEMENT_ITEM.get()) {
            renderReinforcementPreview(level, origin, face, poseStack, lines);
        } else if (gadget == Breachable.MIRA_WINDOW_ITEM.get()) {
            renderMiraPreview(level, origin, face, poseStack, lines);
        } else if (gadget == Breachable.THERMITE_ITEM.get()) {
            renderThermitePreview(level, player, origin, face, poseStack, lines);
        } else if (gadget == Breachable.BREACH_CHARGE_ITEM.get()) {
            renderBreachChargePreview(level, player, origin, face, poseStack, lines);
        } else if (gadget == Breachable.BARRICADE_ITEM.get() || gadget == Breachable.CASTLE_BARRICADE_ITEM.get()) {
            renderBarricadePreview(level, player, origin, face, gadget == Breachable.CASTLE_BARRICADE_ITEM.get(), poseStack, lines);
        } else if (gadget == Breachable.SURYA_GATE_ITEM.get()) {
            renderSuryaPreview(level, player, origin, face, poseStack, lines);
        }

        poseStack.popPose();
        buffer.endBatch(RenderType.lines());
    }

    private static Item resolvePreviewGadget(LocalPlayer player) {
        Item main = player.getMainHandItem().getItem();
        if (isPreviewGadget(main)) return main;
        Item off = player.getOffhandItem().getItem();
        if (isPreviewGadget(off)) return off;
        return null;
    }

    private static boolean isPreviewGadget(Item item) {
        return item == Breachable.REINFORCEMENT_ITEM.get()
                || item == Breachable.MIRA_WINDOW_ITEM.get()
                || item == Breachable.THERMITE_ITEM.get()
                || item == Breachable.BREACH_CHARGE_ITEM.get()
                || item == Breachable.BARRICADE_ITEM.get()
                || item == Breachable.CASTLE_BARRICADE_ITEM.get()
                || item == Breachable.SURYA_GATE_ITEM.get();
    }

    // =========================================================================
    // 1. REINFORCEMENT PREVIEW (1:1 with ReinforcementManager.computePreviewBlocks)
    // =========================================================================
    private static void renderReinforcementPreview(
            ClientLevel level, BlockPos origin, Direction face, PoseStack ps, VertexConsumer lines
    ) {
        if (!face.getAxis().isHorizontal()) {
            drawBlockOutline(ps, lines, origin, 0.015, 1.00F, 0.22F, 0.22F, 0.85F);
            return;
        }

        List<BlockPos> panel = ReinforcementManager.computePreviewBlocks(level, origin, face);
        if (panel.isEmpty()) {
            // Invalid or already reinforced block -> crisp red feedback box
            drawBlockOutline(ps, lines, origin, 0.012, 1.00F, 0.20F, 0.20F, 0.90F);
            return;
        }

        for (BlockPos pos : panel) {
            drawBlockOutline(ps, lines, pos, 0.022, 0.16F, 0.88F, 1.00F, 0.82F);
        }
        drawBoundingBox(ps, lines, panel, 0.008, 0.30F, 0.98F, 0.84F, 0.96F);
        drawFacePad(ps, lines, panel, face, 0.08, 0.025, 0.25F, 0.95F, 1.00F, 0.92F);
    }

    // =========================================================================
    // 2. MIRA WINDOW PREVIEW (1:1 with MiraManager.computeTargetBlocks)
    // =========================================================================
    private static void renderMiraPreview(
            ClientLevel level, BlockPos origin, Direction face, PoseStack ps, VertexConsumer lines
    ) {
        if (!face.getAxis().isHorizontal()) {
            drawBlockOutline(ps, lines, origin, 0.012, 1.00F, 0.20F, 0.20F, 0.90F);
            return;
        }

        List<BlockPos> targets = MiraManager.computeTargetBlocks(origin, face);
        if (targets.isEmpty()) return;

        boolean allValid = true;
        for (BlockPos p : targets) {
            BlockState st = level.getBlockState(p);
            boolean ok = !st.isAir() && st.getDestroySpeed(level, p) >= 0.0F
                    && (ReinforcementManager.isClientArmoredBlock(level, p, st)
                    || (BreachConfig.MIRA_ALLOW_SOFT_WALLS.get() && st.isCollisionShapeFullBlock(level, p)));
            if (!ok) allValid = false;
            drawBlockOutline(ps, lines, p, 0.02,
                    ok ? 0.15F : 1.00F,
                    ok ? 0.90F : 0.22F,
                    ok ? 1.00F : 0.22F,
                    0.85F);
        }

        drawBoundingBox(ps, lines, targets, 0.01,
                allValid ? 0.25F : 1.00F,
                allValid ? 0.95F : 0.20F,
                allValid ? 1.00F : 0.20F,
                0.98F);

        if (allValid) {
            drawFacePad(ps, lines, targets, face, 0.14, 0.03, 0.65F, 1.00F, 1.00F, 0.95F);
        }
    }

    // =========================================================================
    // 3. THERMITE EXOTHERMIC CHARGE PREVIEW (1:1 with ThermiteManager.computeTargetBlocks)
    // =========================================================================
    private static void renderThermitePreview(
            ClientLevel level, LocalPlayer player, BlockPos origin, Direction face, PoseStack ps, VertexConsumer lines
    ) {
        boolean anchorValid = ThermiteManager.canClientStartPlacement(level, origin, face);
        List<BlockPos> cells = ThermiteManager.computeTargetBlocks(origin, face, player.getDirection());

        int breachableCount = 0;
        for (BlockPos pos : cells) {
            BlockState st = level.getBlockState(pos);
            boolean breachable = anchorValid && ThermiteManager.canThermiteAffectClient(level, pos, st);
            if (breachable) {
                breachableCount++;
                drawBlockOutline(ps, lines, pos, 0.025, 1.00F, 0.48F, 0.08F, 0.85F);
            } else if (!st.isAir()) {
                drawBlockOutline(ps, lines, pos, 0.03, 1.00F, 0.18F, 0.18F, 0.78F);
            }
        }

        boolean valid = anchorValid && breachableCount > 0;
        drawBoundingBox(ps, lines, cells, 0.009,
                1.00F,
                valid ? 0.82F : 0.18F,
                valid ? 0.18F : 0.18F,
                0.98F);

        if (valid) {
            // Highlight exact face where the 3D Thermite Mat will stick
            drawFacePad(ps, lines, List.of(origin), face, 0.10, 0.04, 1.00F, 0.92F, 0.35F, 0.98F);
        }
    }

    // =========================================================================
    // 4. SOFT BREACH CHARGE PREVIEW (1:1 with BreachChargeManager.computeTargetBlocks)
    // =========================================================================
    private static void renderBreachChargePreview(
            ClientLevel level, LocalPlayer player, BlockPos origin, Direction face, PoseStack ps, VertexConsumer lines
    ) {
        boolean anchorValid = BreachChargeManager.canBreachChargeAffectClient(level, origin, level.getBlockState(origin))
                && level.getBlockState(origin.relative(face)).canBeReplaced();

        List<BlockPos> cells = BreachChargeManager.computeTargetBlocks(
                origin,
                face,
                player.getDirection(),
                pos -> BreachChargeManager.canBreachChargeAffectClient(level, pos, level.getBlockState(pos))
        );

        int softCount = 0;
        for (BlockPos pos : cells) {
            BlockState st = level.getBlockState(pos);
            boolean soft = anchorValid && BreachChargeManager.canBreachChargeAffectClient(level, pos, st);
            if (soft) {
                softCount++;
                drawBlockOutline(ps, lines, pos, 0.025, 1.00F, 0.84F, 0.18F, 0.82F);
            } else if (!st.isAir()) {
                drawBlockOutline(ps, lines, pos, 0.03, 1.00F, 0.22F, 0.22F, 0.72F);
            }
        }

        boolean valid = anchorValid && softCount > 0;
        drawBoundingBox(ps, lines, cells, 0.008,
                valid ? 0.98F : 1.00F,
                valid ? 0.90F : 0.20F,
                valid ? 0.25F : 0.20F,
                0.95F);

        if (valid) {
            drawFacePad(ps, lines, List.of(origin), face, 0.18, 0.03, 1.00F, 0.96F, 0.45F, 0.95F);
        }
    }

    // =========================================================================
    // 5. BARRICADE & CASTLE ARMOR PANEL PREVIEW (1:1 with BarricadeManager.computePreviewBlocks)
    // =========================================================================
    private static void renderBarricadePreview(
            ClientLevel level, LocalPlayer player, BlockPos origin, Direction face, boolean armored,
            PoseStack ps, VertexConsumer lines
    ) {
        List<BlockPos> opening = BarricadeManager.computePreviewBlocks(level, origin, face, player.getDirection());
        if (opening.isEmpty()) {
            drawBlockOutline(ps, lines, origin.relative(face), 0.04, 1.00F, 0.22F, 0.22F, 0.78F);
            return;
        }

        float r = armored ? 0.52F : 1.00F;
        float g = armored ? 0.74F : 0.84F;
        float b = armored ? 0.96F : 0.16F;
        for (BlockPos pos : opening) {
            drawBlockOutline(ps, lines, pos, 0.03, r, g, b, 0.78F);
        }
        drawBoundingBox(ps, lines, opening, 0.008, r, g, b, 0.98F);
    }

    // =========================================================================
    // 6. ARUNI SURYA LASER GATE PREVIEW (1:1 with BarricadeManager.computePreviewBlocks)
    // =========================================================================
    private static void renderSuryaPreview(
            ClientLevel level, LocalPlayer player, BlockPos origin, Direction face,
            PoseStack ps, VertexConsumer lines
    ) {
        List<BlockPos> opening = BarricadeManager.computePreviewBlocks(level, origin, face, player.getDirection());
        if (opening.isEmpty()) {
            drawBlockOutline(ps, lines, origin.relative(face), 0.04, 1.00F, 0.22F, 0.22F, 0.78F);
            return;
        }
        for (BlockPos pos : opening) {
            drawBlockOutline(ps, lines, pos, 0.03, 1.00F, 0.24F, 0.14F, 0.80F);
        }
        drawBoundingBox(ps, lines, opening, 0.008, 1.00F, 0.36F, 0.14F, 0.98F);
    }

    // =========================================================================
    // WIREFRAME DRAWING HELPERS
    // =========================================================================
    private static void drawBlockOutline(
            PoseStack ps, VertexConsumer lines, BlockPos pos, double inset,
            float r, float g, float b, float a
    ) {
        LevelRenderer.renderLineBox(
                ps, lines,
                pos.getX() + inset, pos.getY() + inset, pos.getZ() + inset,
                pos.getX() + 1.0 - inset, pos.getY() + 1.0 - inset, pos.getZ() + 1.0 - inset,
                r, g, b, a
        );
    }

    private static void drawBoundingBox(
            PoseStack ps, VertexConsumer lines, List<BlockPos> cells, double expand,
            float r, float g, float b, float a
    ) {
        if (cells.isEmpty()) return;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos p : cells) {
            if (p.getX() < minX) minX = p.getX();
            if (p.getY() < minY) minY = p.getY();
            if (p.getZ() < minZ) minZ = p.getZ();
            if (p.getX() > maxX) maxX = p.getX();
            if (p.getY() > maxY) maxY = p.getY();
            if (p.getZ() > maxZ) maxZ = p.getZ();
        }
        LevelRenderer.renderLineBox(
                ps, lines,
                minX - expand, minY - expand, minZ - expand,
                maxX + 1.0 + expand, maxY + 1.0 + expand, maxZ + 1.0 + expand,
                r, g, b, a
        );
    }

    private static void drawFacePad(
            PoseStack ps, VertexConsumer lines, List<BlockPos> cells, Direction face,
            double inset, double thickness, float r, float g, float b, float a
    ) {
        if (cells.isEmpty()) return;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos p : cells) {
            if (p.getX() < minX) minX = p.getX();
            if (p.getY() < minY) minY = p.getY();
            if (p.getZ() < minZ) minZ = p.getZ();
            if (p.getX() > maxX) maxX = p.getX();
            if (p.getY() > maxY) maxY = p.getY();
            if (p.getZ() > maxZ) maxZ = p.getZ();
        }

        double x0 = minX + inset, x1 = maxX + 1.0 - inset;
        double y0 = minY + inset, y1 = maxY + 1.0 - inset;
        double z0 = minZ + inset, z1 = maxZ + 1.0 - inset;

        switch (face) {
            case NORTH -> { z0 = minZ - thickness; z1 = minZ - 0.004; }
            case SOUTH -> { z0 = maxZ + 1.004; z1 = maxZ + 1.0 + thickness; }
            case WEST  -> { x0 = minX - thickness; x1 = minX - 0.004; }
            case EAST  -> { x0 = maxX + 1.004; x1 = maxX + 1.0 + thickness; }
            case DOWN  -> { y0 = minY - thickness; y1 = minY - 0.004; }
            case UP    -> { y0 = maxY + 1.004; y1 = maxY + 1.0 + thickness; }
        }

        LevelRenderer.renderLineBox(ps, lines, x0, y0, z0, x1, y1, z1, r, g, b, a);
    }
}
