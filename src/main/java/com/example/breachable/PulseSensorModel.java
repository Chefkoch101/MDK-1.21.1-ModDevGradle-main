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
 * Custom 3D R6-style Cardiac Pulse Sensor with a true hollow window frame,
 * bottom grip, top emitter pod, blinking LEDs, and hinged left/right radar receiver wings
 * that fold open smoothly when scanning.
 */
public class PulseSensorModel extends Model {
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "pulse_sensor_3d"), "main");

    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/pulse_sensor_3d.png");

    private final ModelPart root;
    private final ModelPart leftWing;
    private final ModelPart rightWing;
    private final ModelPart ledGreen;
    private final ModelPart ledAlert;

    public PulseSensorModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.root = root;
        this.leftWing = root.getChild("left_wing");
        this.rightWing = root.getChild("right_wing");
        ModelPart frame = root.getChild("frame");
        this.ledGreen = frame.getChild("led_green");
        this.ledAlert = frame.getChild("led_alert");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition part = mesh.getRoot();

        // True hollow rectangular frame (top, bottom, left, right rails) + top sensor pod + ergonomic bottom grip
        PartDefinition frame = part.addOrReplaceChild("frame",
                CubeListBuilder.create()
                        // Top rail
                        .texOffs(0, 0).addBox(-6.0F, -4.8F, -1.0F, 12.0F, 2.0F, 2.0F, CubeDeformation.NONE)
                        // Bottom rail
                        .texOffs(0, 0).addBox(-6.0F, 2.8F, -1.0F, 12.0F, 2.0F, 2.0F, CubeDeformation.NONE)
                        // Left pillar
                        .texOffs(0, 5).addBox(-6.0F, -3.5F, -1.0F, 2.0F, 7.0F, 2.0F, CubeDeformation.NONE)
                        // Right pillar
                        .texOffs(0, 5).addBox(4.0F, -3.5F, -1.0F, 2.0F, 7.0F, 2.0F, CubeDeformation.NONE)
                        // Top cardiac sensor emitter module
                        .texOffs(32, 0).addBox(-3.0F, -6.2F, -1.0F, 6.0F, 2.0F, 2.0F, CubeDeformation.NONE)
                        // Bottom grip handle + amber trim strip
                        .texOffs(20, 5).addBox(-1.5F, 4.6F, -0.9F, 3.0F, 4.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(44, 6).addBox(-2.0F, 3.4F, 0.35F, 4.0F, 1.0F, 1.0F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        frame.addOrReplaceChild("led_green",
                CubeListBuilder.create()
                        .texOffs(32, 6).addBox(3.4F, -4.3F, 0.35F, 2.0F, 1.0F, 1.0F, CubeDeformation.NONE),
                PartPose.ZERO
        );
        frame.addOrReplaceChild("led_alert",
                CubeListBuilder.create()
                        .texOffs(38, 6).addBox(3.4F, -4.3F, 0.35F, 2.0F, 1.0F, 1.0F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        // Folding radar receiver ears on left & right edges
        part.addOrReplaceChild("left_wing",
                CubeListBuilder.create()
                        .texOffs(10, 5).addBox(-2.6F, -3.5F, -0.5F, 3.0F, 7.0F, 1.0F, CubeDeformation.NONE),
                PartPose.offset(-5.8F, 0.0F, 0.0F)
        );
        part.addOrReplaceChild("right_wing",
                CubeListBuilder.create()
                        .texOffs(10, 5).addBox(-0.4F, -3.5F, -0.5F, 3.0F, 7.0F, 1.0F, CubeDeformation.NONE),
                PartPose.offset(5.8F, 0.0F, 0.0F)
        );

        return LayerDefinition.create(mesh, 64, 32);
    }

    /**
     * @param openFraction 0.0 = folded neatly along sides, 1.0 = radar ears unfolded wide for scanning
     * @param alertLed     true = red alert LED (signal detected or jammed), false = green ready LED
     */
    public void setupPose(float openFraction, boolean alertLed) {
        float foldAngle = (1.0F - openFraction) * 1.35F;
        this.leftWing.yRot = -foldAngle;
        this.rightWing.yRot = foldAngle;
        this.ledGreen.visible = !alertLed;
        this.ledAlert.visible = alertLed;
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
