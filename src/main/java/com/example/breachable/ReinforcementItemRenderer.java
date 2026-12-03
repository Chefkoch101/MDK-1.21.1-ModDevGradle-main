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

/** Custom 3D renderer for Steel Wall Reinforcement with animated red locking crossbar. */
public class ReinforcementItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static ReinforcementItemRenderer instance;
    @Nullable
    private ReinforcementModel model;

    private ReinforcementItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static ReinforcementItemRenderer getInstance() {
        if (instance == null) {
            instance = new ReinforcementItemRenderer();
        }
        return instance;
    }

    public static void invalidateModel() {
        if (instance != null) {
            instance.model = null;
        }
    }

    private ReinforcementModel getOrBakeModel() {
        if (this.model == null) {
            this.model = new ReinforcementModel(Minecraft.getInstance().getEntityModels().bakeLayer(ReinforcementModel.LAYER_LOCATION));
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
        ReinforcementModel rfModel = getOrBakeModel();

        float lockFrac = 0.25F;
        if (displayContext == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                || displayContext == ItemDisplayContext.FIRST_PERSON_LEFT_HAND) {
            float override = TacticalAnimationClient.getReinforceLockOverride();
            lockFrac = override >= 0.0F ? override : 0.15F;
        } else if (displayContext == ItemDisplayContext.GUI || displayContext == ItemDisplayContext.FIXED) {
            lockFrac = 0.85F;
        }

        rfModel.setupPose(lockFrac);

        poseStack.pushPose();
        poseStack.translate(0.5F, 0.50F, 0.5F);
        poseStack.scale(-1.0F, -1.0F, 1.0F);

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(ReinforcementModel.TEXTURE));
        rfModel.renderToBuffer(poseStack, vc, packedLight, packedOverlay, 0xFFFFFFFF);
        poseStack.popPose();
    }
}
