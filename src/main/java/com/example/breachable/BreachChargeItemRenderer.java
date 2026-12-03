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

/** Custom 3D renderer for the Soft Breach Charge mat with unfolding lower pad & armed status LED. */
public class BreachChargeItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static BreachChargeItemRenderer instance;
    @Nullable
    private BreachChargeModel model;

    private BreachChargeItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static BreachChargeItemRenderer getInstance() {
        if (instance == null) {
            instance = new BreachChargeItemRenderer();
        }
        return instance;
    }

    public static void invalidateModel() {
        if (instance != null) {
            instance.model = null;
        }
    }

    private BreachChargeModel getOrBakeModel() {
        if (this.model == null) {
            this.model = new BreachChargeModel(Minecraft.getInstance().getEntityModels().bakeLayer(BreachChargeModel.LAYER_LOCATION));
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
        BreachChargeModel bcModel = getOrBakeModel();

        float foldFrac;
        boolean armedLed;
        if (displayContext == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                || displayContext == ItemDisplayContext.FIRST_PERSON_LEFT_HAND) {
            foldFrac = TacticalAnimationClient.getBreachChargeFoldFraction();
            armedLed = TacticalAnimationClient.isBreachChargeLedArmed();
        } else if (displayContext == ItemDisplayContext.GUI || displayContext == ItemDisplayContext.FIXED) {
            foldFrac = 0.0F;
            armedLed = true;
        } else {
            foldFrac = 0.25F;
            armedLed = ((System.currentTimeMillis() / 650L) & 1L) == 0L;
        }

        bcModel.setupPose(foldFrac, armedLed);

        poseStack.pushPose();
        poseStack.translate(0.5F, 0.50F, 0.5F);
        poseStack.scale(-1.0F, -1.0F, 1.0F);

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(BreachChargeModel.TEXTURE));
        bcModel.renderToBuffer(poseStack, vc, packedLight, packedOverlay, 0xFFFFFFFF);
        poseStack.popPose();
    }
}
