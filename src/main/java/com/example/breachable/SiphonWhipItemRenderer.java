package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

public class SiphonWhipItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static SiphonWhipItemRenderer instance;
    @Nullable
    private SiphonWhipModel model;

    private SiphonWhipItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static SiphonWhipItemRenderer getInstance() {
        if (instance == null) {
            instance = new SiphonWhipItemRenderer();
        }
        return instance;
    }

    public static void invalidateModel() {
        if (instance != null) {
            instance.model = null;
        }
    }

    private SiphonWhipModel getOrBakeModel() {
        if (this.model == null) {
            this.model = new SiphonWhipModel(
                    Minecraft.getInstance().getEntityModels().bakeLayer(SiphonWhipModel.LAYER_LOCATION)
            );
        }
        return this.model;
    }

    @Override
    public void renderByItem(
            ItemStack stack,
            ItemDisplayContext ctx,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            int packedOverlay
    ) {
        SiphonWhipModel m = getOrBakeModel();

        boolean tethered = false;
        float crackProgress = -1.0F;
        if (ctx == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND) {
            Minecraft mc = Minecraft.getInstance();
            tethered = SiphonWhipClientState.getLatest().isCaster();
            crackProgress = SiphonWhipClientRenderer.getLocalCrackProgress();
        } else if (ctx == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND) {
            Player p = TacticalAnimationClient.getCurrentRenderingPlayer();
            if (p != null) {
                tethered = SiphonWhipClientState.isPlayerTethering(p.getUUID())
                        || (p.isUsingItem() && p.getUseItem().is(Breachable.SIPHON_WHIP_ITEM.get()));
            }
        }

        float time = (System.currentTimeMillis() % 100000L) * 0.008F;

        poseStack.pushPose();
        poseStack.translate(0.5F, 0.5F, 0.5F);
        if (ctx == ItemDisplayContext.GUI) {
            m.poseGuiCoil();
            poseStack.translate(-0.08F, -0.34F, 0.0F);
            poseStack.mulPose(Axis.ZP.rotationDegrees(-34.0F));
            poseStack.mulPose(Axis.YP.rotationDegrees(26.0F));
            poseStack.scale(0.62F, 0.62F, 0.62F);
        } else if (ctx == ItemDisplayContext.GROUND) {
            m.poseGuiCoil();
            poseStack.translate(0.0F, -0.22F, 0.0F);
            poseStack.scale(0.52F, 0.52F, 0.52F);
        } else if (ctx == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND) {
            m.poseWhip(crackProgress, tethered, time);
            poseStack.translate(0.0F, -0.38F, 0.04F);
            poseStack.mulPose(Axis.XP.rotationDegrees(tethered ? -78.0F : -24.0F));
            poseStack.scale(1.18F, 1.18F, 1.18F);
        } else {
            // First-person: full dramatic long bullwhip scale!
            m.poseWhip(crackProgress, tethered, time);
            poseStack.translate(0.0F, -0.38F, 0.0F);
            poseStack.scale(1.06F, 1.06F, 1.06F);
        }

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(SiphonWhipModel.TEXTURE));
        boolean showModelLash = (ctx == ItemDisplayContext.GUI || ctx == ItemDisplayContext.GROUND || !tethered);
        m.renderBody(poseStack, vc, packedLight, packedOverlay, showModelLash);
        m.renderGlow(poseStack, vc, LightTexture.FULL_BRIGHT, packedOverlay);
        poseStack.popPose();
    }
}
