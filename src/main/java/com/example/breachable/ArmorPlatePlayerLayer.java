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
import org.jetbrains.annotations.Nullable;

/**
 * Renders the 3D Tactical Ceramic Plate Carrier Vest directly onto any player's torso
 * while they have an intact ceramic armor plate equipped (Wave 28a).
 * Vanishes automatically the instant the plate breaks!
 */
public class ArmorPlatePlayerLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    @Nullable
    private static ArmorPlateModel cachedModel;

    public ArmorPlatePlayerLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    public static void invalidateModel() {
        cachedModel = null;
    }

    @Nullable
    private static ArmorPlateModel getModel() {
        if (cachedModel == null) {
            try {
                cachedModel = new ArmorPlateModel(
                        Minecraft.getInstance().getEntityModels().bakeLayer(ArmorPlateModel.LAYER_LOCATION)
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
        if (!ArmorPackClientState.hasActivePlate(player.getUUID())) return;

        ArmorPlateModel model = getModel();
        if (model == null) return;

        poseStack.pushPose();
        this.getParentModel().body.translateAndRotate(poseStack);

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(ArmorPlateModel.TEXTURE));
        model.renderCarrier(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY);
        model.renderBadge(poseStack, vc, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        poseStack.popPose();
    }
}
