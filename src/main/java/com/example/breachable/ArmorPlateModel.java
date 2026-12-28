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
 * 3D Tactical Ceramic Plate Carrier Vest rendered directly onto PlayerModel.body
 * via ArmorPlatePlayerLayer without overwriting any equipped Kit chestplate armor!
 * Disappears automatically the moment the ceramic plate shatters.
 */
public class ArmorPlateModel extends Model {
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "armor_plate_3d"), "main");
    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/armor_plate_3d.png");

    private final ModelPart carrierVest;
    private final ModelPart plateBadge;

    public ArmorPlateModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.carrierVest = root.getChild("carrier_vest");
        this.plateBadge = root.getChild("plate_badge");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();

        // PlayerModel.body coords: X=[-4..4], Y=[0..12], Z=[-2..2], front = -Z, back = +Z
        // Outer deformation leaves clean clearance over standard player skin AND armored chestplates!
        root.addOrReplaceChild("carrier_vest",
                CubeListBuilder.create()
                        // Front heavy Kevlar carrier torso shell
                        .texOffs(0, 0).addBox(-4.45F, 1.35F, -3.15F, 8.9F, 8.8F, 1.15F, CubeDeformation.NONE)
                        // Sculpted SAPI ceramic trauma plate insert on front chest (beveled center)
                        .texOffs(24, 0).addBox(-3.55F, 2.0F, -3.55F, 7.1F, 7.4F, 0.55F, CubeDeformation.NONE)
                        // MOLLE tactical webbing pouches across lower front abdomen
                        .texOffs(0, 14).addBox(-3.9F, 6.9F, -3.85F, 2.3F, 2.5F, 0.65F, CubeDeformation.NONE)
                        .texOffs(0, 14).addBox(-1.15F, 6.9F, -3.85F, 2.3F, 2.5F, 0.65F, CubeDeformation.NONE)
                        .texOffs(0, 14).addBox(1.6F, 6.9F, -3.85F, 2.3F, 2.5F, 0.65F, CubeDeformation.NONE)
                        // Rear Kevlar carrier & back ceramic plate
                        .texOffs(0, 0).addBox(-4.45F, 1.35F, 2.0F, 8.9F, 8.8F, 1.15F, CubeDeformation.NONE)
                        .texOffs(24, 0).addBox(-3.55F, 2.0F, 3.0F, 7.1F, 7.4F, 0.55F, CubeDeformation.NONE)
                        // Rear drag-handle & trauma pack
                        .texOffs(24, 14).addBox(-2.2F, 1.65F, 3.35F, 4.4F, 1.1F, 0.55F, CubeDeformation.NONE)
                        // Padded tactical shoulder straps (left & right)
                        .texOffs(24, 14).addBox(-4.15F, -0.35F, -2.95F, 2.25F, 2.0F, 5.9F, CubeDeformation.NONE)
                        .texOffs(24, 14).addBox(1.9F, -0.35F, -2.95F, 2.25F, 2.0F, 5.9F, CubeDeformation.NONE)
                        // Side cummerbund ballistic straps wrapping flanks
                        .texOffs(0, 14).addBox(-4.75F, 5.6F, -2.45F, 0.65F, 3.8F, 4.9F, CubeDeformation.NONE)
                        .texOffs(0, 14).addBox(4.1F, 5.6F, -2.45F, 0.65F, 3.8F, 4.9F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        // Emissive cyan-steel ballistic status patch on upper chest & back
        root.addOrReplaceChild("plate_badge",
                CubeListBuilder.create()
                        .texOffs(0, 26).addBox(-1.6F, 2.65F, -3.72F, 3.2F, 1.15F, 0.25F, CubeDeformation.NONE)
                        .texOffs(0, 26).addBox(-1.6F, 3.05F, 3.45F, 3.2F, 1.15F, 0.25F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        return LayerDefinition.create(mesh, 64, 32);
    }

    public void renderCarrier(PoseStack ps, VertexConsumer vc, int light, int overlay) {
        this.carrierVest.render(ps, vc, light, overlay);
    }

    public void renderBadge(PoseStack ps, VertexConsumer vc, int light, int overlay) {
        this.plateBadge.render(ps, vc, light, overlay);
    }

    @Override
    public void renderToBuffer(PoseStack ps, VertexConsumer vc, int light, int overlay, int color) {
        this.carrierVest.render(ps, vc, light, overlay, color);
        this.plateBadge.render(ps, vc, light, overlay, color);
    }
}
