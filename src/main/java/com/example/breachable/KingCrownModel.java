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
 * Full 3D Tactical Royal Crown model fitted cleanly onto PlayerModel.head (8x8x8 base head).
 * Separate 'gems' child allows rendering royal visor jewels at FULL_BRIGHT!
 */
public class KingCrownModel extends Model {
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "king_crown_3d"), "main");
    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/king_crown_3d.png");

    private final ModelPart crownFrame;
    private final ModelPart gems;

    public KingCrownModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.crownFrame = root.getChild("crown_frame");
        this.gems = root.getChild("gems");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();

        // Player head in ModelPart coords: X=[-4..4], Y=[-8..0], Z=[-4..4] (front is -Z!)
        root.addOrReplaceChild("crown_frame",
                CubeListBuilder.create()
                        // Obsidian tactical inner liner band hugging the upper helmet brow
                        .texOffs(32, 0).addBox(-4.35F, -9.2F, -4.35F, 8.7F, 2.2F, 8.7F, CubeDeformation.NONE)
                        // Golden royal circlet ring (4 crisp side bars wrapping around the brow)
                        .texOffs(0, 0).addBox(-4.75F, -9.5F, -4.75F, 9.5F, 1.9F, 1.1F, CubeDeformation.NONE)  // front
                        .texOffs(0, 0).addBox(-4.75F, -9.5F,  3.65F, 9.5F, 1.9F, 1.1F, CubeDeformation.NONE)  // back
                        .texOffs(0, 0).addBox(-4.75F, -9.5F, -3.65F, 1.1F, 1.9F, 7.3F, CubeDeformation.NONE)  // left
                        .texOffs(0, 0).addBox( 3.65F, -9.5F, -3.65F, 1.1F, 1.9F, 7.3F, CubeDeformation.NONE)  // right
                        // Tactical ballistic cheek/brow guard lip in dark obsidian-gold
                        .texOffs(32, 16).addBox(-4.65F, -7.8F, -4.85F, 9.3F, 0.9F, 1.2F, CubeDeformation.NONE)
                        // Front tallest royal spire + cross finial!
                        .texOffs(0, 16).addBox(-1.2F, -12.6F, -4.8F, 2.4F, 3.2F, 1.1F, CubeDeformation.NONE)
                        .texOffs(0, 16).addBox(-0.55F, -14.1F, -4.8F, 1.1F, 1.7F, 1.1F, CubeDeformation.NONE)
                        .texOffs(0, 16).addBox(-1.35F, -13.45F, -4.78F, 2.7F, 0.7F, 1.05F, CubeDeformation.NONE)
                        // 4 Corner spires (front-L, front-R, back-L, back-R)
                        .texOffs(0, 16).addBox(-4.75F, -12.1F, -4.75F, 1.6F, 2.7F, 1.6F, CubeDeformation.NONE)
                        .texOffs(0, 16).addBox( 3.15F, -12.1F, -4.75F, 1.6F, 2.7F, 1.6F, CubeDeformation.NONE)
                        .texOffs(0, 16).addBox(-4.75F, -11.7F,  3.15F, 1.6F, 2.3F, 1.6F, CubeDeformation.NONE)
                        .texOffs(0, 16).addBox( 3.15F, -11.7F,  3.15F, 1.6F, 2.3F, 1.6F, CubeDeformation.NONE)
                        // Side & rear mid-spires
                        .texOffs(0, 16).addBox(-4.75F, -11.9F, -0.9F, 1.2F, 2.5F, 1.8F, CubeDeformation.NONE)
                        .texOffs(0, 16).addBox( 3.55F, -11.9F, -0.9F, 1.2F, 2.5F, 1.8F, CubeDeformation.NONE)
                        .texOffs(0, 16).addBox(-1.1F, -11.9F,  3.55F, 2.2F, 2.5F, 1.2F, CubeDeformation.NONE)
                        // Inner royal velvet dome cap
                        .texOffs(32, 32).addBox(-3.6F, -10.5F, -3.6F, 7.2F, 1.8F, 7.2F, CubeDeformation.NONE),
                PartPose.ZERO);

        // Glowing tactical gems (front ruby, side sapphires, rear ruby)
        root.addOrReplaceChild("gems",
                CubeListBuilder.create()
                        .texOffs(0, 36).addBox(-0.75F, -10.9F, -5.05F, 1.5F, 1.6F, 0.5F, CubeDeformation.NONE)
                        .texOffs(16, 36).addBox(-3.2F, -9.1F, -4.95F, 1.1F, 1.0F, 0.45F, CubeDeformation.NONE)
                        .texOffs(16, 36).addBox( 2.1F, -9.1F, -4.95F, 1.1F, 1.0F, 0.45F, CubeDeformation.NONE)
                        .texOffs(16, 36).addBox(-4.95F, -9.1F, -0.55F, 0.45F, 1.0F, 1.1F, CubeDeformation.NONE)
                        .texOffs(16, 36).addBox( 4.50F, -9.1F, -0.55F, 0.45F, 1.0F, 1.1F, CubeDeformation.NONE)
                        .texOffs(0, 36).addBox(-0.65F, -9.2F,  4.50F, 1.3F, 1.1F, 0.45F, CubeDeformation.NONE),
                PartPose.ZERO);

        return LayerDefinition.create(mesh, 64, 64);
    }

    public void renderFrame(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay) {
        this.crownFrame.render(poseStack, buffer, packedLight, packedOverlay, 0xFFFFFFFF);
    }

    public void renderGems(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay) {
        this.gems.render(poseStack, buffer, packedLight, packedOverlay, 0xFFFFFFFF);
    }

    @Override
    public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
        this.crownFrame.render(poseStack, buffer, packedLight, packedOverlay, color);
        this.gems.render(poseStack, buffer, packedLight, packedOverlay, color);
    }
}
