package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Custom 3D renderer for both Wood Barricades and Castle Armored Panels. */
public class BarricadeItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static BarricadeItemRenderer instance;
    @Nullable
    private BarricadeModel model;

    private BarricadeItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static BarricadeItemRenderer getInstance() {
        if (instance == null) {
            instance = new BarricadeItemRenderer();
        }
        return instance;
    }

    public static void invalidateModel() {
        if (instance != null) {
            instance.model = null;
        }
    }

    private BarricadeModel getOrBakeModel() {
        if (this.model == null) {
            this.model = new BarricadeModel(Minecraft.getInstance().getEntityModels().bakeLayer(BarricadeModel.LAYER_LOCATION));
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
        BarricadeModel barModel = getOrBakeModel();

        float unrollFrac = 0.15F;
        if (displayContext == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                || displayContext == ItemDisplayContext.FIRST_PERSON_LEFT_HAND) {
            float override = TacticalAnimationClient.getBarricadeUnrollOverride();
            unrollFrac = override >= 0.0F ? override : 0.15F;
        } else if (displayContext == ItemDisplayContext.GUI || displayContext == ItemDisplayContext.FIXED) {
            unrollFrac = 1.0F;
        }

        barModel.setupPose(unrollFrac);

        boolean armored = stack.getItem() instanceof BarricadeItem bi && bi.isArmored();
        ResourceLocation tex = armored ? BarricadeModel.CASTLE_TEXTURE : BarricadeModel.WOOD_TEXTURE;

        poseStack.pushPose();
        poseStack.translate(0.5F, 0.50F, 0.5F);
        poseStack.scale(-1.0F, -1.0F, 1.0F);

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(tex));
        barModel.renderToBuffer(poseStack, vc, packedLight, packedOverlay, 0xFFFFFFFF);
        poseStack.popPose();
    }
}
