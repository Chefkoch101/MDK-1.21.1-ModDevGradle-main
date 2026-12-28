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
 * Heavy armored full-face NeuraLink Echo Visor helmet fitted onto PlayerModel.head (8x8x8 base head).
 * Sealed opaque ballistic faceplate (no optical viewport) + twin acoustic ear-transducer pods +
 * emissive cyan NeuraLink telemetry strips rendered at FULL_BRIGHT.
 */
public class EchoVisorModel extends Model {
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "echo_visor_3d"), "main");
    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/echo_visor_3d.png");

    private final ModelPart armorShell;
    private final ModelPart glowSlits;

    public EchoVisorModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.armorShell = root.getChild("armor_shell");
        this.glowSlits = root.getChild("glow_slits");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();

        // PlayerModel.head coords: X=[-4..4], Y=[-8..0], Z=[-4..4], front face = -Z
        root.addOrReplaceChild("armor_shell",
                CubeListBuilder.create()
                        // Heavy ballistic full helmet dome wrapping the entire head
                        .texOffs(0, 0).addBox(-4.65F, -8.85F, -4.55F, 9.3F, 8.95F, 9.2F, CubeDeformation.NONE)
                        // Reinforced upper brow crown & ballistic ridge
                        .texOffs(32, 0).addBox(-4.2F, -9.55F, -4.85F, 8.4F, 1.35F, 9.4F, CubeDeformation.NONE)
                        .texOffs(32, 16).addBox(-1.4F, -9.95F, -4.3F, 2.8F, 0.75F, 8.5F, CubeDeformation.NONE)
                        // Sealed solid ballistic front visor plate (completely blinds optical sight, maximum front protection)
                        .texOffs(0, 20).addBox(-4.35F, -7.2F, -5.15F, 8.7F, 4.1F, 1.05F, CubeDeformation.NONE)
                        // Armored mandible / jaw respirator guard
                        .texOffs(32, 26).addBox(-3.9F, -3.3F, -5.05F, 7.8F, 3.15F, 1.15F, CubeDeformation.NONE)
                        // Twin oversized acoustic ear-transducer pods (left & right)
                        .texOffs(32, 16).addBox(-5.65F, -6.5F, -2.0F, 1.25F, 3.6F, 4.2F, CubeDeformation.NONE)
                        .texOffs(32, 16).addBox( 4.40F, -6.5F, -2.0F, 1.25F, 3.6F, 4.2F, CubeDeformation.NONE)
                        // Rear NeuraLink cortical processor pack
                        .texOffs(0, 20).addBox(-3.2F, -7.4F,  4.35F, 6.4F, 4.4F, 1.05F, CubeDeformation.NONE),
                PartPose.ZERO);

        // Glowing cyan NeuraLink acoustic sensor slits & ear rings (FULL_BRIGHT)
        root.addOrReplaceChild("glow_slits",
                CubeListBuilder.create()
                        // Thin horizontal acoustic telemetry bar across sealed faceplate (NOT an eye opening)
                        .texOffs(0, 40).addBox(-3.5F, -5.55F, -5.32F, 7.0F, 0.55F, 0.30F, CubeDeformation.NONE)
                        // Temple pulse chevron strips
                        .texOffs(0, 40).addBox(-4.85F, -6.6F, -4.2F, 0.35F, 0.55F, 2.1F, CubeDeformation.NONE)
                        .texOffs(0, 40).addBox( 4.50F, -6.6F, -4.2F, 0.35F, 0.55F, 2.1F, CubeDeformation.NONE)
                        // Ear transducer glowing acoustic rings
                        .texOffs(18, 40).addBox(-5.82F, -5.45F, -0.95F, 0.30F, 1.5F, 1.9F, CubeDeformation.NONE)
                        .texOffs(18, 40).addBox( 5.52F, -5.45F, -0.95F, 0.30F, 1.5F, 1.9F, CubeDeformation.NONE)
                        // Rear cortical link LED
                        .texOffs(0, 40).addBox(-1.6F, -5.7F,  5.25F, 3.2F, 0.65F, 0.30F, CubeDeformation.NONE),
                PartPose.ZERO);

        return LayerDefinition.create(mesh, 64, 64);
    }

    public void renderShell(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay) {
        this.armorShell.render(poseStack, buffer, packedLight, packedOverlay, 0xFFFFFFFF);
    }

    public void renderGlow(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay) {
        this.glowSlits.render(poseStack, buffer, packedLight, packedOverlay, 0xFFFFFFFF);
    }

    @Override
    public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
        this.armorShell.render(poseStack, buffer, packedLight, packedOverlay, color);
        this.glowSlits.render(poseStack, buffer, packedLight, packedOverlay, color);
    }
}
