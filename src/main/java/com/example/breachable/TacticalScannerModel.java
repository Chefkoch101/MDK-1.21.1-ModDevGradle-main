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
 * Custom 3D widescreen emerald-green Tactical Target Scanner tablet with a hollow center lens window,
 * top optical rangefinder camera pod, rubberized side grips, and status LEDs.
 */
public class TacticalScannerModel extends Model {
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "tactical_scanner_3d"), "main");

    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/tactical_scanner_3d.png");

    private final ModelPart root;
    private final ModelPart ledOk;
    private final ModelPart ledAlert;

    public TacticalScannerModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.root = root;
        ModelPart frame = root.getChild("frame");
        this.ledOk = frame.getChild("led_ok");
        this.ledAlert = frame.getChild("led_alert");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition part = mesh.getRoot();

        PartDefinition frame = part.addOrReplaceChild("frame",
                CubeListBuilder.create()
                        // Top horizontal rail
                        .texOffs(0, 0).addBox(-7.0F, -4.6F, -1.0F, 14.0F, 2.0F, 2.0F, CubeDeformation.NONE)
                        // Bottom horizontal rail
                        .texOffs(0, 0).addBox(-7.0F, 2.6F, -1.0F, 14.0F, 2.0F, 2.0F, CubeDeformation.NONE)
                        // Left frame pillar + rubberized grip
                        .texOffs(0, 5).addBox(-7.0F, -3.5F, -1.0F, 2.0F, 7.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(34, 0).addBox(-7.8F, -3.0F, -1.1F, 2.0F, 6.0F, 2.0F, CubeDeformation.NONE)
                        // Right frame pillar + rubberized grip
                        .texOffs(0, 5).addBox(5.0F, -3.5F, -1.0F, 2.0F, 7.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(34, 0).addBox(5.8F, -3.0F, -1.1F, 2.0F, 6.0F, 2.0F, CubeDeformation.NONE)
                        // Top optical rangefinder camera pod
                        .texOffs(10, 5).addBox(-3.0F, -6.4F, -1.4F, 6.0F, 2.0F, 3.0F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        frame.addOrReplaceChild("led_ok",
                CubeListBuilder.create()
                        .texOffs(34, 10).addBox(4.0F, -4.1F, 0.35F, 2.0F, 1.0F, 1.0F, CubeDeformation.NONE),
                PartPose.ZERO
        );
        frame.addOrReplaceChild("led_alert",
                CubeListBuilder.create()
                        .texOffs(40, 10).addBox(4.0F, -4.1F, 0.35F, 2.0F, 1.0F, 1.0F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        return LayerDefinition.create(mesh, 64, 32);
    }

    public void setupPose(boolean alertLed) {
        this.ledOk.visible = !alertLed;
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
