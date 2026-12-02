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
 * Custom 3D hinged Exothermic Breach Charge (Thermite mat).
 * Side wings fold inward while carried and snap completely flat when unfolding/slapping onto a reinforced wall.
 */
public class ThermiteModel extends Model {
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "thermite_3d"), "main");

    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/thermite_3d.png");

    private final ModelPart root;
    private final ModelPart leftWing;
    private final ModelPart rightWing;
    private final ModelPart ledIdle;
    private final ModelPart ledActive;

    public ThermiteModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.root = root;
        this.leftWing = root.getChild("left_wing");
        this.rightWing = root.getChild("right_wing");
        ModelPart center = root.getChild("center_panel");
        this.ledIdle = center.getChild("led_idle");
        this.ledActive = center.getChild("led_active");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition part = mesh.getRoot();

        // Center ballistic panel with exothermic charge strips, steel clamp bars, and center igniter puck
        PartDefinition center = part.addOrReplaceChild("center_panel",
                CubeListBuilder.create()
                        .texOffs(0, 0).addBox(-3.0F, -6.0F, -1.0F, 6.0F, 12.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(32, 0).addBox(-2.0F, -2.0F, 0.4F, 4.0F, 4.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(0, 15).addBox(-5.0F, -6.2F, -1.1F, 10.0F, 1.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(0, 15).addBox(-5.0F, 5.2F, -1.1F, 10.0F, 1.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(0, 19).addBox(-3.0F, -4.4F, 0.35F, 6.0F, 2.0F, 1.0F, CubeDeformation.NONE)
                        .texOffs(0, 19).addBox(-3.0F, 2.4F, 0.35F, 6.0F, 2.0F, 1.0F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        // Status LEDs embedded in center igniter puck
        center.addOrReplaceChild("led_idle",
                CubeListBuilder.create()
                        .texOffs(44, 0).addBox(-1.0F, -1.0F, 1.65F, 2.0F, 2.0F, 1.0F, CubeDeformation.NONE),
                PartPose.ZERO
        );
        center.addOrReplaceChild("led_active",
                CubeListBuilder.create()
                        .texOffs(50, 0).addBox(-1.0F, -1.0F, 1.65F, 2.0F, 2.0F, 1.0F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        // Hinged left & right folding mat wings
        part.addOrReplaceChild("left_wing",
                CubeListBuilder.create()
                        .texOffs(16, 0).addBox(-3.0F, -6.0F, -0.5F, 3.0F, 12.0F, 1.0F, CubeDeformation.NONE),
                PartPose.offset(-3.0F, 0.0F, 0.0F)
        );
        part.addOrReplaceChild("right_wing",
                CubeListBuilder.create()
                        .texOffs(24, 0).addBox(0.0F, -6.0F, -0.5F, 3.0F, 12.0F, 1.0F, CubeDeformation.NONE),
                PartPose.offset(3.0F, 0.0F, 0.0F)
        );

        return LayerDefinition.create(mesh, 64, 32);
    }

    /**
     * @param foldFraction 0.0 = completely flat open (ready to slap on wall), 1.0 = folded inward (62 deg)
     * @param activeLed    true to light the glowing amber ignition LED
     */
    public void setupPose(float foldFraction, boolean activeLed) {
        float angleRad = foldFraction * 1.08F;
        this.leftWing.yRot = angleRad;
        this.rightWing.yRot = -angleRad;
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
