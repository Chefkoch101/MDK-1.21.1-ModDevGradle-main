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
 * Custom 3D hinged tactical Defuser briefcase model.
 * Lid pivots along the rear hinge (+108 deg when planting) revealing the inner terminal screen and keypad.
 */
public class DefuserModel extends Model {
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "defuser_3d"), "main");

    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/defuser_3d.png");

    private final ModelPart root;
    private final ModelPart lid;
    private final ModelPart ledIdle;
    private final ModelPart ledActive;

    public DefuserModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.root = root;
        this.lid = root.getChild("lid");
        this.ledIdle = this.lid.getChild("led_idle");
        this.ledActive = this.lid.getChild("led_active");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition part = mesh.getRoot();

        // Lower rugged case body + recessed keypad + front carry handle + front latches
        part.addOrReplaceChild("base",
                CubeListBuilder.create()
                        .texOffs(0, 0).addBox(-6.0F, -2.0F, -4.5F, 12.0F, 3.0F, 9.0F, CubeDeformation.NONE)
                        .texOffs(0, 23).addBox(-4.5F, -2.35F, -3.0F, 9.0F, 1.0F, 6.0F, CubeDeformation.NONE)
                        .texOffs(42, 0).addBox(-2.5F, -1.2F, 4.5F, 5.0F, 2.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(42, 5).addBox(-4.6F, -2.2F, 4.0F, 2.0F, 2.0F, 1.0F, CubeDeformation.NONE)
                        .texOffs(42, 5).addBox(2.6F, -2.2F, 4.0F, 2.0F, 2.0F, 1.0F, CubeDeformation.NONE),
                PartPose.offset(0.0F, 0.0F, 0.0F)
        );

        // Hinged clamshell lid pivoted along the back edge (z = -4.5, y = -2.0)
        PartDefinition lidPart = part.addOrReplaceChild("lid",
                CubeListBuilder.create()
                        .texOffs(0, 12).addBox(-6.0F, -2.0F, 0.0F, 12.0F, 2.0F, 9.0F, CubeDeformation.NONE)
                        .texOffs(30, 23).addBox(-4.5F, -0.6F, 1.5F, 9.0F, 1.0F, 6.0F, CubeDeformation.NONE),
                PartPose.offset(0.0F, -2.0F, -4.5F)
        );

        // Status LEDs (swapped via visibility for idle amber vs. active blinking cyan)
        lidPart.addOrReplaceChild("led_idle",
                CubeListBuilder.create()
                        .texOffs(42, 12).addBox(3.2F, -2.35F, 6.4F, 2.0F, 1.0F, 2.0F, CubeDeformation.NONE),
                PartPose.ZERO
        );
        lidPart.addOrReplaceChild("led_active",
                CubeListBuilder.create()
                        .texOffs(50, 12).addBox(3.2F, -2.35F, 6.4F, 2.0F, 1.0F, 2.0F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        return LayerDefinition.create(mesh, 64, 32);
    }

    public void setupPose(float openFraction, boolean activeLed) {
        // Positive xRot in Mojmap ModelPart space swings the lid up & back toward 108 degrees
        this.lid.xRot = openFraction * 1.88F;
        this.ledIdle.visible = !activeLed;
        this.ledActive.visible = activeLed;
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
