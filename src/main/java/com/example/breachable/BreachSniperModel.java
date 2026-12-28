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
 * High-detail 3x-precision (256x256 atlas) Blacksteel-style M99-HE Anti-Materiel Breaching Sniper.
 * Features:
 * - Chamfered silver-white polymer/titanium shroud with diagonal vents & stencil markings
 * - Full-length dark notched Picatinny top rail (12 raised 3D teeth)
 * - Massive boxy slotted anti-materiel muzzle brake with 3D recessed vertical vents
 * - Signature tall open-frame rear ladder sight (with side clamps, adjustment knobs & FULL_BRIGHT cyan U-notch)
 *   aligned with the slim tall front sight post (FULL_BRIGHT cyan dot)
 * - Articulated bolt handle & carrier, physically ejecting brass spent casing,
 *   3D crimson-and-brass Explosive Breach Shell chambering, and muzzle/side-brake flash!
 */
public final class BreachSniperModel extends Model {
    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/breach_sniper_3d.png");
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "breach_sniper_3d"), "main");

    private final ModelPart bodyGroup;
    private final ModelPart boltGroup;
    private final ModelPart shellRound;
    private final ModelPart spentCasing;
    private final ModelPart emissiveSights;
    private final ModelPart muzzleFlash;

    public BreachSniperModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.bodyGroup = root.getChild("body_group");
        this.boltGroup = root.getChild("bolt_group");
        this.shellRound = root.getChild("shell_round");
        this.spentCasing = root.getChild("spent_casing");
        this.emissiveSights = root.getChild("emissive_sights");
        this.muzzleFlash = root.getChild("muzzle_flash");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();

        // 1. Main body group (all non-emissive solid rifle geometry)
        PartDefinition body = root.addOrReplaceChild("body_group", CubeListBuilder.create(), PartPose.ZERO);

        // Main sleek white-silver receiver + handguard (z = -52 .. +14, w=9, h=9, d=66)
        body.addOrReplaceChild("main_chassis",
                CubeListBuilder.create()
                        .texOffs(0, 0).addBox(-4.5F, -4.5F, -52.0F, 9.0F, 9.0F, 66.0F, CubeDeformation.NONE)
                        // Flat silver top deck flush under the picatinny rail
                        .texOffs(0, 0).addBox(-2.8F, -6.9F, -51.5F, 5.6F, 2.5F, 64.0F, CubeDeformation.NONE)
                        // Dark chamber floor recess behind rear sight (open breech interior)
                        .texOffs(112, 200).addBox(-3.6F, -6.2F, 5.8F, 4.4F, 2.0F, 8.2F, CubeDeformation.NONE),
                PartPose.ZERO);

        // Flush upper-left (+X) and upper-right (-X) 39-deg chamfer bevel shrouds with diagonal vents
        body.addOrReplaceChild("chamfer_left",
                CubeListBuilder.create()
                        .texOffs(0, 82).addBox(-1.1F, -1.5F, -51.5F, 2.2F, 3.0F, 63.0F, CubeDeformation.NONE),
                PartPose.offsetAndRotation(3.45F, -5.25F, 0.0F, 0.0F, 0.0F, -0.68F));

        body.addOrReplaceChild("chamfer_right",
                CubeListBuilder.create()
                        .texOffs(0, 82).addBox(-1.1F, -1.5F, -51.5F, 2.2F, 3.0F, 63.0F, CubeDeformation.NONE),
                PartPose.offsetAndRotation(-3.45F, -5.25F, 0.0F, 0.0F, 0.0F, 0.68F));

        // Buttstock, cheek riser, buttpad, lower shroud, breech block & folded bipod
        body.addOrReplaceChild("stock_and_lower",
                CubeListBuilder.create()
                        // Silver-white polymer buttstock
                        .texOffs(156, 0).addBox(-4.0F, -4.2F, 14.0F, 8.0F, 8.6F, 23.0F, CubeDeformation.NONE)
                        // Matte charcoal cheek rest & rubber buttpad
                        .texOffs(156, 34).addBox(-3.1F, -6.2F, 17.5F, 6.2F, 2.2F, 15.0F, CubeDeformation.NONE)
                        .texOffs(156, 34).addBox(-4.2F, -4.5F, 36.5F, 8.4F, 12.2F, 3.2F, CubeDeformation.NONE)
                        // Lower forend tactical rail & heavy breech block & trigger guard
                        .texOffs(156, 34).addBox(-3.6F, 4.3F, -47.0F, 7.2F, 2.0F, 39.0F, CubeDeformation.NONE)
                        .texOffs(156, 34).addBox(-3.3F, 4.3F, -18.5F, 6.6F, 4.4F, 13.5F, CubeDeformation.NONE)
                        .texOffs(156, 34).addBox(-1.5F, 4.5F, -4.8F, 3.0F, 3.2F, 8.2F, CubeDeformation.NONE)
                        // Folded bipod legs neatly tucked underneath
                        .texOffs(136, 82).addBox(3.2F, 5.0F, -45.0F, 1.3F, 1.3F, 18.0F, CubeDeformation.NONE)
                        .texOffs(136, 82).addBox(-4.5F, 5.0F, -45.0F, 1.3F, 1.3F, 18.0F, CubeDeformation.NONE),
                PartPose.ZERO);

        // Angled ergonomic pistol grip
        body.addOrReplaceChild("pistol_grip",
                CubeListBuilder.create()
                        .texOffs(156, 34).addBox(-2.4F, 0.0F, -2.8F, 4.8F, 11.4F, 5.6F, CubeDeformation.NONE),
                PartPose.offsetAndRotation(0.0F, 4.2F, 6.4F, -0.26F, 0.0F, 0.0F));

        // Full-length notched dark Picatinny top rail with 12 crisp 3D rail lugs!
        CubeListBuilder railBuilder = CubeListBuilder.create()
                .texOffs(222, 0).addBox(-2.3F, -8.1F, -51.5F, 4.6F, 1.3F, 62.0F, CubeDeformation.NONE);
        for (int i = 0; i < 12; i++) {
            float tz = -49.8F + i * 4.7F;
            railBuilder.texOffs(0, 152).addBox(-2.7F, -9.0F, tz, 5.4F, 0.95F, 2.6F, CubeDeformation.NONE);
        }
        body.addOrReplaceChild("top_picatinny_rail", railBuilder, PartPose.ZERO);

        // Heavy fluted anti-materiel barrel + massive boxy slotted tank muzzle brake
        CubeListBuilder barrelBuilder = CubeListBuilder.create()
                .texOffs(136, 82).addBox(-2.2F, -3.0F, -74.0F, 4.4F, 4.4F, 24.0F, CubeDeformation.NONE)
                .texOffs(0, 152).addBox(-2.9F, -3.7F, -56.0F, 5.8F, 5.8F, 5.0F, CubeDeformation.NONE)
                // Massive boxy slotted muzzle brake (w=13, h=9, d=14)
                .texOffs(194, 34).addBox(-6.5F, -5.2F, -88.0F, 13.0F, 9.0F, 14.0F, CubeDeformation.NONE);
        // 3D recessed dark vertical vent slots on both sides of the muzzle brake
        for (int s = 0; s < 3; s++) {
            float sz = -85.6F + s * 3.8F;
            barrelBuilder.texOffs(112, 200).addBox(6.15F, -3.8F, sz, 0.55F, 6.2F, 2.1F, CubeDeformation.NONE);
            barrelBuilder.texOffs(112, 200).addBox(-6.70F, -3.8F, sz, 0.55F, 6.2F, 2.1F, CubeDeformation.NONE);
        }
        body.addOrReplaceChild("barrel_and_brake", barrelBuilder, PartPose.ZERO);

        // Signature TALL open-frame rear ladder sight + side clamps + big circular knobs + slim front post
        body.addOrReplaceChild("iron_sights_frame",
                CubeListBuilder.create()
                        // Rear sight side rail clamps
                        .texOffs(0, 152).addBox(2.4F, -12.0F, 0.0F, 2.0F, 5.0F, 5.6F, CubeDeformation.NONE)
                        .texOffs(0, 152).addBox(-4.4F, -12.0F, 0.0F, 2.0F, 5.0F, 5.6F, CubeDeformation.NONE)
                        // Prominent circular/octagonal side adjustment knobs
                        .texOffs(44, 152).addBox(4.2F, -11.4F, 1.0F, 1.8F, 3.6F, 3.6F, CubeDeformation.NONE)
                        .texOffs(44, 152).addBox(-6.0F, -11.4F, 1.0F, 1.8F, 3.6F, 3.6F, CubeDeformation.NONE)
                        // Rear sight base bridge
                        .texOffs(0, 152).addBox(-3.4F, -12.0F, 0.8F, 6.8F, 2.8F, 3.6F, CubeDeformation.NONE)
                        // Tall open rectangular sight pillars & top bar
                        .texOffs(0, 152).addBox(2.1F, -24.2F, 1.4F, 1.5F, 12.4F, 2.4F, CubeDeformation.NONE)
                        .texOffs(0, 152).addBox(-3.6F, -24.2F, 1.4F, 1.5F, 12.4F, 2.4F, CubeDeformation.NONE)
                        .texOffs(0, 152).addBox(-3.6F, -25.8F, 1.4F, 7.2F, 1.6F, 2.4F, CubeDeformation.NONE)
                        // Mid crossbar holding the glowing cyan U-notch
                        .texOffs(0, 152).addBox(-2.1F, -19.8F, 1.8F, 4.2F, 1.7F, 1.6F, CubeDeformation.NONE)
                        // Tall slim front sight post + protective side ears at muzzle end of rail
                        .texOffs(0, 152).addBox(-2.2F, -10.8F, -50.5F, 4.4F, 2.6F, 3.0F, CubeDeformation.NONE)
                        .texOffs(0, 152).addBox(-0.85F, -19.2F, -49.8F, 1.7F, 8.6F, 1.7F, CubeDeformation.NONE)
                        .texOffs(0, 152).addBox(0.75F, -20.5F, -49.8F, 0.65F, 2.5F, 1.5F, CubeDeformation.NONE)
                        .texOffs(0, 152).addBox(-1.40F, -20.5F, -49.8F, 0.65F, 2.5F, 1.5F, CubeDeformation.NONE),
                PartPose.ZERO);

        // 2. Articulated Bolt Carrier & Handle on right side (-X in model space, behind rear sight)
        root.addOrReplaceChild("bolt_group",
                CubeListBuilder.create()
                        .texOffs(68, 152).addBox(-2.0F, -1.3F, -4.0F, 3.0F, 2.6F, 12.5F, CubeDeformation.NONE)
                        .texOffs(68, 152).addBox(-6.6F, -0.5F, 3.8F, 4.8F, 1.4F, 1.4F, CubeDeformation.NONE)
                        .texOffs(0, 152).addBox(-8.5F, -1.1F, 3.2F, 2.3F, 2.6F, 2.6F, CubeDeformation.NONE),
                PartPose.offset(-1.8F, -4.3F, 6.2F));

        // 3. 3D Crimson-and-Brass Explosive Breach Shell (inserted during reload)
        root.addOrReplaceChild("shell_round",
                CubeListBuilder.create()
                        // Brass extractor rim + casing
                        .texOffs(124, 152).addBox(-1.5F, -1.5F, 5.2F, 3.0F, 3.0F, 0.9F, CubeDeformation.NONE)
                        .texOffs(124, 152).addBox(-1.3F, -1.3F, -0.8F, 2.6F, 2.6F, 6.0F, CubeDeformation.NONE)
                        // Crimson HE warhead with gold band
                        .texOffs(156, 152).addBox(-1.2F, -1.2F, -5.8F, 2.4F, 2.4F, 5.0F, CubeDeformation.NONE)
                        // Ballistic brass nose tip
                        .texOffs(124, 152).addBox(-0.75F, -0.75F, -7.4F, 1.5F, 1.5F, 1.6F, CubeDeformation.NONE),
                PartPose.offset(-1.8F, -5.0F, 9.0F));

        // 4. 3D Brass Spent Casing (pops & spins out to right when bolt pulls back!)
        root.addOrReplaceChild("spent_casing",
                CubeListBuilder.create()
                        .texOffs(124, 152).addBox(-1.45F, -1.45F, 2.6F, 2.9F, 2.9F, 0.85F, CubeDeformation.NONE)
                        .texOffs(124, 152).addBox(-1.25F, -1.25F, -3.2F, 2.5F, 2.5F, 5.8F, CubeDeformation.NONE),
                PartPose.offset(-2.0F, -5.2F, 9.5F));

        // 5. FULL_BRIGHT Emissive Cyan Sights (rear glowing U-notch + front glowing cyan dot)
        root.addOrReplaceChild("emissive_sights",
                CubeListBuilder.create()
                        // Rear glowing cyan U-notch (\___/) cleanly on back face (+Z) of crossbar
                        .texOffs(0, 200).addBox(-0.95F, -18.85F, 3.25F, 1.9F, 0.45F, 0.45F, CubeDeformation.NONE)
                        .texOffs(0, 200).addBox(0.72F, -20.15F, 3.25F, 0.45F, 1.65F, 0.45F, CubeDeformation.NONE)
                        .texOffs(0, 200).addBox(-1.17F, -20.15F, 3.25F, 0.45F, 1.65F, 0.45F, CubeDeformation.NONE)
                        // Front glowing cyan dot aligned at y = -19.5
                        .texOffs(0, 200).addBox(-0.55F, -20.05F, -49.95F, 1.1F, 1.1F, 2.05F, CubeDeformation.NONE),
                PartPose.ZERO);

        // 6. FULL_BRIGHT Muzzle Flash + Dual Side-Brake Vent Blasts
        root.addOrReplaceChild("muzzle_flash",
                CubeListBuilder.create()
                        // Forward flame spear + star
                        .texOffs(40, 200).addBox(-8.5F, -1.7F, -92.5F, 17.0F, 3.0F, 3.0F, CubeDeformation.NONE)
                        .texOffs(40, 200).addBox(-1.5F, -9.2F, -92.5F, 3.0F, 17.0F, 3.0F, CubeDeformation.NONE)
                        .texOffs(40, 200).addBox(-2.6F, -3.2F, -106.0F, 5.2F, 5.2F, 17.0F, CubeDeformation.NONE)
                        // Heavy horizontal side gas jets blasting out of the slotted muzzle brake!
                        .texOffs(40, 200).addBox(6.6F, -2.5F, -84.0F, 9.5F, 3.6F, 5.8F, CubeDeformation.NONE)
                        .texOffs(40, 200).addBox(-16.1F, -2.5F, -84.0F, 9.5F, 3.6F, 5.8F, CubeDeformation.NONE),
                PartPose.ZERO);

        return LayerDefinition.create(mesh, 256, 256);
    }

    /**
     * Drives realistic 6-stage bolt-action reload, spinning brass casing ejection,
     * crimson-and-brass Explosive Shell chambering, and muzzle/side-brake flash!
     */
    public void setupPose(boolean reloading, float p, boolean flashActive) {
        this.muzzleFlash.visible = flashActive;
        if (flashActive) {
            float flicker = 0.85F + 0.30F * Mth.sin(System.currentTimeMillis() * 0.08F);
            this.muzzleFlash.xScale = flicker;
            this.muzzleFlash.yScale = flicker;
            this.muzzleFlash.zScale = flicker;
        }

        if (!reloading) {
            this.boltGroup.z = 6.2F;
            this.boltGroup.zRot = 0.0F;
            this.shellRound.visible = false;
            this.spentCasing.visible = false;
            return;
        }

        // Phase 1 (0.00..0.14): Hand reaches bolt (bolt still closed)
        // Phase 2 (0.14..0.26): Unlock bolt handle upward (+1.10 rad around Z)
        // Phase 3 (0.26..0.42): Pull bolt carrier sharply back + eject spinning brass casing!
        // Phase 4 (0.42..0.56): Bolt stays open, hand fetches fresh crimson Explosive Shell
        // Phase 5 (0.56..0.76): Guide Explosive Shell smoothly into open chamber
        // Phase 6 (0.76..0.90): Slam bolt carrier forward & lock handle down
        // Phase 7 (0.90..1.00): Return to neutral ready
        if (p < 0.14F) {
            this.boltGroup.zRot = 0.0F;
            this.boltGroup.z = 6.2F;
            this.shellRound.visible = false;
            this.spentCasing.visible = false;
        } else if (p < 0.26F) {
            float a = smooth((p - 0.14F) / 0.12F);
            this.boltGroup.zRot = a * 1.12F;
            this.boltGroup.z = 6.2F;
            this.shellRound.visible = false;
            this.spentCasing.visible = false;
        } else if (p < 0.42F) {
            float a = smooth((p - 0.26F) / 0.16F);
            this.boltGroup.zRot = 1.12F;
            this.boltGroup.z = 6.2F + a * 9.8F;
            this.shellRound.visible = false;

            // Spent brass casing pops up-right with realistic parabolic arc & spin!
            if (a > 0.25F) {
                float e = (a - 0.25F) / 0.75F;
                this.spentCasing.visible = true;
                this.spentCasing.x = -2.2F - e * 14.0F;
                this.spentCasing.y = -5.4F - Mth.sin(e * Mth.PI) * 10.5F + e * e * 4.5F;
                this.spentCasing.z = 9.0F + e * 6.0F;
                this.spentCasing.xRot = e * 5.2F;
                this.spentCasing.yRot = e * 3.6F;
                this.spentCasing.zRot = e * 7.8F;
            } else {
                this.spentCasing.visible = false;
            }
        } else if (p < 0.56F) {
            float a = (p - 0.42F) / 0.14F;
            this.boltGroup.zRot = 1.12F;
            this.boltGroup.z = 16.0F;
            // Continue brass casing flying out of frame briefly
            if (a < 0.45F) {
                float e = 1.0F + a * 1.3F;
                this.spentCasing.visible = true;
                this.spentCasing.x = -2.2F - e * 14.0F;
                this.spentCasing.y = -5.4F + (e - 0.75F) * (e - 0.75F) * 14.0F;
                this.spentCasing.z = 9.0F + e * 6.0F;
                this.spentCasing.xRot = e * 5.2F;
                this.spentCasing.zRot = e * 7.8F;
            } else {
                this.spentCasing.visible = false;
            }

            // Fresh crimson Explosive Shell rising in from lower-right toward open breech!
            float s = smooth(a);
            this.shellRound.visible = a > 0.22F;
            this.shellRound.x = Mth.lerp(s, -13.5F, -4.6F);
            this.shellRound.y = Mth.lerp(s, 6.0F, -8.8F);
            this.shellRound.z = Mth.lerp(s, 15.0F, 10.2F);
            this.shellRound.xRot = Mth.lerp(s, 0.55F, 0.20F);
            this.shellRound.yRot = Mth.lerp(s, -0.45F, -0.18F);
            this.shellRound.zRot = Mth.lerp(s, 0.35F, 0.08F);
        } else if (p < 0.76F) {
            float a = (p - 0.56F) / 0.20F;
            this.boltGroup.zRot = 1.12F;
            this.boltGroup.z = 16.0F;
            this.spentCasing.visible = false;
            this.shellRound.visible = true;

            if (a < 0.45F) {
                // Drop straight down into breech channel
                float s = smooth(a / 0.45F);
                this.shellRound.x = Mth.lerp(s, -4.6F, -1.6F);
                this.shellRound.y = Mth.lerp(s, -8.8F, -4.9F);
                this.shellRound.z = Mth.lerp(s, 10.2F, 9.8F);
                this.shellRound.xRot = Mth.lerp(s, 0.20F, 0.0F);
                this.shellRound.yRot = Mth.lerp(s, -0.18F, 0.0F);
                this.shellRound.zRot = Mth.lerp(s, 0.08F, 0.0F);
            } else {
                // Thumb-push Explosive Shell smoothly forward into chamber!
                float s = smooth((a - 0.45F) / 0.55F);
                this.shellRound.x = -1.6F;
                this.shellRound.y = -4.9F;
                this.shellRound.z = Mth.lerp(s, 9.8F, 2.0F);
                this.shellRound.xRot = 0.0F;
                this.shellRound.yRot = 0.0F;
                this.shellRound.zRot = 0.0F;
            }
        } else if (p < 0.85F) {
            // Slam bolt carrier briskly forward
            float a = smooth((p - 0.76F) / 0.09F);
            this.boltGroup.zRot = 1.12F;
            this.boltGroup.z = Mth.lerp(a, 16.0F, 6.2F);
            this.shellRound.visible = false;
            this.spentCasing.visible = false;
        } else if (p < 0.92F) {
            // Snap bolt handle firmly down to lock
            float a = smooth((p - 0.85F) / 0.07F);
            this.boltGroup.zRot = Mth.lerp(a, 1.12F, 0.0F);
            this.boltGroup.z = 6.2F;
            this.shellRound.visible = false;
            this.spentCasing.visible = false;
        } else {
            this.boltGroup.zRot = 0.0F;
            this.boltGroup.z = 6.2F;
            this.shellRound.visible = false;
            this.spentCasing.visible = false;
        }
    }

    private static float smooth(float x) {
        float c = Mth.clamp(x, 0.0F, 1.0F);
        return c * c * (3.0F - 2.0F * c);
    }

    /** Renders all standard lit rifle parts (chassis, rail, sights frame, bolt, shells). */
    @Override
    public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
        this.bodyGroup.render(poseStack, buffer, packedLight, packedOverlay, color);
        this.boltGroup.render(poseStack, buffer, packedLight, packedOverlay, color);
        if (this.shellRound.visible) {
            this.shellRound.render(poseStack, buffer, packedLight, packedOverlay, color);
        }
        if (this.spentCasing.visible) {
            this.spentCasing.render(poseStack, buffer, packedLight, packedOverlay, color);
        }
    }

    /** Renders FULL_BRIGHT emissive parts: glowing cyan U-notch, cyan front sight dot, and muzzle/side-brake flash! */
    public void renderEmissiveToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
        this.emissiveSights.render(poseStack, buffer, packedLight, packedOverlay, color);
        if (this.muzzleFlash.visible) {
            this.muzzleFlash.render(poseStack, buffer, packedLight, packedOverlay, color);
        }
    }
}
