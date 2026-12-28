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

public final class RiftClawsModel extends Model {

    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/rift_claws_3d.png");
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "rift_claws_3d"), "main");

    private final ModelPart root;
    private final ModelPart clawLeft;
    private final ModelPart clawMid;
    private final ModelPart clawRight;
    private final ModelPart riftCore;

    public RiftClawsModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.root = root;
        this.clawLeft = root.getChild("claw_left");
        this.clawMid = root.getChild("claw_mid");
        this.clawRight = root.getChild("claw_right");
        this.riftCore = root.getChild("rift_core");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition part = mesh.getRoot();

        // Dark obsidian-graphite armored forearm cuff & knuckle guard (UV 0..31, 0..31)
        part.addOrReplaceChild("gauntlet",
                CubeListBuilder.create()
                        // Forearm cuff
                        .texOffs(2, 2).addBox(-2.6F, -2.0F, 1.0F, 5.2F, 4.0F, 6.2F, CubeDeformation.NONE)
                        // Hand dorsal plate
                        .texOffs(2, 2).addBox(-2.9F, -2.3F, -2.4F, 5.8F, 3.4F, 3.8F, CubeDeformation.NONE)
                        // Raised knuckle ridge & side plates
                        .texOffs(34, 2).addBox(-3.2F, -2.6F, -3.2F, 6.4F, 1.6F, 2.0F, CubeDeformation.NONE)
                        .texOffs(34, 2).addBox(-3.0F, -1.6F, 2.0F, 0.7F, 3.2F, 4.4F, CubeDeformation.NONE)
                        .texOffs(34, 2).addBox(2.3F, -1.6F, 2.0F, 0.7F, 3.2F, 4.4F, CubeDeformation.NONE),
                PartPose.ZERO);

        // Glowing violet abyssal core crystal on back of hand (UV 0..31, 32..63)
        part.addOrReplaceChild("rift_core",
                CubeListBuilder.create()
                        .texOffs(4, 36).addBox(-1.4F, -2.75F, -1.2F, 2.8F, 0.9F, 3.4F, CubeDeformation.NONE)
                        .texOffs(6, 38).addBox(-0.8F, -3.1F, -0.4F, 1.6F, 0.6F, 2.0F, CubeDeformation.NONE),
                PartPose.ZERO);

        // Left serrated claw: steel base -> curved mid-blade -> glowing violet-crimson razor tip
        part.addOrReplaceChild("claw_left",
                CubeListBuilder.create()
                        .texOffs(34, 4).addBox(-0.55F, -0.7F, -4.4F, 1.1F, 1.4F, 4.4F, CubeDeformation.NONE)
                        .texOffs(34, 4).addBox(-0.45F, -0.35F, -8.4F, 0.9F, 1.15F, 4.2F, CubeDeformation.NONE)
                        .texOffs(36, 36).addBox(-0.30F, 0.25F, -12.0F, 0.6F, 0.85F, 3.8F, CubeDeformation.NONE),
                PartPose.offsetAndRotation(-2.0F, -1.5F, -2.8F, 0.10F, 0.14F, -0.06F));

        // Center (longest) predator claw
        part.addOrReplaceChild("claw_mid",
                CubeListBuilder.create()
                        .texOffs(34, 4).addBox(-0.60F, -0.8F, -5.0F, 1.2F, 1.55F, 5.0F, CubeDeformation.NONE)
                        .texOffs(34, 4).addBox(-0.48F, -0.40F, -9.8F, 0.96F, 1.2F, 5.0F, CubeDeformation.NONE)
                        .texOffs(36, 36).addBox(-0.32F, 0.30F, -14.0F, 0.64F, 0.9F, 4.4F, CubeDeformation.NONE),
                PartPose.offsetAndRotation(0.0F, -1.7F, -3.0F, 0.08F, 0.0F, 0.0F));

        // Right serrated claw
        part.addOrReplaceChild("claw_right",
                CubeListBuilder.create()
                        .texOffs(34, 4).addBox(-0.55F, -0.7F, -4.4F, 1.1F, 1.4F, 4.4F, CubeDeformation.NONE)
                        .texOffs(34, 4).addBox(-0.45F, -0.35F, -8.4F, 0.9F, 1.15F, 4.2F, CubeDeformation.NONE)
                        .texOffs(36, 36).addBox(-0.30F, 0.25F, -12.0F, 0.6F, 0.85F, 3.8F, CubeDeformation.NONE),
                PartPose.offsetAndRotation(2.0F, -1.5F, -2.8F, 0.10F, -0.14F, 0.06F));

        return LayerDefinition.create(mesh, 64, 64);
    }

    public void setupPose(boolean slashing, float slashProgress, float pulse) {
        float flex = slashing ? Mth.sin(Mth.clamp(slashProgress, 0.0F, 1.0F) * Mth.PI) : 0.0F;
        float idleTwitch = Mth.sin(pulse * 6.283F) * 0.03F;

        this.clawLeft.xRot = 0.10F + flex * 0.38F + idleTwitch;
        this.clawLeft.yRot = 0.14F + flex * 0.14F;

        this.clawMid.xRot = 0.08F + flex * 0.44F - idleTwitch * 0.7F;
        this.clawMid.yRot = 0.0F;

        this.clawRight.xRot = 0.10F + flex * 0.38F + idleTwitch;
        this.clawRight.yRot = -0.14F - flex * 0.14F;

        float coreScale = 1.0F + pulse * 0.12F + flex * 0.22F;
        this.riftCore.xScale = coreScale;
        this.riftCore.zScale = coreScale;
    }

    @Override
    public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
        this.root.render(poseStack, buffer, packedLight, packedOverlay, color);
    }
}
