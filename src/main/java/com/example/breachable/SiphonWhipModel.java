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

/**
 * Long 7-Segment Articulated Life Siphon Bullwhip (Wave 28b Upgrade):
 * - Ergonomic obsidian-leather grip, crimson-steel knuckle guard & glowing blood-crystal core
 * - 7 chained tapered lash segments (~44.5 model units / ~2.8 blocks long when unfurled!)
 * - Realistic traveling S-wave whip-crack physics from base to glowing crimson cracker tip!
 */
public final class SiphonWhipModel extends Model {
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "siphon_whip_3d"), "main");
    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/siphon_whip_3d.png");

    private final ModelPart grip;
    private final ModelPart glowCore;
    private final ModelPart[] lashSegs; // 0..6 chained segments

    public SiphonWhipModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.grip = root.getChild("grip");
        this.glowCore = root.getChild("glow_core");
        this.lashSegs = new ModelPart[7];
        ModelPart cur = root.getChild("lash_0");
        this.lashSegs[0] = cur;
        for (int i = 1; i < 7; i++) {
            cur = cur.getChild("lash_" + i);
            this.lashSegs[i] = cur;
        }
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();

        // Longer, sleeker bullwhip handle + spiked knuckle guard + twin crimson-steel emitter fangs
        root.addOrReplaceChild("grip",
                CubeListBuilder.create()
                        // Weighted gunmetal pommel cap
                        .texOffs(0, 14).addBox(-1.45F, -2.0F, -1.45F, 2.9F, 2.0F, 2.9F, CubeDeformation.NONE)
                        // Ribbed leather bullwhip grip
                        .texOffs(0, 0).addBox(-1.15F, 0.0F, -1.15F, 2.3F, 9.2F, 2.3F, CubeDeformation.NONE)
                        // Armored handguard & collar
                        .texOffs(12, 0).addBox(-1.90F, 8.9F, -1.90F, 3.8F, 2.1F, 3.8F, CubeDeformation.NONE)
                        // Twin curved crimson-steel siphon prongs
                        .texOffs(12, 10).addBox(-2.20F, 10.6F, -0.80F, 0.95F, 4.2F, 1.6F, CubeDeformation.NONE)
                        .texOffs(12, 10).addBox(1.25F, 10.6F, -0.80F, 0.95F, 4.2F, 1.6F, CubeDeformation.NONE)
                        // Tapered bullwhip keeper nozzle
                        .texOffs(0, 14).addBox(-1.25F, 13.8F, -1.25F, 2.5F, 1.6F, 2.5F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        // Glowing arterial blood-siphon crystal chamber (rendered FULL_BRIGHT)
        root.addOrReplaceChild("glow_core",
                CubeListBuilder.create()
                        .texOffs(32, 0).addBox(-1.05F, 10.8F, -1.05F, 2.1F, 3.3F, 2.1F, CubeDeformation.NONE)
                        .texOffs(32, 8).addBox(-0.72F, 15.1F, -0.72F, 1.44F, 1.0F, 1.44F, CubeDeformation.NONE),
                PartPose.ZERO
        );

        // 7-segment chained tapered bullwhip lash (44.5 units total = ~2.8 blocks long!)
        float[] lengths = { 6.6F, 6.6F, 6.6F, 6.5F, 6.4F, 6.2F, 5.6F };
        float[] widths  = { 1.32F, 1.16F, 1.00F, 0.86F, 0.72F, 0.58F, 0.44F };
        int[] texU      = { 32, 40, 32, 40, 32, 40, 32 };
        int[] texV      = { 14, 14, 14, 14, 14, 14, 0 }; // tip glows crimson!

        PartDefinition parent = root;
        for (int i = 0; i < 7; i++) {
            float w = widths[i];
            float h = lengths[i];
            float yOff = (i == 0) ? 15.4F : (lengths[i - 1] - 0.25F);
            parent = parent.addOrReplaceChild("lash_" + i,
                    CubeListBuilder.create()
                            .texOffs(texU[i], texV[i]).addBox(-w * 0.5F, 0.0F, -w * 0.5F, w, h, w, CubeDeformation.NONE),
                    PartPose.offset(0.0F, yOff, 0.0F)
            );
        }

        return LayerDefinition.create(mesh, 64, 32);
    }

    /** Compact coiled spiral pose for GUI inventory icon so the long whip fits cleanly in the slot. */
    public void poseGuiCoil() {
        float[] rx = { 0.35F, 0.55F, 0.68F, 0.76F, 0.78F, 0.72F, 0.60F };
        float[] rz = { -0.45F, -0.62F, -0.68F, -0.65F, -0.58F, -0.48F, -0.35F };
        for (int i = 0; i < 7; i++) {
            this.lashSegs[i].xRot = rx[i];
            this.lashSegs[i].yRot = 0.0F;
            this.lashSegs[i].zRot = rz[i];
        }
    }

    /**
     * Authentic bullwhip kinematics:
     * - Idle: graceful hanging leather coil with soft organic sway.
     * - Whip-Crack (crackProgress 0..1):
     *     0.00..0.24: Backswing C-curve (tip trails behind handle as arm cocks back).
     *     0.24..0.66: Traveling flexion loop races from segment 0 -> 6, snapping ramrod-straight at the crack peak!
     *     0.66..1.00: Elastic overshoot & smooth settling back into coil or taut tether.
     * - Tethered: straightens tautly forward toward the locked victim with high-tension tremor!
     */
    public void poseWhip(float crackProgress, boolean tethered, float time) {
        if (crackProgress >= 0.0F && crackProgress <= 1.0F) {
            if (crackProgress < 0.24F) {
                // Phase 1: Wind-up backswing — whip trails backward in a wide C-arc
                float k = crackProgress / 0.24F;
                float ease = k * k * (3.0F - 2.0F * k);
                for (int i = 0; i < 7; i++) {
                    float f = i / 6.0F;
                    this.lashSegs[i].xRot = Mth.lerp(ease, 0.28F + f * 0.22F, -0.30F - f * 0.20F);
                    this.lashSegs[i].zRot = Mth.lerp(ease, -0.10F, 0.22F + f * 0.14F);
                    this.lashSegs[i].yRot = 0.0F;
                }
            } else if (crackProgress < 0.68F) {
                // Phase 2: Forward lash — traveling S-wave loop propagates base (0) -> tip (6)!
                float u = (crackProgress - 0.24F) / 0.44F; // 0..1 wave travel
                float waveCenter = u * 7.8F; // sweeps past segment 6 at u ~ 0.85 -> CRACK!
                for (int i = 0; i < 7; i++) {
                    float dist = i - waveCenter;
                    // Sharp Gaussian-like traveling bend pulse: bends behind/at wave, snaps dead-straight after!
                    float pulse = (float) Math.exp(-(dist * dist) * 0.65F);
                    float bendSign = dist > 0.0F ? -1.0F : 1.0F;
                    float forwardStraighten = Mth.clamp((waveCenter - i) * 0.7F, 0.0F, 1.0F);
                    float xAng = pulse * bendSign * 0.95F + (1.0F - forwardStraighten) * -0.22F;
                    float zAng = pulse * (i % 2 == 0 ? 0.22F : -0.18F);
                    this.lashSegs[i].xRot = xAng;
                    this.lashSegs[i].zRot = zAng;
                    this.lashSegs[i].yRot = 0.0F;
                }
            } else {
                // Phase 3: Elastic recoil & follow-through -> settles into tether or idle coil
                float k = (crackProgress - 0.68F) / 0.32F;
                float ease = k * k * (3.0F - 2.0F * k);
                float snapVib = Mth.sin(k * Mth.PI * 3.0F) * (1.0F - k);
                for (int i = 0; i < 7; i++) {
                    float f = i / 6.0F;
                    float targetX = tethered ? 0.02F : (0.30F + f * 0.18F);
                    float targetZ = tethered ? 0.0F : (-0.12F - f * 0.08F);
                    this.lashSegs[i].xRot = Mth.lerp(ease, snapVib * (0.32F + f * 0.35F), targetX);
                    this.lashSegs[i].zRot = Mth.lerp(ease, snapVib * 0.14F, targetZ);
                    this.lashSegs[i].yRot = 0.0F;
                }
            }
            return;
        }

        if (tethered) {
            // Taut high-tension line pointing forward into the blood-red tether!
            for (int i = 0; i < 7; i++) {
                float f = i / 6.0F;
                this.lashSegs[i].xRot = Mth.sin(time * 4.2F - i * 0.7F) * (0.04F + f * 0.03F);
                this.lashSegs[i].zRot = Mth.cos(time * 3.6F - i * 0.6F) * 0.03F;
                this.lashSegs[i].yRot = 0.0F;
            }
            return;
        }

        // Idle ready coil: flexible leather bullwhip curving gracefully forward/down with subtle sway
        float sway = Mth.sin(time * 0.65F);
        float sway2 = Mth.cos(time * 0.50F);
        for (int i = 0; i < 7; i++) {
            float f = i / 6.0F;
            this.lashSegs[i].xRot = 0.36F + f * 0.22F + sway * (0.04F + f * 0.04F);
            this.lashSegs[i].zRot = -0.14F - f * 0.10F + sway2 * (0.03F + f * 0.03F);
            this.lashSegs[i].yRot = 0.0F;
        }
    }

    public void renderBody(PoseStack ps, VertexConsumer vc, int light, int overlay, boolean includeLash) {
        this.grip.render(ps, vc, light, overlay);
        if (includeLash) {
            this.lashSegs[0].render(ps, vc, light, overlay);
        }
    }

    public void renderGlow(PoseStack ps, VertexConsumer vc, int light, int overlay) {
        this.glowCore.render(ps, vc, light, overlay);
    }

    @Override
    public void renderToBuffer(PoseStack ps, VertexConsumer vc, int light, int overlay, int color) {
        this.grip.render(ps, vc, light, overlay, color);
        this.glowCore.render(ps, vc, light, overlay, color);
        this.lashSegs[0].render(ps, vc, light, overlay, color);
    }
}
