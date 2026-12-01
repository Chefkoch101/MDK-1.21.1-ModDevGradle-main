package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.resources.ResourceLocation;

/** Custom 3D model for the ground recon drone (two spinning wheels, low chassis, front lens). */
public class ReconDroneModel extends EntityModel<ReconDroneEntity> {
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "recon_drone"), "main");

    private final ModelPart root;
    private final ModelPart body;
    private final ModelPart leftWheel;
    private final ModelPart rightWheel;

    public ReconDroneModel(ModelPart root) {
        this.root = root;
        this.body = root.getChild("body");
        this.leftWheel = root.getChild("left_wheel");
        this.rightWheel = root.getChild("right_wheel");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition part = mesh.getRoot();

        // Main body (2px ground clearance), top rib, front visor, rear stabilizer, and antenna
        part.addOrReplaceChild("body",
                CubeListBuilder.create()
                        .texOffs(0, 0).addBox(-3.0F, -2.0F, -2.5F, 6.0F, 4.0F, 5.0F, CubeDeformation.NONE)
                        .texOffs(24, 0).addBox(-2.5F, -2.6F, -1.5F, 5.0F, 1.0F, 3.0F, CubeDeformation.NONE)
                        .texOffs(24, 6).addBox(-2.0F, -1.0F, -3.1F, 4.0F, 2.0F, 1.0F, CubeDeformation.NONE)
                        .texOffs(42, 0).addBox(-1.5F, 0.0F, 2.3F, 3.0F, 2.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(54, 0).addBox(1.2F, -4.5F, 1.4F, 1.0F, 3.0F, 1.0F, CubeDeformation.NONE),
                PartPose.offset(0.0F, 21.0F, 0.0F)
        );

        // Left wheel (3px radius touches ground at y = 24.0)
        part.addOrReplaceChild("left_wheel",
                CubeListBuilder.create()
                        .texOffs(0, 12).addBox(-1.0F, -3.0F, -3.0F, 2.0F, 6.0F, 6.0F, CubeDeformation.NONE)
                        .texOffs(18, 12).addBox(-1.3F, -1.5F, -1.5F, 3.0F, 3.0F, 3.0F, CubeDeformation.NONE),
                PartPose.offset(3.8F, 21.0F, 0.0F)
        );

        // Right wheel
        part.addOrReplaceChild("right_wheel",
                CubeListBuilder.create()
                        .texOffs(34, 12).addBox(-1.0F, -3.0F, -3.0F, 2.0F, 6.0F, 6.0F, CubeDeformation.NONE)
                        .texOffs(18, 19).addBox(-1.7F, -1.5F, -1.5F, 3.0F, 3.0F, 3.0F, CubeDeformation.NONE),
                PartPose.offset(-3.8F, 21.0F, 0.0F)
        );

        return LayerDefinition.create(mesh, 64, 32);
    }

    @Override
    public void setupAnim(
            ReconDroneEntity entity,
            float limbSwing,
            float limbSwingAmount,
            float ageInTicks,
            float netHeadYaw,
            float headPitch
    ) {
        this.body.xRot = headPitch * 0.008F;
        this.leftWheel.xRot = limbSwing;
        this.rightWheel.xRot = limbSwing;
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
