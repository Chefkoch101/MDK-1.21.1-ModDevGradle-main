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

/**
 * Renders the full 3D Royal Tactical Crown directly onto the player's head whenever King's Crown
 * is equipped in the Helmet slot. Rotates and leans seamlessly with PlayerModel.head!
 */
public class KingCrownPlayerLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    @Nullable
    private static KingCrownModel cachedModel;

    public KingCrownPlayerLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    public static void invalidateModel() {
        cachedModel = null;
    }

    @Nullable
    private static KingCrownModel getModel() {
        if (cachedModel == null) {
            try {
                cachedModel = new KingCrownModel(Minecraft.getInstance().getEntityModels().bakeLayer(KingCrownModel.LAYER_LOCATION));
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
        if (!player.getItemBySlot(EquipmentSlot.HEAD).is(Breachable.KING_CROWN_ITEM.get())) return;

        KingCrownModel model = getModel();
        if (model == null) return;

        poseStack.pushPose();
        this.getParentModel().head.translateAndRotate(poseStack);

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(KingCrownModel.TEXTURE));
        model.renderFrame(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY);
        model.renderGems(poseStack, vc, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        poseStack.popPose();
    }
}
