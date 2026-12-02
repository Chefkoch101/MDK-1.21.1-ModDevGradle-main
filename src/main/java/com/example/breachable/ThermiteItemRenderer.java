package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Custom 3D item renderer for the Exothermic Breach Charge (Thermite Mat).
 * Unfolds the side wings cleanly when equipped or slapped onto a wall, with pulsing amber ignition LED.
 */
public class ThermiteItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static ThermiteItemRenderer instance;
    @Nullable
    private ThermiteModel model;

    private ThermiteItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static ThermiteItemRenderer getInstance() {
        if (instance == null) {
            instance = new ThermiteItemRenderer();
        }
        return instance;
    }

    public static void invalidateModel() {
        if (instance != null) {
            instance.model = null;
        }
    }

    private ThermiteModel getOrBakeModel() {
        if (this.model == null) {
            this.model = new ThermiteModel(Minecraft.getInstance().getEntityModels().bakeLayer(ThermiteModel.LAYER_LOCATION));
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
        ThermiteModel thermiteModel = getOrBakeModel();

        float foldFraction;
        boolean activeLed;
        if (displayContext == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                || displayContext == ItemDisplayContext.FIRST_PERSON_LEFT_HAND) {
            foldFraction = TacticalAnimationClient.getThermiteFoldFraction();
            activeLed = TacticalAnimationClient.isThermiteLedActive();
        } else if (displayContext == ItemDisplayContext.GUI || displayContext == ItemDisplayContext.GROUND) {
            foldFraction = 0.25F;
            activeLed = ((System.currentTimeMillis() / 700L) & 1L) == 0L;
        } else {
            foldFraction = 0.08F;
            activeLed = ((System.currentTimeMillis() / 550L) & 1L) == 0L;
        }

        thermiteModel.setupPose(foldFraction, activeLed);

        poseStack.pushPose();
        poseStack.translate(0.5F, 0.50F, 0.5F);
        poseStack.scale(-1.0F, -1.0F, 1.0F);

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(ThermiteModel.TEXTURE));
        thermiteModel.renderToBuffer(poseStack, vc, packedLight, packedOverlay, 0xFFFFFFFF);
        poseStack.popPose();
    }
}
