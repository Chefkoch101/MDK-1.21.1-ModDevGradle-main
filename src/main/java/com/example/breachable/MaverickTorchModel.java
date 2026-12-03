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

public final class MaverickTorchModel extends Model {

    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/maverick_torch_3d.png");
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "maverick_torch_3d"), "main");

    private final ModelPart root;
    private final ModelPart valveWheel;
    private final ModelPart flameJet;

    public MaverickTorchModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.root = root;
        this.valveWheel = root.getChild("valve_wheel");
        this.flameJet = root.getChild("flame_jet");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition part = mesh.getRoot();

        part.addOrReplaceChild("tank",
                CubeListBuilder.create()
                        .texOffs(2, 2).addBox(-2.2F, 0.0F, -2.2F, 4.4F, 9.0F, 4.4F, CubeDeformation.NONE)
                        .texOffs(2, 2).addBox(-2.5F, 0.8F, -1.5F, 5.0F, 7.4F, 3.0F, CubeDeformation.NONE)
                        .texOffs(2, 2).addBox(-1.5F, 0.8F, -2.5F, 3.0F, 7.4F, 5.0F, CubeDeformation.NONE)
                        .texOffs(4, 34).addBox(-2.3F, 8.8F, -2.3F, 4.6F, 1.0F, 4.6F, CubeDeformation.NONE)
                        .texOffs(4, 34).addBox(-1.8F, -1.0F, -1.8F, 3.6F, 1.2F, 3.6F, CubeDeformation.NONE),
                PartPose.ZERO);

        part.addOrReplaceChild("regulator_and_barrel",
                CubeListBuilder.create()
                        .texOffs(34, 2).addBox(-1.6F, -3.2F, -1.8F, 3.2F, 2.4F, 3.8F, CubeDeformation.NONE)
                        .texOffs(2, 34).addBox(-1.1F, -2.4F, 2.0F, 2.2F, 7.2F, 1.8F, CubeDeformation.NONE)
                        .texOffs(34, 34).addBox(-0.6F, -0.4F, 1.1F, 1.2F, 2.0F, 1.1F, CubeDeformation.NONE)
                        .texOffs(2, 34).addBox(-0.9F, -2.6F, -8.8F, 1.8F, 1.6F, 7.2F, CubeDeformation.NONE)
                        .texOffs(4, 36).addBox(-1.2F, -2.9F, -6.2F, 2.4F, 2.2F, 3.4F, CubeDeformation.NONE)
                        .texOffs(34, 4).addBox(-1.1F, -2.8F, -10.8F, 2.2F, 2.0F, 2.2F, CubeDeformation.NONE)
                        .texOffs(34, 4).addBox(-0.7F, -2.4F, -12.0F, 1.4F, 1.2F, 1.3F, CubeDeformation.NONE),
                PartPose.ZERO);

        part.addOrReplaceChild("valve_wheel",
                CubeListBuilder.create()
                        .texOffs(34, 34).addBox(-0.6F, -0.4F, -0.4F, 1.0F, 0.8F, 0.8F, CubeDeformation.NONE)
                        .texOffs(34, 34).addBox(0.3F, -1.4F, -1.4F, 0.7F, 2.8F, 2.8F, CubeDeformation.NONE),
                PartPose.offset(1.6F, -2.0F, 0.1F));

        part.addOrReplaceChild("flame_jet",
                CubeListBuilder.create()
                        .texOffs(50, 34).addBox(-0.55F, -0.55F, -4.4F, 1.1F, 1.1F, 4.4F, CubeDeformation.NONE)
                        .texOffs(50, 50).addBox(-0.30F, -0.30F, -6.2F, 0.6F, 0.6F, 6.2F, CubeDeformation.NONE),
                PartPose.offset(0.0F, -1.8F, -12.0F));

        return LayerDefinition.create(mesh, 64, 64);
    }

    public void setupPose(boolean burning, float pulse) {
        this.flameJet.visible = burning;
        if (burning) {
            this.flameJet.zScale = 0.85F + pulse * 0.35F;
            this.valveWheel.xRot = pulse * 2.2F;
        } else {
            this.valveWheel.xRot = 0.0F;
        }
    }

    @Override
    public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
        this.root.render(poseStack, buffer, packedLight, packedOverlay, color);
    }
}
