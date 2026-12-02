package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Custom 3D item renderer for the Tactical Defuser briefcase.
 * Smoothly opens the hinged lid (0 -> 108 deg), animates typing micro-wobble, and accelerates the status LED while planting.
 */
public class DefuserItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static DefuserItemRenderer instance;
    @Nullable
    private DefuserModel model;

    private DefuserItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static DefuserItemRenderer getInstance() {
        if (instance == null) {
            instance = new DefuserItemRenderer();
        }
        return instance;
    }

    public static void invalidateModel() {
        if (instance != null) {
            instance.model = null;
        }
    }

    private DefuserModel getOrBakeModel() {
        if (this.model == null) {
            this.model = new DefuserModel(Minecraft.getInstance().getEntityModels().bakeLayer(DefuserModel.LAYER_LOCATION));
        }
        return this.model;
    }

    @Override
    public void renderByItem(
            ItemStack stack,
            ItemDisplayContext displayContext,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            int packedOverlay
    ) {
        DefuserModel defuserModel = getOrBakeModel();

        float plantProgress = resolvePlantProgress(stack, displayContext);
        boolean isPlanting = plantProgress > 0.001F;

        float openFraction = 0.0F;
        float typingJolt = 0.0F;
        boolean activeLed;

        if (isPlanting) {
            if (plantProgress < 0.22F) {
                float p = plantProgress / 0.22F;
                openFraction = 1.0F - (1.0F - p) * (1.0F - p) * (1.0F - p);
            } else {
                openFraction = 1.0F;
            }
            if (plantProgress >= 0.20F && plantProgress <= 0.90F) {
                float cycle = (plantProgress * 26.0F) % 1.0F;
                typingJolt = Mth.sin(cycle * Mth.PI) * 0.016F;
            }
            int periodMs = plantProgress > 0.72F ? 140 : 280;
            activeLed = ((System.currentTimeMillis() / periodMs) & 1L) == 0L;
        } else {
            activeLed = ((System.currentTimeMillis() / 900L) & 1L) == 0L;
        }

        defuserModel.setupPose(openFraction, activeLed);

        poseStack.pushPose();
        poseStack.translate(0.5F, 0.44F - typingJolt, 0.5F);
        if (isPlanting && typingJolt > 0.0F) {
            poseStack.mulPose(Axis.ZP.rotationDegrees(Mth.sin(plantProgress * 45.0F) * 1.4F));
        }
        // Mojmap ModelPart uses +Y down, +Z front -> flip Y up while keeping front/screen facing +Z toward player
        poseStack.scale(-1.0F, -1.0F, 1.0F);

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(DefuserModel.TEXTURE));
        defuserModel.renderToBuffer(poseStack, vc, packedLight, packedOverlay, 0xFFFFFFFF);
        poseStack.popPose();
    }

    private static float resolvePlantProgress(ItemStack stack, ItemDisplayContext ctx) {
        Minecraft mc = Minecraft.getInstance();
        Player actor = null;

        if (ctx == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND) {
            actor = mc.player;
        } else if (ctx == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND) {
            actor = TacticalAnimationClient.getCurrentRenderingPlayer();
            if (actor == null && mc.level != null) {
                for (Player p : mc.level.players()) {
                    if (p.isUsingItem() && p.getUseItem() == stack) {
                        actor = p;
                        break;
                    }
                }
            }
        }

        if (actor == null || !actor.isUsingItem() || !actor.getUseItem().is(Breachable.DEFUSER_ITEM.get())) {
            return 0.0F;
        }

        int total = Math.max(10, actor.getUseItem().getUseDuration(actor));
        float remaining = Math.max(0.0F, actor.getUseItemRemainingTicks() - TacticalAnimationClient.getLastPartialTick());
        return Mth.clamp((total - remaining) / (float) total, 0.0F, 1.0F);
    }
}
