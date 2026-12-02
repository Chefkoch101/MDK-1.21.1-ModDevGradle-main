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
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Custom 3D item renderer for Dokkaebi's Signal Hacker (Logic Bomb Tablet).
 * Renders the rugged white tablet chassis plus a full-bright live animated display:
 * - Frame 0: Standby screen
 * - Frames 1..5: Progressive 5-target selection checklist lighting up & checking off one by one
 * - Frames 6..7: Pulsing Logic Bomb broadcast screen (goblin emblem + crossed batons + active waves)
 */
public class SignalHackerItemRenderer extends BlockEntityWithoutLevelRenderer {
    public static final ResourceLocation SCREEN_ATLAS =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/signal_hacker_screens.png");

    private static SignalHackerItemRenderer instance;
    @Nullable
    private SignalHackerModel model;

    private SignalHackerItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static SignalHackerItemRenderer getInstance() {
        if (instance == null) {
            instance = new SignalHackerItemRenderer();
        }
        return instance;
    }

    public static void invalidateModel() {
        if (instance != null) {
            instance.model = null;
        }
    }

    private SignalHackerModel getOrBakeModel() {
        if (this.model == null) {
            this.model = new SignalHackerModel(Minecraft.getInstance().getEntityModels().bakeLayer(SignalHackerModel.LAYER_LOCATION));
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
        SignalHackerModel tabletModel = getOrBakeModel();
        int screenFrame = resolveScreenFrame(stack, displayContext);

        poseStack.pushPose();
        poseStack.translate(0.5F, 0.50F, 0.5F);
        poseStack.scale(-1.0F, -1.0F, 1.0F);

        // 1. Render rugged white 3D tablet chassis
        VertexConsumer bodyVc = buffer.getBuffer(RenderType.entityCutoutNoCull(SignalHackerModel.TEXTURE));
        tabletModel.renderToBuffer(poseStack, bodyVc, packedLight, packedOverlay, 0xFFFFFFFF);

        // 2. Render full-bright live animated screen quad flush on the front (+Z) display face!
        // Note: after scale(-1, -1, 1), ModelPart X=-6..+6 -> world X=+6..-6, Y=-3.5..+3.5 -> world Y=+3.5..-3.5, Z=+1.0/16 = +0.0625
        // So visually right-side-up & non-mirrored facing +Z toward the player:
        //   left edge = +0.39F (after -X scale = visual left), right edge = -0.39F (visual right)
        //   top edge  = -0.225F (after -Y scale = visual top), bottom edge = +0.225F (visual bottom)
        int col = screenFrame & 1;
        int row = (screenFrame >> 1) & 3;
        float u0 = col * 0.5F;
        float u1 = u0 + 0.5F;
        float v0 = row * 0.25F;
        float v1 = v0 + 0.25F;

        float sxL = 0.395F;
        float sxR = -0.395F;
        float syT = -0.228F;
        float syB = 0.228F;
        float sz  = 0.068F;

        Matrix4f mat = poseStack.last().pose();
        VertexConsumer scrVc = buffer.getBuffer(RenderType.entityCutoutNoCull(SCREEN_ATLAS));
        int fullBright = LightTexture.FULL_BRIGHT;
        scrVc.addVertex(mat, sxL, syB, sz).setColor(255, 255, 255, 255).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(fullBright).setNormal(0.0F, 0.0F, 1.0F);
        scrVc.addVertex(mat, sxR, syB, sz).setColor(255, 255, 255, 255).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(fullBright).setNormal(0.0F, 0.0F, 1.0F);
        scrVc.addVertex(mat, sxR, syT, sz).setColor(255, 255, 255, 255).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(fullBright).setNormal(0.0F, 0.0F, 1.0F);
        scrVc.addVertex(mat, sxL, syT, sz).setColor(255, 255, 255, 255).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(fullBright).setNormal(0.0F, 0.0F, 1.0F);

        poseStack.popPose();
    }

    private static int resolveScreenFrame(ItemStack stack, ItemDisplayContext ctx) {
        int override = TacticalAnimationClient.getActiveHackerScreenFrame();
        if (override >= 0 && (ctx == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                || ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND)) {
            return override;
        }
        if (ctx == ItemDisplayContext.GUI || ctx == ItemDisplayContext.FIXED) {
            return 6; // Iconic Dokkaebi Logic Bomb emblem in inventory/item frames!
        }

        Minecraft mc = Minecraft.getInstance();
        Player actor = (ctx == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND)
                ? TacticalAnimationClient.getCurrentRenderingPlayer()
                : mc.player;

        if (actor != null && actor.isUsingItem() && actor.getUseItem().is(Breachable.SIGNAL_HACKER_ITEM.get())) {
            int total = Math.max(10, actor.getUseItem().getUseDuration(actor));
            float remaining = Math.max(0.0F, actor.getUseItemRemainingTicks() - TacticalAnimationClient.getLastPartialTick());
            float progress = Mth.clamp((total - remaining) / (float) total, 0.0F, 1.0F);
            return frameForProgress(progress);
        }
        return 0;
    }

    public static int frameForProgress(float progress) {
        if (progress < 0.14F) return 0; // Raising tablet (standby)
        if (progress < 0.26F) return 1; // Target 1 selected
        if (progress < 0.38F) return 2; // Target 2 selected
        if (progress < 0.50F) return 3; // Target 3 selected
        if (progress < 0.62F) return 4; // Target 4 selected
        if (progress < 0.84F) return 5; // All 5 targets selected + Execute highlighted
        return (((System.currentTimeMillis() / 130L) & 1L) == 0L) ? 6 : 7; // Pulsing Logic Bomb broadcast!
    }
}
