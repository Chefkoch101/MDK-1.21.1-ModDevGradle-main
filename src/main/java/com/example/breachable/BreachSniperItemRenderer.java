package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Dual-pass 3D renderer for the Blacksteel-style M99-HE Breaching Sniper:
 * - Lit world-shaded chassis/rail/muzzle brake/bolt/shells
 * - FULL_BRIGHT emissive pass for glowing cyan sight U-notch, cyan front dot & muzzle flash!
 */
public class BreachSniperItemRenderer extends BlockEntityWithoutLevelRenderer {
    public static final float MODEL_SCALE = 1.0F / 3.0F; // 3x-precision atlas scaled cleanly to real size

    private static BreachSniperItemRenderer instance;
    @Nullable
    private BreachSniperModel model;

    private BreachSniperItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static BreachSniperItemRenderer getInstance() {
        if (instance == null) {
            instance = new BreachSniperItemRenderer();
        }
        return instance;
    }

    public static void invalidateModel() {
        if (instance != null) {
            instance.model = null;
        }
    }

    private BreachSniperModel getOrBakeModel() {
        if (this.model == null) {
            this.model = new BreachSniperModel(Minecraft.getInstance().getEntityModels().bakeLayer(BreachSniperModel.LAYER_LOCATION));
        }
        return this.model;
    }

    /** Direct render entry used by TacticalAnimationClient's two-handed first-person renderer. */
    public void renderDirect(
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            int packedOverlay,
            boolean reloading,
            float reloadProgress,
            boolean flashActive
    ) {
        BreachSniperModel sniperModel = getOrBakeModel();
        sniperModel.setupPose(reloading, reloadProgress, flashActive);

        poseStack.pushPose();
        poseStack.scale(-MODEL_SCALE, -MODEL_SCALE, MODEL_SCALE);

        VertexConsumer vcLit = buffer.getBuffer(RenderType.entityCutoutNoCull(BreachSniperModel.TEXTURE));
        sniperModel.renderToBuffer(poseStack, vcLit, packedLight, packedOverlay, 0xFFFFFFFF);

        VertexConsumer vcGlow = buffer.getBuffer(RenderType.entityCutoutNoCull(BreachSniperModel.TEXTURE));
        sniperModel.renderEmissiveToBuffer(poseStack, vcGlow, LightTexture.FULL_BRIGHT, packedOverlay, 0xFFFFFFFF);

        poseStack.popPose();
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
        boolean isLocalFirstPerson = displayContext == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                || displayContext == ItemDisplayContext.FIRST_PERSON_LEFT_HAND;

        boolean reloading = isLocalFirstPerson && BreachSniperClientController.isReloading();
        float reloadProg = reloading ? BreachSniperClientController.getReloadProgress() : 0.0F;
        boolean flash = isLocalFirstPerson && BreachSniperClientController.isMuzzleFlashActive();

        poseStack.pushPose();
        poseStack.translate(0.5F, 0.50F, 0.52F);
        renderDirect(poseStack, buffer, packedLight, packedOverlay, reloading, reloadProg, flash);
        poseStack.popPose();
    }
}
