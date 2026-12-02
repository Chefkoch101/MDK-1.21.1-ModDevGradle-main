package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

/**
 * Custom 3D rugged off-white chamfered Logic Bomb Tablet (Dokkaebi-style).
 * Screen quad is rendered full-bright directly inside the dark front bezel by SignalHackerItemRenderer.
 */
public class SignalHackerModel extends Model {
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "signal_hacker_3d"), "main");

    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/signal_hacker_3d.png");

    private final ModelPart root;

    public SignalHackerModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.root = root;
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition part = mesh.getRoot();

        // Main off-white tablet chassis + chamfered side/top/bottom rugged bumper rails + rear grip pads
        part.addOrReplaceChild("chassis",
                CubeListBuilder.create()
                        .texOffs(0, 0).addBox(-7.0F, -4.5F, -1.0F, 14.0F, 9.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(32, 0).addBox(-7.9F, -3.5F, -1.05F, 2.0F, 7.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(32, 0).addBox(5.9F, -3.5F, -1.05F, 2.0F, 7.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(0, 12).addBox(-6.0F, -5.2F, -1.05F, 12.0F, 1.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(0, 12).addBox(-6.0F, 4.2F, -1.05F, 12.0F, 1.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(32, 12).addBox(-6.5F, -2.5F, -1.35F, 3.0F, 5.0F, 1.0F, CubeDeformation.NONE)
                        .texOffs(32, 12).addBox(3.5F, -2.5F, -1.35F, 3.0F, 5.0F, 1.0F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        return LayerDefinition.create(mesh, 64, 32);
    }

    @Override
    public void renderToBuffer(
            PoseStack poseStack,
            VertexConsumer buffer,
            int packedLight,
            int packedOverlay,
            int color
    ) {
        this.root.render(poseStack, buffer, packedLight, packedOverlay, color);
    }
}
