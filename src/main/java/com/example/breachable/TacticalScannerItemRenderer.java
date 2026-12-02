package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Custom 3D renderer for the Tactical Target Scanner.
 * Renders the widescreen hollow visor-tablet frame with top rangefinder pod + a glowing translucent emerald-green
 * holographic glass center so the operator can see right through it while scanning targets!
 */
public class TacticalScannerItemRenderer extends BlockEntityWithoutLevelRenderer {
    public static final ResourceLocation SCREEN_ATLAS =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/tactical_scanner_screens.png");

    private static TacticalScannerItemRenderer instance;
    @Nullable
    private TacticalScannerModel model;

    private TacticalScannerItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static TacticalScannerItemRenderer getInstance() {
        if (instance == null) {
            instance = new TacticalScannerItemRenderer();
        }
        return instance;
    }

    public static void invalidateModel() {
        if (instance != null) {
            instance.model = null;
        }
    }

    private TacticalScannerModel getOrBakeModel() {
        if (this.model == null) {
            this.model = new TacticalScannerModel(Minecraft.getInstance().getEntityModels().bakeLayer(TacticalScannerModel.LAYER_LOCATION));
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
        TacticalScannerModel scannerModel = getOrBakeModel();

        boolean isFirstPerson = (displayContext == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                || displayContext == ItemDisplayContext.FIRST_PERSON_LEFT_HAND);
        boolean isThirdPerson = (displayContext == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                || displayContext == ItemDisplayContext.THIRD_PERSON_LEFT_HAND);

        int screenFrame = 0;
        boolean alertLed = false;

        if (isFirstPerson && TacticalAnimationClient.isScannerActiveRender()) {
            screenFrame = resolveLocalScannerScreenFrame();
            alertLed = (screenFrame == 2 || screenFrame == 3);
        } else if (displayContext == ItemDisplayContext.GUI || displayContext == ItemDisplayContext.FIXED) {
            screenFrame = 0;
        } else if (isThirdPerson) {
            Player actor = TacticalAnimationClient.getCurrentRenderingPlayer();
            boolean scanning = actor != null && actor.isUsingItem()
                    && actor.getUseItem().is(Breachable.TACTICAL_SCANNER_ITEM.get());
            screenFrame = scanning ? (((System.currentTimeMillis() / 520L) & 1L) == 0L ? 0 : 1) : 0;
        }

        scannerModel.setupPose(alertLed);

        poseStack.pushPose();
        poseStack.translate(0.5F, 0.50F, 0.5F);
        poseStack.scale(-1.0F, -1.0F, 1.0F);

        // 1. Render opaque hollow 3D titanium visor-tablet frame + rangefinder pod
        VertexConsumer bodyVc = buffer.getBuffer(RenderType.entityCutoutNoCull(TacticalScannerModel.TEXTURE));
        scannerModel.renderToBuffer(poseStack, bodyVc, packedLight, packedOverlay, 0xFFFFFFFF);

        // 2. Render translucent full-bright glowing emerald-green glass lens inside the hollow center!
        int col = screenFrame & 1;
        int row = (screenFrame >> 1) & 1;
        float u0 = col * 0.5F;
        float u1 = u0 + 0.5F;
        float v0 = row * 0.5F;
        float v1 = v0 + 0.5F;

        // Window opening spans x in [-5..+5]/16 = [-0.3125..+0.3125], y in [-2.6..+2.6]/16 = [-0.1625..+0.1625]
        float sxL = 0.320F;
        float sxR = -0.320F;
        float syT = -0.172F;
        float syB = 0.172F;
        float sz  = 0.005F;
        int alpha = isFirstPerson ? 155 : 235;

        Matrix4f mat = poseStack.last().pose();
        VertexConsumer scrVc = buffer.getBuffer(RenderType.entityTranslucent(SCREEN_ATLAS));
        int fullBright = LightTexture.FULL_BRIGHT;
        scrVc.addVertex(mat, sxL, syB, sz).setColor(255, 255, 255, alpha).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(fullBright).setNormal(0.0F, 0.0F, 1.0F);
        scrVc.addVertex(mat, sxR, syB, sz).setColor(255, 255, 255, alpha).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(fullBright).setNormal(0.0F, 0.0F, 1.0F);
        scrVc.addVertex(mat, sxR, syT, sz).setColor(255, 255, 255, alpha).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(fullBright).setNormal(0.0F, 0.0F, 1.0F);
        scrVc.addVertex(mat, sxL, syT, sz).setColor(255, 255, 255, alpha).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(fullBright).setNormal(0.0F, 0.0F, 1.0F);

        poseStack.popPose();
    }

    private static int resolveLocalScannerScreenFrame() {
        if (TacticalScannerClientState.isFresh()) {
            if (TacticalScannerClientState.isJammed()) return 2;
            if (TacticalScannerClientState.isEmpDisabled() || TacticalScannerClientState.isDepleted()) return 3;
            if (!TacticalScannerClientState.getTargets().isEmpty()) return 1;
        }
        return 0;
    }
}
