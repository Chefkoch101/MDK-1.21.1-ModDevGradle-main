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
import net.minecraft.util.Mth;

public final class SnapTrapModel extends Model {

    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/snap_trap_3d.png");
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "snap_trap_3d"), "main");

    private final ModelPart root;
    private final ModelPart jawFront;
    private final ModelPart jawBack;
    private final ModelPart plate;

    public SnapTrapModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.root = root;
        this.jawFront = root.getChild("jaw_front");
        this.jawBack = root.getChild("jaw_back");
        this.plate = root.getChild("plate");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition part = mesh.getRoot();

        // Matte gunmetal outer steel frame mat (UV 0..31, 0..31)
        part.addOrReplaceChild("base",
                CubeListBuilder.create()
                        .texOffs(2, 2).addBox(-6.5F, -0.6F, -6.5F, 13.0F, 1.2F, 13.0F, CubeDeformation.NONE)
                        .texOffs(34, 34).addBox(-7.0F, -1.0F, -1.5F, 1.0F, 1.8F, 3.0F, CubeDeformation.NONE)
                        .texOffs(34, 34).addBox(6.0F, -1.0F, -1.5F, 1.0F, 1.8F, 3.0F, CubeDeformation.NONE),
                PartPose.ZERO);

        // Yellow-brass central pressure trigger plate (UV 0..31, 32..63)
        part.addOrReplaceChild("plate",
                CubeListBuilder.create()
                        .texOffs(4, 36).addBox(-2.8F, -1.3F, -2.8F, 5.6F, 0.8F, 5.6F, CubeDeformation.NONE),
                PartPose.ZERO);

        // Hinged front toothed steel clamp jaw (pivots open flat during deployment!)
        part.addOrReplaceChild("jaw_front",
                CubeListBuilder.create()
                        .texOffs(34, 2).addBox(-5.6F, -1.8F, -5.6F, 11.2F, 1.6F, 1.6F, CubeDeformation.NONE)
                        .texOffs(34, 2).addBox(-5.6F, -1.4F, -4.4F, 1.2F, 1.2F, 4.4F, CubeDeformation.NONE)
                        .texOffs(34, 2).addBox(4.4F, -1.4F, -4.4F, 1.2F, 1.2F, 4.4F, CubeDeformation.NONE),
                PartPose.ZERO);

        // Hinged rear toothed steel clamp jaw
        part.addOrReplaceChild("jaw_back",
                CubeListBuilder.create()
                        .texOffs(34, 2).addBox(-5.6F, -1.8F, 4.0F, 11.2F, 1.6F, 1.6F, CubeDeformation.NONE)
                        .texOffs(34, 2).addBox(-5.6F, -1.4F, 0.0F, 1.2F, 1.2F, 4.4F, CubeDeformation.NONE)
                        .texOffs(34, 2).addBox(4.4F, -1.4F, 0.0F, 1.2F, 1.2F, 4.4F, CubeDeformation.NONE),
                PartPose.ZERO);

        return LayerDefinition.create(mesh, 64, 64);
    }

    /** openFraction: 0.0 = folded/closed jaws (carried), 1.0 = fully open armed mat! */
    public void setOpenFraction(float openFraction, float platePress) {
        float open = Mth.clamp(openFraction, 0.0F, 1.0F);
        float closedAngle = 1.05F * (1.0F - open);
        this.jawFront.xRot = -closedAngle;
        this.jawBack.xRot = closedAngle;
        this.plate.y = Mth.clamp(platePress, 0.0F, 1.0F) * 0.35F;
    }

    @Override
    public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
        this.root.render(poseStack, buffer, packedLight, packedOverlay, color);
    }
}
