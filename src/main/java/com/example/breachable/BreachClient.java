package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class BreachClient {
    private BreachClient() {}

    @SubscribeEvent
    public static void registerLayerDefinitions(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(ReconDroneModel.LAYER_LOCATION, ReconDroneModel::createBodyLayer);
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Breachable.EMP_GRENADE_ENTITY.get(), ThrownItemRenderer::new);
        event.registerEntityRenderer(Breachable.FOAM_BLOB_ENTITY.get(), ThrownItemRenderer::new);
        event.registerEntityRenderer(Breachable.IMPACT_GRENADE_ENTITY.get(), ThrownItemRenderer::new);
        event.registerEntityRenderer(Breachable.RECON_DRONE_ENTITY.get(), ReconDroneRenderer::new);
    }

    @SubscribeEvent
    public static void registerClientExtensions(RegisterClientExtensionsEvent event) {
        event.registerItem(new IClientItemExtensions() {
            @Override
            public boolean applyForgeHandTransform(
                    PoseStack poseStack,
                    LocalPlayer player,
                    HumanoidArm arm,
                    ItemStack itemInHand,
                    float partialTick,
                    float equipProcess,
                    float swingProcess
            ) {
                int side = (arm == HumanoidArm.RIGHT) ? 1 : -1;

                poseStack.translate(side * 0.56F, -0.52F + equipProcess * -0.6F, -0.72F);
                if (equipProcess > 0.0F) {
                    poseStack.mulPose(Axis.XP.rotationDegrees(-equipProcess * 35.0F));
                }

                float cooldown = player.getCooldowns().getCooldownPercent(itemInHand.getItem(), partialTick);

                if (cooldown > 0.0F) {
                    float progress = 1.0F - cooldown;
                    float slamAmount;
                    float recoil = 0.0F;

                    if (progress < 0.18F) {
                        float p = progress / 0.18F;
                        slamAmount = 1.0F - (1.0F - p) * (1.0F - p);
                    } else if (progress < 0.38F) {
                        float p = (progress - 0.18F) / 0.20F;
                        slamAmount = 1.0F;
                        recoil = Mth.sin(p * Mth.PI) * 14.0F;
                    } else {
                        float p = (progress - 0.38F) / 0.62F;
                        float smooth = p * p * (3.0F - 2.0F * p);
                        slamAmount = 1.0F - smooth;
                    }

                    poseStack.translate(
                            -side * 0.26F * slamAmount,
                            -0.20F * slamAmount,
                            -0.34F * slamAmount
                    );
                    poseStack.mulPose(Axis.YP.rotationDegrees(side * 12.0F * slamAmount));
                    poseStack.mulPose(Axis.XP.rotationDegrees(-92.0F * slamAmount + recoil));
                    poseStack.mulPose(Axis.ZP.rotationDegrees(side * 18.0F * slamAmount));
                } else if (swingProcess > 0.0F) {
                    float swing = Mth.sin(Mth.sqrt(swingProcess) * Mth.PI);
                    poseStack.translate(
                            -side * 0.22F * swing,
                            -0.14F * swing,
                            -0.25F * swing
                    );
                    poseStack.mulPose(Axis.XP.rotationDegrees(-75.0F * swing));
                    poseStack.mulPose(Axis.ZP.rotationDegrees(side * 14.0F * swing));
                }

                return true;
            }
        }, Breachable.SLEDGE_HAMMER_ITEM.get());
    }
}
