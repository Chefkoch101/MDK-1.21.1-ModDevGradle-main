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

/** 3D Carved Stag-Skull & Antler Wendigo Totem with glowing crimson blood-vein eyes & core (Wave 29). */
public final class WendigoTotemModel extends Model {
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "wendigo_totem_3d"), "main");
    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/wendigo_totem_3d.png");

    private final ModelPart body;
    private final ModelPart glowRunes;

    public WendigoTotemModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.body = root.getChild("body");
        this.glowRunes = root.getChild("glow_runes");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();

        PartDefinition body = root.addOrReplaceChild("body",
                CubeListBuilder.create()
                        // Leather-wrapped bone handle
                        .texOffs(0, 18).addBox(-1.1F, 0.0F, -1.1F, 2.2F, 6.2F, 2.2F, CubeDeformation.NONE)
                        // Stag skull cranium
                        .texOffs(0, 0).addBox(-2.6F, 6.2F, -2.0F, 5.2F, 4.6F, 4.0F, CubeDeformation.NONE)
                        // Tapered stag snout
                        .texOffs(0, 10).addBox(-1.6F, 5.4F, -4.4F, 3.2F, 2.8F, 2.8F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        // Sweeping dark-charcoal branching stag antlers
        body.addOrReplaceChild("antler_l1",
                CubeListBuilder.create().texOffs(32, 0).addBox(-0.6F, 0.0F, -0.6F, 1.2F, 6.8F, 1.2F, CubeDeformation.NONE),
                PartPose.offsetAndRotation(-2.2F, 10.2F, 0.0F, -0.18F, 0.0F, -0.52F));
        body.addOrReplaceChild("antler_l2",
                CubeListBuilder.create().texOffs(32, 0).addBox(-0.45F, 0.0F, -0.45F, 0.9F, 4.0F, 0.9F, CubeDeformation.NONE),
                PartPose.offsetAndRotation(-4.2F, 13.6F, -0.3F, 0.25F, 0.0F, -0.15F));
        body.addOrReplaceChild("antler_r1",
                CubeListBuilder.create().texOffs(32, 0).addBox(-0.6F, 0.0F, -0.6F, 1.2F, 6.8F, 1.2F, CubeDeformation.NONE),
                PartPose.offsetAndRotation(2.2F, 10.2F, 0.0F, -0.18F, 0.0F, 0.52F));
        body.addOrReplaceChild("antler_r2",
                CubeListBuilder.create().texOffs(32, 0).addBox(-0.45F, 0.0F, -0.45F, 0.9F, 4.0F, 0.9F, CubeDeformation.NONE),
                PartPose.offsetAndRotation(4.2F, 13.6F, -0.3F, 0.25F, 0.0F, 0.15F));

        // Glowing arterial crimson eye sockets & forehead blood-rune
        root.addOrReplaceChild("glow_runes",
                CubeListBuilder.create()
                        .texOffs(48, 0).addBox(-2.0F, 7.6F, -2.18F, 1.25F, 1.25F, 0.5F, CubeDeformation.NONE)
                        .texOffs(48, 0).addBox(0.75F, 7.6F, -2.18F, 1.25F, 1.25F, 0.5F, CubeDeformation.NONE)
                        .texOffs(48, 0).addBox(-0.45F, 8.9F, -2.12F, 0.90F, 1.85F, 0.4F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        return LayerDefinition.create(mesh, 64, 32);
    }

    public void renderBody(PoseStack ps, VertexConsumer vc, int light, int overlay) {
        this.body.render(ps, vc, light, overlay);
    }

    public void renderGlow(PoseStack ps, VertexConsumer vc, int light, int overlay) {
        this.glowRunes.render(ps, vc, light, overlay);
    }

    @Override
    public void renderToBuffer(PoseStack ps, VertexConsumer vc, int light, int overlay, int color) {
        this.body.render(ps, vc, light, overlay, color);
        this.glowRunes.render(ps, vc, light, overlay, color);
    }
}
