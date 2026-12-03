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
 * Custom 3D folding R6-style Barricade / Castle Armored Panel.
 * The lower slat half unfolds downward along the central hinge as both hands pull the barricade down across the doorway.
 */
public class BarricadeModel extends Model {
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "barricade_3d"), "main");

    public static final ResourceLocation WOOD_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/barricade_3d.png");

    public static final ResourceLocation CASTLE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/castle_barricade_3d.png");

    private final ModelPart root;
    private final ModelPart bottomHalf;

    public BarricadeModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.root = root;
        this.bottomHalf = root.getChild("bottom_half");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition part = mesh.getRoot();

        // Upper panel slats + top frame clamp bar + corner brackets
        part.addOrReplaceChild("top_half",
                CubeListBuilder.create()
                        .texOffs(0, 0).addBox(-7.0F, -6.0F, -1.0F, 14.0F, 6.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(34, 0).addBox(-6.0F, -6.6F, -1.1F, 12.0F, 2.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(34, 6).addBox(-7.4F, -6.3F, -1.2F, 3.0F, 3.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(34, 6).addBox(4.4F, -6.3F, -1.2F, 3.0F, 3.0F, 2.0F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        // Hinged lower panel slats (folds up neatly against back/front when carried, unfolds straight down when pulling!)
        part.addOrReplaceChild("bottom_half",
                CubeListBuilder.create()
                        .texOffs(0, 10).addBox(-7.0F, 0.0F, -1.0F, 14.0F, 6.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(34, 0).addBox(-6.0F, 4.6F, -1.1F, 12.0F, 2.0F, 2.0F, CubeDeformation.NONE),
                PartPose.offset(0.0F, 0.0F, 0.0F)
        );

        return LayerDefinition.create(mesh, 64, 32);
    }

    /**
     * @param unrollFraction 0.0 = folded in half (carried); 1.0 = completely unrolled flat!
     */
    public void setupPose(float unrollFraction) {
        this.bottomHalf.xRot = (1.0F - unrollFraction) * -2.25F;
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
