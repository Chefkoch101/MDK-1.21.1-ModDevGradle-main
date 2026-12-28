package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.EquipmentSlot;
import org.jetbrains.annotations.Nullable;

public class DeadeyeVisorPlayerLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    @Nullable
    private static DeadeyeVisorModel cachedModel;

    public DeadeyeVisorPlayerLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    public static void invalidateModel() {
        cachedModel = null;
    }

    @Nullable
    private static DeadeyeVisorModel getModel() {
        if (cachedModel == null) {
            try {
                cachedModel = new DeadeyeVisorModel(
                        Minecraft.getInstance().getEntityModels().bakeLayer(DeadeyeVisorModel.LAYER_LOCATION)
                );
            } catch (Exception ignored) {
                return null;
            }
        }
        return cachedModel;
    }

    @Override
    public void render(
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            AbstractClientPlayer player,
            float limbSwing,
            float limbSwingAmount,
            float partialTick,
            float ageInTicks,
            float netHeadYaw,
            float headPitch
    ) {
        if (player.isSpectator() || player.isInvisible()) return;
        if (!player.getItemBySlot(EquipmentSlot.HEAD).is(Breachable.DEADEYE_VISOR_ITEM.get())) return;

        DeadeyeVisorModel model = getModel();
        if (model == null) return;

        poseStack.pushPose();
        this.getParentModel().head.translateAndRotate(poseStack);

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(DeadeyeVisorModel.TEXTURE));
        model.renderFrame(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY);
        model.renderLens(poseStack, vc, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        poseStack.popPose();
    }
}
