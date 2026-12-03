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
 * Custom 3D R6-style Soft Breach Charge mat with yellow-black hazard edges, center detonator puck,
 * red/green arming LED, and a hinged lower half that unfolds flat when slapped onto a soft wall or hatch.
 */
public class BreachChargeModel extends Model {
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "breach_charge_3d"), "main");

    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/breach_charge_3d.png");

    private final ModelPart root;
    private final ModelPart lowerPad;
    private final ModelPart ledIdle;
    private final ModelPart ledArmed;

    public BreachChargeModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.root = root;
        this.lowerPad = root.getChild("lower_pad");
        ModelPart upper = root.getChild("upper_pad");
        this.ledIdle = upper.getChild("led_idle");
        this.ledArmed = upper.getChild("led_armed");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition part = mesh.getRoot();

        // Upper adhesive pad + center detonator puck + top grip strap
        PartDefinition upper = part.addOrReplaceChild("upper_pad",
                CubeListBuilder.create()
                        .texOffs(0, 0).addBox(-6.0F, -6.0F, -1.0F, 12.0F, 6.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(30, 0).addBox(-2.0F, -2.0F, 0.5F, 4.0F, 4.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(30, 14).addBox(-3.0F, -5.2F, 0.45F, 6.0F, 1.0F, 1.0F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        upper.addOrReplaceChild("led_idle",
                CubeListBuilder.create()
                        .texOffs(30, 8).addBox(-1.0F, -1.0F, 1.75F, 2.0F, 2.0F, 1.0F, CubeDeformation.NONE),
                PartPose.ZERO
        );
        upper.addOrReplaceChild("led_armed",
                CubeListBuilder.create()
                        .texOffs(38, 8).addBox(-1.0F, -1.0F, 1.75F, 2.0F, 2.0F, 1.0F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        // Hinged lower adhesive pad (folds neatly while carried, snaps completely flat when slapped on wall!)
        part.addOrReplaceChild("lower_pad",
                CubeListBuilder.create()
                        .texOffs(0, 10).addBox(-6.0F, 0.0F, -1.0F, 12.0F, 6.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(30, 14).addBox(-3.0F, 4.2F, 0.45F, 6.0F, 1.0F, 1.0F, CubeDeformation.NONE),
                PartPose.offset(0.0F, 0.0F, 0.0F)
        );

        return LayerDefinition.create(mesh, 64, 32);
    }

    /**
     * @param foldFraction 0.0 = completely flat open (ready to slap on wall), 1.0 = folded neatly in half
     * @param armedLed     true = bright green armed LED, false = dim red standby LED
     */
    public void setupPose(float foldFraction, boolean armedLed) {
        this.lowerPad.xRot = foldFraction * -1.95F;
        this.ledIdle.visible = !armedLed;
        this.ledArmed.visible = armedLed;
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
