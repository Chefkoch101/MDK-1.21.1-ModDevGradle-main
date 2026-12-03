package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

public class MaverickTorchItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static MaverickTorchItemRenderer instance;
    @Nullable
    private MaverickTorchModel model;

    private MaverickTorchItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static MaverickTorchItemRenderer getInstance() {
        if (instance == null) {
            instance = new MaverickTorchItemRenderer();
        }
        return instance;
    }

    public static void invalidateModel() {
        if (instance != null) {
            instance.model = null;
        }
    }

    private MaverickTorchModel getOrBakeModel() {
        if (this.model == null) {
            this.model = new MaverickTorchModel(Minecraft.getInstance().getEntityModels().bakeLayer(MaverickTorchModel.LAYER_LOCATION));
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
        MaverickTorchModel torchModel = getOrBakeModel();

        boolean burning = false;
        if (displayContext == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                || displayContext == ItemDisplayContext.FIRST_PERSON_LEFT_HAND) {
            Minecraft mc = Minecraft.getInstance();
            burning = mc.player != null && mc.player.isUsingItem()
                    && mc.player.getUseItem().is(Breachable.MAVERICK_TORCH_ITEM.get());
        } else if (displayContext == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                || displayContext == ItemDisplayContext.THIRD_PERSON_LEFT_HAND) {
            Player actor = TacticalAnimationClient.getCurrentRenderingPlayer();
            burning = actor != null && actor.isUsingItem()
                    && actor.getUseItem().is(Breachable.MAVERICK_TORCH_ITEM.get());
        }

        float pulse = 0.5F + 0.5F * Mth.sin(System.currentTimeMillis() * 0.045F);
        torchModel.setupPose(burning, pulse);

        poseStack.pushPose();
        poseStack.translate(0.5F, 0.48F, 0.5F);
        poseStack.scale(-1.0F, -1.0F, 1.0F);

        int light = burning ? LightTexture.FULL_BRIGHT : packedLight;
        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(MaverickTorchModel.TEXTURE));
        torchModel.renderToBuffer(poseStack, vc, light, packedOverlay, 0xFFFFFFFF);
        poseStack.popPose();
    }
}
