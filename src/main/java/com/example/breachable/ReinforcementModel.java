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
 * Custom 3D R6-style Steel Wall Reinforcement panel with corrugated steel ribs, side clamps,
 * and a hinged horizontal RED locking crossbar that slams into place during the lock-in phase.
 */
public class ReinforcementModel extends Model {
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "reinforcement_3d"), "main");

    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/reinforcement_3d.png");

    private final ModelPart root;
    private final ModelPart lockBar;

    public ReinforcementModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.root = root;
        this.lockBar = root.getChild("lock_bar");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition part = mesh.getRoot();

        // Corrugated steel reinforcement panel + heavy side frame rails + central lock actuator
        part.addOrReplaceChild("panel",
                CubeListBuilder.create()
                        .texOffs(0, 0).addBox(-7.0F, -6.0F, -1.0F, 14.0F, 12.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(34, 0).addBox(-7.8F, -6.0F, -1.2F, 2.0F, 12.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(34, 0).addBox(5.8F, -6.0F, -1.2F, 2.0F, 12.0F, 2.0F, CubeDeformation.NONE)
                        .texOffs(34, 16).addBox(-2.0F, -1.0F, 0.5F, 4.0F, 2.0F, 2.0F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        // Hinged horizontal RED locking lever/crossbar (sticks out slightly until slammed flat!)
        part.addOrReplaceChild("lock_bar",
                CubeListBuilder.create()
                        .texOffs(0, 16).addBox(-6.0F, -1.0F, 0.0F, 12.0F, 2.0F, 2.0F, CubeDeformation.NONE),
                PartPose.offset(0.0F, 0.0F, 0.9F)
        );

        return LayerDefinition.create(mesh, 64, 32);
    }

    /**
     * @param lockFraction 0.0 = red crossbar angled out ready to grip; 1.0 = slammed flat & locked!
     */
    public void setupPose(float lockFraction) {
        this.lockBar.xRot = (1.0F - lockFraction) * -0.78F;
        this.lockBar.z = 0.9F + (1.0F - lockFraction) * 1.1F;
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
