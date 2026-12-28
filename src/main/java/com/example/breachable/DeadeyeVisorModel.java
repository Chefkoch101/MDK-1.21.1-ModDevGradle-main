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
 * Sleek 3D Tactical Deadeye Ballistic Targeting Visor mounted on PlayerModel.head:
 * Matte-obsidian headset band + right-eye holographic crimson ballistic rangefinder lens + laser diode pod!
 */
public class DeadeyeVisorModel extends Model {
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "deadeye_visor_3d"), "main");
    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/deadeye_visor_3d.png");

    private final ModelPart frame;
    private final ModelPart crimsonLens;

    public DeadeyeVisorModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.frame = root.getChild("frame");
        this.crimsonLens = root.getChild("crimson_lens");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();

        // PlayerModel.head coords: X=[-4..4], Y=[-8..0], Z=[-4..4], front = -Z
        root.addOrReplaceChild("frame",
                CubeListBuilder.create()
                        // Tactical matte-graphite brow band wrapping around head
                        .texOffs(0, 0).addBox(-4.45F, -6.45F, -4.35F, 8.9F, 1.45F, 8.8F, CubeDeformation.NONE)
                        // Top stabilizing head strap
                        .texOffs(0, 12).addBox(-1.2F, -8.55F, -4.15F, 2.4F, 2.3F, 8.3F, CubeDeformation.NONE)
                        // Right-temple laser rangefinder housing & earpiece pod
                        .texOffs(26, 0).addBox(-5.15F, -6.15F, -4.65F, 1.4F, 3.0F, 4.9F, CubeDeformation.NONE)
                        // Left counter-balance comms earpiece
                        .texOffs(26, 10).addBox(3.85F, -5.85F, -1.85F, 1.15F, 2.5F, 3.6F, CubeDeformation.NONE)
                        // Slim upper visor hood over right eye
                        .texOffs(0, 22).addBox(-4.35F, -6.25F, -5.05F, 4.4F, 0.75F, 1.15F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        // Glowing crimson targeting monocular & micro-laser diode (FULL_BRIGHT)
        root.addOrReplaceChild("crimson_lens",
                CubeListBuilder.create()
                        // Right-eye translucent-look crimson HUD visor glass
                        .texOffs(36, 16).addBox(-4.05F, -5.55F, -4.95F, 3.75F, 1.95F, 0.45F, CubeDeformation.NONE)
                        // Micro targeting laser emitter diode on right temple
                        .texOffs(36, 22).addBox(-5.05F, -5.05F, -5.15F, 0.85F, 0.85F, 0.65F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        return LayerDefinition.create(mesh, 64, 32);
    }

    public void renderFrame(PoseStack ps, VertexConsumer vc, int light, int overlay) {
        this.frame.render(ps, vc, light, overlay);
    }

    public void renderLens(PoseStack ps, VertexConsumer vc, int light, int overlay) {
        this.crimsonLens.render(ps, vc, light, overlay);
    }

    @Override
    public void renderToBuffer(PoseStack ps, VertexConsumer vc, int light, int overlay, int color) {
        this.frame.render(ps, vc, light, overlay, color);
        this.crimsonLens.render(ps, vc, light, overlay, color);
    }
}
