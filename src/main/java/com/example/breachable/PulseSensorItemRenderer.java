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
 * Custom 3D renderer for the Cardiac Pulse Sensor.
 * Renders the hollow dark frame + folding radar wings + a translucent full-bright glowing green radar screen
 * in the center so the operator can see right through the glass in 1st-person while others see the glowing green screen!
 */
public class PulseSensorItemRenderer extends BlockEntityWithoutLevelRenderer {
    public static final ResourceLocation SCREEN_ATLAS =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/pulse_sensor_screens.png");

    private static PulseSensorItemRenderer instance;
    @Nullable
    private PulseSensorModel model;

    private PulseSensorItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static PulseSensorItemRenderer getInstance() {
        if (instance == null) {
            instance = new PulseSensorItemRenderer();
        }
        return instance;
    }

    public static void invalidateModel() {
        if (instance != null) {
            instance.model = null;
        }
    }

    private PulseSensorModel getOrBakeModel() {
        if (this.model == null) {
            this.model = new PulseSensorModel(Minecraft.getInstance().getEntityModels().bakeLayer(PulseSensorModel.LAYER_LOCATION));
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
        PulseSensorModel sensorModel = getOrBakeModel();

        boolean isFirstPerson = (displayContext == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                || displayContext == ItemDisplayContext.FIRST_PERSON_LEFT_HAND);
        boolean isThirdPerson = (displayContext == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                || displayContext == ItemDisplayContext.THIRD_PERSON_LEFT_HAND);

        float openFrac = 0.0F;
        int screenFrame = 0;
        boolean alertLed = false;

        if (isFirstPerson && TacticalAnimationClient.getPulseOpenOverride() >= 0.0F) {
            openFrac = TacticalAnimationClient.getPulseOpenOverride();
            screenFrame = resolveLocalPulseScreenFrame();
            alertLed = (screenFrame == 1 || screenFrame == 2) && (((System.currentTimeMillis() / 260L) & 1L) == 0L);
        } else if (displayContext == ItemDisplayContext.GUI || displayContext == ItemDisplayContext.FIXED) {
            openFrac = 0.75F;
            screenFrame = 0;
            alertLed = false;
        } else if (isThirdPerson) {
            Player actor = TacticalAnimationClient.getCurrentRenderingPlayer();
            boolean scanning = actor != null && actor.isUsingItem()
                    && actor.getUseItem().is(Breachable.PULSE_SENSOR_ITEM.get());
            openFrac = scanning ? 1.0F : 0.15F;
            screenFrame = scanning ? (((System.currentTimeMillis() / 420L) & 1L) == 0L ? 0 : 1) : 0;
            alertLed = scanning && (((System.currentTimeMillis() / 360L) & 1L) == 0L);
        }

        sensorModel.setupPose(openFrac, alertLed);

        poseStack.pushPose();
        poseStack.translate(0.5F, 0.50F, 0.5F);
        poseStack.scale(-1.0F, -1.0F, 1.0F);

        // 1. Render opaque hollow 3D chassis & folding radar wings
        VertexConsumer bodyVc = buffer.getBuffer(RenderType.entityCutoutNoCull(PulseSensorModel.TEXTURE));
        sensorModel.renderToBuffer(poseStack, bodyVc, packedLight, packedOverlay, 0xFFFFFFFF);

        // 2. Render translucent full-bright glowing green radar screen inside the hollow center window!
        int col = screenFrame & 1;
        int row = (screenFrame >> 1) & 1;
        float u0 = col * 0.5F;
        float u1 = u0 + 0.5F;
        float v0 = row * 0.5F;
        float v1 = v0 + 0.5F;

        // Window opening spans x in [-4..+4]/16 = [-0.25..+0.25], y in [-2.8..+2.8]/16 = [-0.175..+0.175]
        float sxL = 0.260F;
        float sxR = -0.260F;
        float syT = -0.180F;
        float syB = 0.180F;
        float sz  = 0.005F;
        // Slightly higher opacity in 3rd-person/GUI so the glowing green screen pops dramatically from afar
        int alpha = isFirstPerson ? 175 : 235;

        Matrix4f mat = poseStack.last().pose();
        VertexConsumer scrVc = buffer.getBuffer(RenderType.entityTranslucent(SCREEN_ATLAS));
        int fullBright = LightTexture.FULL_BRIGHT;
        scrVc.addVertex(mat, sxL, syB, sz).setColor(255, 255, 255, alpha).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(fullBright).setNormal(0.0F, 0.0F, 1.0F);
        scrVc.addVertex(mat, sxR, syB, sz).setColor(255, 255, 255, alpha).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(fullBright).setNormal(0.0F, 0.0F, 1.0F);
        scrVc.addVertex(mat, sxR, syT, sz).setColor(255, 255, 255, alpha).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(fullBright).setNormal(0.0F, 0.0F, 1.0F);
        scrVc.addVertex(mat, sxL, syT, sz).setColor(255, 255, 255, alpha).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(fullBright).setNormal(0.0F, 0.0F, 1.0F);

        poseStack.popPose();
    }

    private static int resolveLocalPulseScreenFrame() {
        if (PulseClientState.isFresh()) {
            if (PulseClientState.isEmpDisabled()) return 3;
            if (PulseClientState.isJammed()) return 2;
            if (!PulseClientState.getPings().isEmpty()) {
                return (((System.currentTimeMillis() / 320L) & 1L) == 0L) ? 1 : 0;
            }
        }
        return (((System.currentTimeMillis() / 650L) & 1L) == 0L) ? 0 : 1;
    }
}
