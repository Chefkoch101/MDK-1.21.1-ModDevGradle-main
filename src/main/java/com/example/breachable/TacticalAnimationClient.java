package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Pure NeoForge 1.21.1 client animations & 3D renderers:
 * - Tactical Defuser (clamshell open + typing animation)
 * - 3D Drone Controller Tablet (two-handed CROSSBOW_HOLD grip while piloting)
 * - 3D Exothermic Thermite Mat (2.5s R6-style two-handed unroll animation with real player skin arms!)
 * - 3D Breach Charge Detonator (tactical clacker + thumb-press click & recoil animation)
 * - Post-round Scoreboard Chat-Overlap Fix
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class TacticalAnimationClient {
    private static final long DETONATOR_ANIM_MS = 360L;
    private static final long HACKER_POST_SEND_MS = 950L;

    @Nullable
    private static Player currentRenderingPlayer = null;
    private static float lastPartialTick = 0.0F;
    private static float lastThermiteEquip = 0.0F;
    private static float activeThermiteFoldOverride = -1.0F;
    private static boolean activeThermiteLedOverride = false;
    private static int activeHackerScreenFrame = -1;
    private static float pulseOpenOverride = -1.0F;
    private static boolean scannerActiveRender = false;
    private static float reinforceLockOverride = -1.0F;
    private static float barricadeUnrollOverride = -1.0F;
    private static float breachChargeFoldOverride = -1.0F;
    private static boolean breachChargeLedArmedOverride = false;
    private static long detonatorAnimStartMs = 0L;
    private static long hackerSentAnimStartMs = 0L;

    private TacticalAnimationClient() {}

    @Nullable
    public static Player getCurrentRenderingPlayer() {
        return currentRenderingPlayer;
    }

    public static float getLastPartialTick() {
        return lastPartialTick;
    }

    public static boolean isPlayerPiloting(Player player) {
        if (DronePilotsClientState.isPiloting(player.getUUID())) {
            return true;
        }
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && player.getUUID().equals(mc.player.getUUID()) && DroneClientController.isLocalPiloting();
    }

    public static float getThermiteFoldFraction() {
        if (activeThermiteFoldOverride >= 0.0F) {
            return activeThermiteFoldOverride;
        }
        return Mth.clamp(0.42F + lastThermiteEquip * 0.45F, 0.0F, 0.92F);
    }

    public static boolean isThermiteLedActive() {
        if (activeThermiteFoldOverride >= 0.0F) {
            return activeThermiteLedOverride;
        }
        return ((System.currentTimeMillis() / 650L) & 1L) == 0L;
    }

    public static int getActiveHackerScreenFrame() {
        return activeHackerScreenFrame;
    }

    public static void notifySignalHackerSent() {
        hackerSentAnimStartMs = System.currentTimeMillis();
    }

    public static float getPulseOpenOverride() {
        return pulseOpenOverride;
    }

    public static boolean isScannerActiveRender() {
        return scannerActiveRender;
    }

    public static float getReinforceLockOverride() {
        return reinforceLockOverride;
    }

    public static float getBarricadeUnrollOverride() {
        return barricadeUnrollOverride;
    }

    public static float getBreachChargeFoldFraction() {
        if (breachChargeFoldOverride >= 0.0F) {
            return breachChargeFoldOverride;
        }
        return 0.45F;
    }

    public static boolean isBreachChargeLedArmed() {
        if (breachChargeFoldOverride >= 0.0F) {
            return breachChargeLedArmedOverride;
        }
        return false;
    }

    @SubscribeEvent
    public static void registerLayerDefinitions(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(DefuserModel.LAYER_LOCATION, DefuserModel::createBodyLayer);
        event.registerLayerDefinition(ThermiteModel.LAYER_LOCATION, ThermiteModel::createBodyLayer);
        event.registerLayerDefinition(SignalHackerModel.LAYER_LOCATION, SignalHackerModel::createBodyLayer);
        event.registerLayerDefinition(PulseSensorModel.LAYER_LOCATION, PulseSensorModel::createBodyLayer);
        event.registerLayerDefinition(TacticalScannerModel.LAYER_LOCATION, TacticalScannerModel::createBodyLayer);
        event.registerLayerDefinition(ReinforcementModel.LAYER_LOCATION, ReinforcementModel::createBodyLayer);
        event.registerLayerDefinition(BarricadeModel.LAYER_LOCATION, BarricadeModel::createBodyLayer);
        event.registerLayerDefinition(BreachChargeModel.LAYER_LOCATION, BreachChargeModel::createBodyLayer);
        event.registerLayerDefinition(MaverickTorchModel.LAYER_LOCATION, MaverickTorchModel::createBodyLayer);
        DefuserItemRenderer.invalidateModel();
        ThermiteItemRenderer.invalidateModel();
        SignalHackerItemRenderer.invalidateModel();
        PulseSensorItemRenderer.invalidateModel();
        TacticalScannerItemRenderer.invalidateModel();
        ReinforcementItemRenderer.invalidateModel();
        BarricadeItemRenderer.invalidateModel();
        BreachChargeItemRenderer.invalidateModel();
        MaverickTorchItemRenderer.invalidateModel();
    }

    @SubscribeEvent
    public static void addPlayerLayers(EntityRenderersEvent.AddLayers event) {
        for (PlayerSkin.Model skin : event.getSkins()) {
            PlayerRenderer playerRenderer = event.getSkin(skin);
            if (playerRenderer != null) {
                playerRenderer.addLayer(new DroneControllerPlayerLayer(playerRenderer));
            }
        }
    }

    @SubscribeEvent
    public static void registerClientExtensions(RegisterClientExtensionsEvent event) {
        // 1. Tactical Defuser: 3D hinged briefcase + first-person planting open/type animation + two-handed 3rd-person pose
        event.registerItem(new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return DefuserItemRenderer.getInstance();
            }

            @Override
            public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                if (entity.isUsingItem() && entity.getUseItem() == stack) {
                    return HumanoidModel.ArmPose.CROSSBOW_HOLD;
                }
                return HumanoidModel.ArmPose.ITEM;
            }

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
                lastPartialTick = partialTick;
                int side = (arm == HumanoidArm.RIGHT) ? 1 : -1;

                boolean planting = player.isUsingItem() && player.getUseItem() == itemInHand;
                if (!planting) {
                    poseStack.translate(side * 0.56F, -0.50F + equipProcess * -0.55F, -0.74F);
                    poseStack.mulPose(Axis.YP.rotationDegrees(side * -18.0F));
                    poseStack.mulPose(Axis.XP.rotationDegrees(10.0F - equipProcess * 25.0F));
                    if (swingProcess > 0.0F) {
                        float swing = Mth.sin(Mth.sqrt(swingProcess) * Mth.PI);
                        poseStack.translate(0.0F, 0.04F * swing, -0.08F * swing);
                    }
                    return true;
                }

                int total = Math.max(10, itemInHand.getUseDuration(player));
                float remaining = Math.max(0.0F, player.getUseItemRemainingTicks() - partialTick);
                float progress = Mth.clamp((total - remaining) / (float) total, 0.0F, 1.0F);

                float bringIn = Mth.clamp(progress / 0.18F, 0.0F, 1.0F);
                bringIn = 1.0F - (1.0F - bringIn) * (1.0F - bringIn);

                float setDown = progress > 0.88F ? Mth.clamp((progress - 0.88F) / 0.12F, 0.0F, 1.0F) : 0.0F;
                setDown = setDown * setDown;

                float typePulse = 0.0F;
                if (progress >= 0.20F && progress <= 0.88F) {
                    float beat = (progress * 26.0F) % 1.0F;
                    typePulse = Mth.sin(beat * Mth.PI) * 0.015F;
                }

                float x = Mth.lerp(bringIn, side * 0.56F, 0.0F);
                float y = Mth.lerp(bringIn, -0.50F, -0.34F) - setDown * 0.42F - typePulse;
                float z = Mth.lerp(bringIn, -0.74F, -0.64F) - setDown * 0.14F;

                poseStack.translate(x, y, z);
                poseStack.mulPose(Axis.YP.rotationDegrees(Mth.lerp(bringIn, side * -18.0F, 0.0F)));
                poseStack.mulPose(Axis.XP.rotationDegrees(Mth.lerp(bringIn, 10.0F, 24.0F) + setDown * 28.0F));
                return true;
            }
        }, Breachable.DEFUSER_ITEM.get());

        // 2. Drone Controller Tablet: Two-handed CROSSBOW_HOLD grip in 3rd-person + clean angled tablet in 1st-person
        event.registerItem(new IClientItemExtensions() {
            @Override
            public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                return HumanoidModel.ArmPose.CROSSBOW_HOLD;
            }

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
                lastPartialTick = partialTick;
                int side = (arm == HumanoidArm.RIGHT) ? 1 : -1;
                float sway = Mth.sin((player.tickCount + partialTick) * 0.08F) * 0.008F;

                poseStack.translate(side * 0.34F, -0.38F + equipProcess * -0.55F + sway, -0.68F);
                poseStack.mulPose(Axis.YP.rotationDegrees(side * -14.0F));
                poseStack.mulPose(Axis.XP.rotationDegrees(-18.0F - equipProcess * 25.0F));
                if (swingProcess > 0.0F) {
                    float swing = Mth.sin(Mth.sqrt(swingProcess) * Mth.PI);
                    poseStack.translate(0.0F, -0.04F * swing, -0.06F * swing);
                }
                return true;
            }
        }, Breachable.DRONE_CONTROLLER_ITEM.get());

        // 3. Exothermic Thermite Charge: Carry stance (unroll animation with both hands runs in GameEvents.onRenderHand!)
        event.registerItem(new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return ThermiteItemRenderer.getInstance();
            }

            @Override
            public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                return HumanoidModel.ArmPose.CROSSBOW_HOLD;
            }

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
                lastPartialTick = partialTick;
                lastThermiteEquip = equipProcess;
                int side = (arm == HumanoidArm.RIGHT) ? 1 : -1;
                float sway = Mth.sin((player.tickCount + partialTick) * 0.07F) * 0.009F;

                poseStack.translate(side * 0.48F, -0.46F + equipProcess * -0.60F + sway, -0.78F);
                poseStack.mulPose(Axis.YP.rotationDegrees(side * -24.0F));
                poseStack.mulPose(Axis.XP.rotationDegrees(8.0F - equipProcess * 32.0F));
                poseStack.mulPose(Axis.ZP.rotationDegrees(side * 6.0F));
                if (swingProcess > 0.0F) {
                    float swing = Mth.sin(Mth.sqrt(swingProcess) * Mth.PI);
                    poseStack.translate(0.0F, 0.0F, -0.14F * swing);
                    poseStack.mulPose(Axis.XP.rotationDegrees(-16.0F * swing));
                }
                return true;
            }
        }, Breachable.THERMITE_ITEM.get());

        // 4. Breach Charge Detonator: 3D clacker + crisp thumb-press click & recoil animation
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
                lastPartialTick = partialTick;
                int side = (arm == HumanoidArm.RIGHT) ? 1 : -1;
                float sway = Mth.sin((player.tickCount + partialTick) * 0.09F) * 0.007F;

                float x = side * 0.44F;
                float y = -0.44F + equipProcess * -0.58F + sway;
                float z = -0.68F;
                float rotY = side * -18.0F;
                float rotX = -12.0F - equipProcess * 28.0F;
                float rotZ = side * 8.0F;

                long elapsed = System.currentTimeMillis() - detonatorAnimStartMs;
                if (elapsed >= 0L && elapsed < DETONATOR_ANIM_MS) {
                    float t = elapsed / (float) DETONATOR_ANIM_MS;
                    if (t < 0.25F) {
                        float p = t / 0.25F;
                        float ease = 1.0F - (1.0F - p) * (1.0F - p);
                        x -= side * 0.10F * ease;
                        y += 0.08F * ease;
                        z -= 0.04F * ease;
                        rotX -= 18.0F * ease;
                        rotZ -= side * 10.0F * ease;
                    } else if (t < 0.45F) {
                        float p = (t - 0.25F) / 0.20F;
                        float kick = Mth.sin(p * Mth.PI);
                        x -= side * 0.10F;
                        y += 0.08F - 0.055F * kick;
                        z -= 0.04F - 0.05F * kick;
                        rotX -= 18.0F - 24.0F * kick;
                        rotZ -= side * (10.0F + 6.0F * kick);
                    } else {
                        float p = (t - 0.45F) / 0.55F;
                        float smooth = p * p * (3.0F - 2.0F * p);
                        x -= side * 0.10F * (1.0F - smooth);
                        y += 0.08F * (1.0F - smooth);
                        z -= 0.04F * (1.0F - smooth);
                        rotX -= 18.0F * (1.0F - smooth);
                        rotZ -= side * 10.0F * (1.0F - smooth);
                    }
                } else if (swingProcess > 0.0F) {
                    float swing = Mth.sin(Mth.sqrt(swingProcess) * Mth.PI);
                    y -= 0.05F * swing;
                    rotX += 14.0F * swing;
                }

                poseStack.translate(x, y, z);
                poseStack.mulPose(Axis.YP.rotationDegrees(rotY));
                poseStack.mulPose(Axis.XP.rotationDegrees(rotX));
                poseStack.mulPose(Axis.ZP.rotationDegrees(rotZ));
                return true;
            }
        }, Breachable.BREACH_DETONATOR_ITEM.get());

        // 5. Signal Hacker (Dokkaebi Logic Bomb Tablet): 3D rugged white tablet + live target-select & call animation
        event.registerItem(new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return SignalHackerItemRenderer.getInstance();
            }

            @Override
            public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                return HumanoidModel.ArmPose.CROSSBOW_HOLD;
            }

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
                lastPartialTick = partialTick;
                int side = (arm == HumanoidArm.RIGHT) ? 1 : -1;
                float sway = Mth.sin((player.tickCount + partialTick) * 0.08F) * 0.008F;

                poseStack.translate(side * 0.40F, -0.44F + equipProcess * -0.58F + sway, -0.74F);
                poseStack.mulPose(Axis.YP.rotationDegrees(side * -16.0F));
                poseStack.mulPose(Axis.XP.rotationDegrees(-14.0F - equipProcess * 25.0F));
                if (swingProcess > 0.0F) {
                    float swing = Mth.sin(Mth.sqrt(swingProcess) * Mth.PI);
                    poseStack.translate(0.0F, -0.04F * swing, -0.06F * swing);
                }
                return true;
            }
        }, Breachable.SIGNAL_HACKER_ITEM.get());

        // 6. Pulse Cardiac Sensor: 3D folding sensor + translucent glowing green radar glass
        event.registerItem(new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return PulseSensorItemRenderer.getInstance();
            }

            @Override
            public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                if (entity.isUsingItem() && entity.getUseItem() == stack) {
                    return HumanoidModel.ArmPose.CROSSBOW_HOLD;
                }
                return HumanoidModel.ArmPose.ITEM;
            }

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
                lastPartialTick = partialTick;
                int side = (arm == HumanoidArm.RIGHT) ? 1 : -1;
                float sway = Mth.sin((player.tickCount + partialTick) * 0.08F) * 0.008F;

                poseStack.translate(side * 0.44F, -0.46F + equipProcess * -0.58F + sway, -0.74F);
                poseStack.mulPose(Axis.YP.rotationDegrees(side * -18.0F));
                poseStack.mulPose(Axis.XP.rotationDegrees(-10.0F - equipProcess * 25.0F));
                if (swingProcess > 0.0F) {
                    float swing = Mth.sin(Mth.sqrt(swingProcess) * Mth.PI);
                    poseStack.translate(0.0F, -0.04F * swing, -0.06F * swing);
                }
                return true;
            }
        }, Breachable.PULSE_SENSOR_ITEM.get());

        // 7. Tactical Target Scanner: 3D widescreen emerald visor-tablet + translucent green HUD glass
        event.registerItem(new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return TacticalScannerItemRenderer.getInstance();
            }

            @Override
            public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                if (entity.isUsingItem() && entity.getUseItem() == stack) {
                    return HumanoidModel.ArmPose.CROSSBOW_HOLD;
                }
                return HumanoidModel.ArmPose.ITEM;
            }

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
                lastPartialTick = partialTick;
                int side = (arm == HumanoidArm.RIGHT) ? 1 : -1;
                float sway = Mth.sin((player.tickCount + partialTick) * 0.08F) * 0.008F;

                poseStack.translate(side * 0.42F, -0.46F + equipProcess * -0.58F + sway, -0.74F);
                poseStack.mulPose(Axis.YP.rotationDegrees(side * -16.0F));
                poseStack.mulPose(Axis.XP.rotationDegrees(-12.0F - equipProcess * 25.0F));
                if (swingProcess > 0.0F) {
                    float swing = Mth.sin(Mth.sqrt(swingProcess) * Mth.PI);
                    poseStack.translate(0.0F, -0.04F * swing, -0.06F * swing);
                }
                return true;
            }
        }, Breachable.TACTICAL_SCANNER_ITEM.get());

        // 8. Steel Wall Reinforcement: 3D corrugated steel panel + hinged red locking crossbar
        event.registerItem(new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return ReinforcementItemRenderer.getInstance();
            }

            @Override
            public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                return HumanoidModel.ArmPose.CROSSBOW_HOLD;
            }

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
                lastPartialTick = partialTick;
                int side = (arm == HumanoidArm.RIGHT) ? 1 : -1;
                float sway = Mth.sin((player.tickCount + partialTick) * 0.06F) * 0.008F;

                poseStack.translate(side * 0.50F, -0.48F + equipProcess * -0.60F + sway, -0.82F);
                poseStack.mulPose(Axis.YP.rotationDegrees(side * -22.0F));
                poseStack.mulPose(Axis.XP.rotationDegrees(10.0F - equipProcess * 30.0F));
                if (swingProcess > 0.0F) {
                    float swing = Mth.sin(Mth.sqrt(swingProcess) * Mth.PI);
                    poseStack.translate(0.0F, 0.05F * swing, -0.10F * swing);
                }
                return true;
            }
        }, Breachable.REINFORCEMENT_ITEM.get());

        // 9. Wood Barricade & Castle Armored Panel: 3D folding slat panels
        IClientItemExtensions barricadeExt = new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return BarricadeItemRenderer.getInstance();
            }

            @Override
            public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                return HumanoidModel.ArmPose.CROSSBOW_HOLD;
            }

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
                lastPartialTick = partialTick;
                int side = (arm == HumanoidArm.RIGHT) ? 1 : -1;
                float sway = Mth.sin((player.tickCount + partialTick) * 0.07F) * 0.008F;

                poseStack.translate(side * 0.48F, -0.46F + equipProcess * -0.58F + sway, -0.80F);
                poseStack.mulPose(Axis.YP.rotationDegrees(side * -20.0F));
                poseStack.mulPose(Axis.XP.rotationDegrees(8.0F - equipProcess * 28.0F));
                if (swingProcess > 0.0F) {
                    float swing = Mth.sin(Mth.sqrt(swingProcess) * Mth.PI);
                    poseStack.translate(0.0F, -0.05F * swing, -0.10F * swing);
                }
                return true;
            }
        };
        event.registerItem(barricadeExt, Breachable.BARRICADE_ITEM.get());
        event.registerItem(barricadeExt, Breachable.CASTLE_BARRICADE_ITEM.get());

        // 10. Soft Breach Charge: 3D folding yellow-hazard mat + 1.5s two-handed slap & arm animation
        event.registerItem(new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return BreachChargeItemRenderer.getInstance();
            }

            @Override
            public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                return HumanoidModel.ArmPose.CROSSBOW_HOLD;
            }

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
                lastPartialTick = partialTick;
                int side = (arm == HumanoidArm.RIGHT) ? 1 : -1;
                float sway = Mth.sin((player.tickCount + partialTick) * 0.08F) * 0.008F;

                poseStack.translate(side * 0.46F, -0.46F + equipProcess * -0.58F + sway, -0.78F);
                poseStack.mulPose(Axis.YP.rotationDegrees(side * -22.0F));
                poseStack.mulPose(Axis.XP.rotationDegrees(8.0F - equipProcess * 30.0F));
                if (swingProcess > 0.0F) {
                    float swing = Mth.sin(Mth.sqrt(swingProcess) * Mth.PI);
                    poseStack.translate(0.0F, 0.0F, -0.14F * swing);
                    poseStack.mulPose(Axis.XP.rotationDegrees(-14.0F * swing));
                }
                return true;
            }
        }, Breachable.BREACH_CHARGE_ITEM.get());

        // 11. Maverick Exothermic Breaching Torch: 3D canister + glowing plasma jet & active forward burn stance
        event.registerItem(new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return MaverickTorchItemRenderer.getInstance();
            }

            @Override
            public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                if (entity.isUsingItem() && entity.getUseItem() == stack) {
                    return HumanoidModel.ArmPose.BOW_AND_ARROW;
                }
                return HumanoidModel.ArmPose.ITEM;
            }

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
                lastPartialTick = partialTick;
                int side = (arm == HumanoidArm.RIGHT) ? 1 : -1;
                boolean burning = player.isUsingItem() && player.getUseItem() == itemInHand;

                if (burning) {
                    float t = (player.tickCount + partialTick);
                    float vibX = Mth.sin(t * 2.1F) * 0.005F;
                    float vibY = Mth.cos(t * 2.7F) * 0.005F;
                    poseStack.translate(side * 0.24F + vibX, -0.22F + vibY, -0.78F);
                    poseStack.mulPose(Axis.YP.rotationDegrees(side * 8.0F));
                    poseStack.mulPose(Axis.XP.rotationDegrees(-6.0F));
                    return true;
                }

                float sway = Mth.sin((player.tickCount + partialTick) * 0.08F) * 0.008F;
                poseStack.translate(side * 0.44F, -0.44F + equipProcess * -0.58F + sway, -0.72F);
                poseStack.mulPose(Axis.YP.rotationDegrees(side * -12.0F));
                poseStack.mulPose(Axis.XP.rotationDegrees(-8.0F - equipProcess * 25.0F));
                return true;
            }
        }, Breachable.MAVERICK_TORCH_ITEM.get());
    }

    /**
     * Renders the full 2.5s R6-style first-person Thermite unroll animation:
     * Both real player arms (with the player's actual skin) raise the folded 3D mat, unfold the wings flat onto the wall,
     * slide down to smooth/clamp the top & bottom steel bars, and snap the right hand onto the center igniter puck.
     */
    private static void renderFirstPersonThermiteUnroll(
            LocalPlayer player,
            ItemStack thermiteStack,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            float partialTick
    ) {
        int total = Math.max(10, thermiteStack.getUseDuration(player));
        float remaining = Math.max(0.0F, player.getUseItemRemainingTicks() - partialTick);
        float progress = Mth.clamp((total - remaining) / (float) total, 0.0F, 1.0F);

        // Compute smooth animation curves across the 4 phases of the 2.5s deploy:
        // Phase 1 (0.00..0.22): Raise folded mat to center of view
        // Phase 2 (0.22..0.58): Unfold wings completely flat & press toward wall
        // Phase 3 (0.58..0.84): Both hands slide down smoothing/clamping top & bottom steel bars
        // Phase 4 (0.84..1.00): Right hand snaps to center igniter puck & arms LED
        float raise = smoothStep(progress / 0.22F);
        float unfold = smoothStep((progress - 0.20F) / 0.36F);
        float clampSlide = smoothStep((progress - 0.56F) / 0.26F);
        float armClick = smoothStep((progress - 0.84F) / 0.14F);

        // Subtle tactile press jolt when flattening & clamping
        float pressPulse = 0.0F;
        if (progress >= 0.48F && progress <= 0.86F) {
            float beat = ((progress - 0.48F) / 0.38F) * 2.0F;
            pressPulse = Mth.sin((beat % 1.0F) * Mth.PI) * 0.025F;
        }
        float armPush = progress >= 0.88F ? Mth.sin(Mth.clamp((progress - 0.88F) / 0.12F, 0.0F, 1.0F) * Mth.PI) * 0.045F : 0.0F;

        float matX = 0.0F;
        float matY = Mth.lerp(raise, -0.56F, -0.06F) - clampSlide * 0.04F;
        float matZ = Mth.lerp(raise, -0.68F, -0.84F) - unfold * 0.12F - pressPulse;
        float matRotX = Mth.lerp(raise, 28.0F, 0.0F);

        // 1. Render the 3D unfolding Thermite Mat in the center of view
        activeThermiteFoldOverride = Mth.lerp(unfold, 0.92F, 0.0F);
        activeThermiteLedOverride = (progress >= 0.86F) || (((System.currentTimeMillis() / 160L) & 1L) == 0L);

        poseStack.pushPose();
        poseStack.translate(matX, matY, matZ);
        poseStack.mulPose(Axis.XP.rotationDegrees(matRotX));
        poseStack.scale(0.92F, 0.92F, 0.92F);
        poseStack.translate(-0.5F, -0.5F, -0.5F);
        ThermiteItemRenderer.getInstance().renderByItem(
                thermiteStack,
                ItemDisplayContext.FIRST_PERSON_RIGHT_HAND,
                poseStack,
                buffer,
                packedLight,
                OverlayTexture.NO_OVERLAY
        );
        poseStack.popPose();

        activeThermiteFoldOverride = -1.0F;

        // 2. Render BOTH real player arms (left & right skin sleeves) gripping, unfolding & clamping the mat
        Minecraft mc = Minecraft.getInstance();
        EntityRenderer<? super AbstractClientPlayer> renderer = mc.getEntityRenderDispatcher().getRenderer(player);
        if (!(renderer instanceof PlayerRenderer playerRenderer)) return;

        // Left hand trajectory: grips left wing, spreads outward as wings unfold, slides down to clamp bottom-left
        float leftHandX = Mth.lerp(unfold, -0.22F, -0.36F);
        float leftHandY = Mth.lerp(raise, -0.44F, 0.06F) - clampSlide * 0.24F;
        float leftHandZ = matZ + 0.05F - pressPulse;

        // Right hand trajectory: mirrors left hand, then snaps inward to press the center igniter puck!
        float rightSpreadX = Mth.lerp(unfold, 0.22F, 0.36F);
        float rightHandX = Mth.lerp(armClick, rightSpreadX, 0.05F);
        float rightHandY = Mth.lerp(armClick, Mth.lerp(raise, -0.44F, 0.06F) - clampSlide * 0.24F, -0.06F);
        float rightHandZ = matZ + 0.05F - pressPulse - armPush;

        renderFirstPersonPlayerArm(playerRenderer, player, poseStack, buffer, packedLight, false, leftHandX, leftHandY, leftHandZ);
        renderFirstPersonPlayerArm(playerRenderer, player, poseStack, buffer, packedLight, true, rightHandX, rightHandY, rightHandZ);
    }

    /**
     * Renders Dokkaebi's iconic first-person Logic Bomb animation with BOTH real player hands:
     * - Left hand grips the left edge of the rugged white 3D tablet steady.
     * - Right hand taps rapidly down the 5 operator targets on screen as each checks off live,
     *   then drops to the bottom-right EXECUTE button and triggers the pulsing Logic Bomb broadcast screen!
     */
    private static void renderFirstPersonSignalHacker(
            LocalPlayer player,
            ItemStack hackerStack,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            float partialTick,
            boolean postSendMode
    ) {
        float raise;
        float tapRecoilX = 0.0F;
        float tapRecoilZ = 0.0F;
        float rightHandX;
        float rightHandY;
        float rightHandZ;
        int frame;

        if (!postSendMode) {
            int total = Math.max(10, hackerStack.getUseDuration(player));
            float remaining = Math.max(0.0F, player.getUseItemRemainingTicks() - partialTick);
            float progress = Mth.clamp((total - remaining) / (float) total, 0.0F, 1.0F);
            frame = SignalHackerItemRenderer.frameForProgress(progress);

            raise = smoothStep(progress / 0.16F);

            if (progress >= 0.14F && progress < 0.74F) {
                // 5 crisp target-selection taps descending down the target checklist!
                float selFrac = (progress - 0.14F) / 0.60F; // 0..1 across 5 targets
                float slotFloat = selFrac * 5.0F;
                int slotIdx = Math.min(4, (int) slotFloat);
                float sub = slotFloat - slotIdx;
                float tapImpulse = Mth.sin(Mth.clamp(sub * 1.45F, 0.0F, 1.0F) * Mth.PI);

                // Right hand moves inward slightly to tap each target checkbox, stepping downward per target
                rightHandX = Mth.lerp(tapImpulse, 0.34F, 0.21F);
                rightHandY = 0.03F - (slotIdx * 0.034F) - tapImpulse * 0.012F;
                rightHandZ = -0.64F - tapImpulse * 0.055F;

                tapRecoilX = tapImpulse * 1.8F;
                tapRecoilZ = tapImpulse * 0.012F;
            } else if (progress >= 0.74F && progress < 0.90F) {
                // Move right thumb down to bottom-right EXECUTE button and press firmly!
                float execFrac = (progress - 0.74F) / 0.16F;
                float press = Mth.sin(execFrac * Mth.PI);
                rightHandX = Mth.lerp(press, 0.34F, 0.26F);
                rightHandY = Mth.lerp(press, -0.09F, -0.14F);
                rightHandZ = -0.64F - press * 0.065F;

                tapRecoilX = press * 3.2F;
                tapRecoilZ = press * 0.022F;
            } else {
                // Hold edges cleanly during raise and final Logic Bomb flash
                float buzz = progress >= 0.90F ? Mth.sin(progress * 110.0F) * 0.005F : 0.0F;
                rightHandX = 0.37F + buzz;
                rightHandY = Mth.lerp(raise, -0.42F, -0.05F);
                rightHandZ = -0.63F;
            }
        } else {
            // Brief 700ms post-send Logic Bomb flash & smooth lower back to carry stance
            long elapsed = System.currentTimeMillis() - hackerSentAnimStartMs;
            float t = Mth.clamp(elapsed / (float) HACKER_POST_SEND_MS, 0.0F, 1.0F);
            float lower = t > 0.55F ? smoothStep((t - 0.55F) / 0.45F) : 0.0F;
            raise = 1.0F - lower;
            frame = (((System.currentTimeMillis() / 110L) & 1L) == 0L) ? 6 : 7;

            float buzz = t < 0.55F ? Mth.sin(t * 70.0F) * 0.006F : 0.0F;
            rightHandX = 0.37F + buzz;
            rightHandY = Mth.lerp(raise, -0.44F, -0.05F);
            rightHandZ = -0.63F;
        }

        float tabX = 0.0F;
        float tabY = Mth.lerp(raise, -0.56F, -0.04F);
        float tabZ = Mth.lerp(raise, -0.58F, -0.71F) - tapRecoilZ;
        float tabRotX = Mth.lerp(raise, 32.0F, -8.0F) + tapRecoilX;

        // 1. Render the rugged white 3D Logic Bomb Tablet with its live full-bright screen frame
        activeHackerScreenFrame = frame;
        poseStack.pushPose();
        poseStack.translate(tabX, tabY, tabZ);
        poseStack.mulPose(Axis.XP.rotationDegrees(tabRotX));
        poseStack.scale(0.96F, 0.96F, 0.96F);
        poseStack.translate(-0.5F, -0.5F, -0.5F);
        SignalHackerItemRenderer.getInstance().renderByItem(
                hackerStack,
                ItemDisplayContext.FIRST_PERSON_RIGHT_HAND,
                poseStack,
                buffer,
                packedLight,
                OverlayTexture.NO_OVERLAY
        );
        poseStack.popPose();
        activeHackerScreenFrame = -1;

        // 2. Render BOTH real player arms gripping left & right edges (right arm tapping targets & Execute!)
        Minecraft mc = Minecraft.getInstance();
        EntityRenderer<? super AbstractClientPlayer> renderer = mc.getEntityRenderDispatcher().getRenderer(player);
        if (!(renderer instanceof PlayerRenderer playerRenderer)) return;

        float leftHandX = -0.38F;
        float leftHandY = Mth.lerp(raise, -0.44F, -0.05F);
        float leftHandZ = tabZ + 0.07F;

        renderFirstPersonPlayerArm(playerRenderer, player, poseStack, buffer, packedLight, false, leftHandX, leftHandY, leftHandZ);
        renderFirstPersonPlayerArm(playerRenderer, player, poseStack, buffer, packedLight, true, rightHandX, rightHandY, rightHandZ);
    }

    /**
     * Renders the 1st-person two-handed Pulse Sensor or Tactical Scanner right in front of the player's face:
     * Both real player arms raise the hollow 3D tablet frame up smoothly (~0.25s) so you look straight through
     * the translucent glowing green screen in the center while scanning!
     */
    private static void renderFirstPersonScannerTablet(
            LocalPlayer player,
            ItemStack stack,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            float partialTick,
            boolean isPulse
    ) {
        int total = stack.getUseDuration(player);
        float usedTicks = Math.max(0.0F, (total - player.getUseItemRemainingTicks()) + partialTick);
        float raise = smoothStep(usedTicks / 5.5F); // Smooth ~0.27s raise & unfold

        float swayX = Mth.sin((player.tickCount + partialTick) * 0.065F) * 0.005F;
        float swayY = Mth.cos((player.tickCount + partialTick) * 0.095F) * 0.004F;

        // Subtle heartbeat pulse micro-kick on Pulse Sensor when an enemy heartbeat is detected
        float beatKick = 0.0F;
        if (isPulse && PulseClientState.isFresh() && !PulseClientState.getPings().isEmpty()
                && !PulseClientState.isJammed() && !PulseClientState.isEmpDisabled()) {
            float beatPhase = (PulseClientState.getAgeMs() % 700L) / 700.0F;
            if (beatPhase < 0.22F) {
                beatKick = Mth.sin((beatPhase / 0.22F) * Mth.PI) * 0.010F;
            }
        }

        // Positioned right in front of the player's eyes so the translucent green center window frames the crosshair!
        float tabX = swayX;
        float tabY = Mth.lerp(raise, -0.58F, -0.02F) + swayY;
        float tabZ = Mth.lerp(raise, -0.60F, isPulse ? -0.56F : -0.54F) - beatKick;
        float tabRotX = Mth.lerp(raise, 32.0F, -2.0F);
        float scale = isPulse ? 1.12F : 1.14F;

        poseStack.pushPose();
        poseStack.translate(tabX, tabY, tabZ);
        poseStack.mulPose(Axis.XP.rotationDegrees(tabRotX));
        poseStack.scale(scale, scale, scale);
        poseStack.translate(-0.5F, -0.5F, -0.5F);
        if (isPulse) {
            pulseOpenOverride = raise;
            PulseSensorItemRenderer.getInstance().renderByItem(
                    stack,
                    ItemDisplayContext.FIRST_PERSON_RIGHT_HAND,
                    poseStack,
                    buffer,
                    packedLight,
                    OverlayTexture.NO_OVERLAY
            );
            pulseOpenOverride = -1.0F;
        } else {
            scannerActiveRender = true;
            TacticalScannerItemRenderer.getInstance().renderByItem(
                    stack,
                    ItemDisplayContext.FIRST_PERSON_RIGHT_HAND,
                    poseStack,
                    buffer,
                    packedLight,
                    OverlayTexture.NO_OVERLAY
            );
            scannerActiveRender = false;
        }
        poseStack.popPose();

        // Render BOTH real player arms gripping the left & right sides of the 3D scanner tablet!
        Minecraft mc = Minecraft.getInstance();
        EntityRenderer<? super AbstractClientPlayer> renderer = mc.getEntityRenderDispatcher().getRenderer(player);
        if (!(renderer instanceof PlayerRenderer playerRenderer)) return;

        float gripX = isPulse ? 0.42F : 0.47F;
        float handY = Mth.lerp(raise, -0.46F, -0.10F) + swayY;
        float handZ = tabZ + 0.07F;

        renderFirstPersonPlayerArm(playerRenderer, player, poseStack, buffer, packedLight, false, -gripX + swayX, handY, handZ);
        renderFirstPersonPlayerArm(playerRenderer, player, poseStack, buffer, packedLight, true, gripX + swayX, handY, handZ);
    }

    /**
     * First-person hands reaching directly onto the REAL wall in front of you during Wall Reinforcement:
     * - 0.00..0.50: Hands start LOW at the bottom of the wall and pull the steel wall upward to halfway (~50%)!
     * - 0.50..0.58: Hands reach up onto the giant horizontal RED lever bar jutting out from the steel panel!
     * - 0.58..0.92: Both hands crank & push the giant red lever downward/inward to drive the rest up to the ceiling!
     * - 0.92..1.00: Final lock-in slam against the wall!
     */
    private static void renderFirstPersonReinforcement(
            LocalPlayer player,
            ItemStack stack,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            float partialTick
    ) {
        DeployLockClientState.ActiveEntry lock = DeployLockClientState.get(player.getUUID());
        float progress;
        if (lock != null && lock.mode == DeployLockPayload.MODE_REINFORCE) {
            progress = lock.getProgress();
        } else {
            int total = Math.max(10, stack.getUseDuration(player));
            float remaining = Math.max(0.0F, player.getUseItemRemainingTicks() - partialTick);
            progress = Mth.clamp((total - remaining) / (float) total, 0.0F, 1.0F);
        }

        float[] rig = R6DeployAnimHelper.computeReinforcementRig(progress);
        float leftX = rig[0], leftY = rig[1], leftZ = rig[2];
        float rightX = rig[3], rightY = rig[4], rightZ = rig[5];

        Minecraft mc = Minecraft.getInstance();
        EntityRenderer<? super AbstractClientPlayer> renderer = mc.getEntityRenderDispatcher().getRenderer(player);
        if (!(renderer instanceof PlayerRenderer playerRenderer)) return;

        renderFirstPersonPlayerArm(playerRenderer, player, poseStack, buffer, packedLight, false, leftX, leftY, leftZ);
        renderFirstPersonPlayerArm(playerRenderer, player, poseStack, buffer, packedLight, true, rightX, rightY, rightZ);
    }

    /**
     * First-person hands reaching onto the REAL doorway/window during Barricade / Castle deployment:
     * - 0.00..0.52: Both hands reach high to the top lintel and pull the full-size barricade DOWNWARD across the opening.
     * - 0.52..1.00: Left hand braces the barricade while right hand slams 3 times into the frame ("anschlagen wie in R6")!
     */
    private static void renderFirstPersonBarricade(
            LocalPlayer player,
            ItemStack stack,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            float partialTick
    ) {
        DeployLockClientState.ActiveEntry lock = DeployLockClientState.get(player.getUUID());
        float progress;
        if (lock != null && (lock.mode == DeployLockPayload.MODE_BARRICADE_WOOD || lock.mode == DeployLockPayload.MODE_BARRICADE_CASTLE)) {
            progress = lock.getProgress();
        } else {
            int total = Math.max(10, stack.getUseDuration(player));
            float remaining = Math.max(0.0F, player.getUseItemRemainingTicks() - partialTick);
            progress = Mth.clamp((total - remaining) / (float) total, 0.0F, 1.0F);
        }

        float[] rig = R6DeployAnimHelper.computeBarricadeRig(progress);
        float leftX = rig[0], leftY = rig[1], leftZ = rig[2];
        float rightX = rig[4], rightY = rig[5], rightZ = rig[6];

        Minecraft mc = Minecraft.getInstance();
        EntityRenderer<? super AbstractClientPlayer> renderer = mc.getEntityRenderDispatcher().getRenderer(player);
        if (!(renderer instanceof PlayerRenderer playerRenderer)) return;

        renderFirstPersonPlayerArm(playerRenderer, player, poseStack, buffer, packedLight, false, leftX, leftY, leftZ);
        renderFirstPersonPlayerArm(playerRenderer, player, poseStack, buffer, packedLight, true, rightX, rightY, rightZ);
    }

    /**
     * Renders Rainbow Six Siege's snappy 1.5s first-person Soft Breach Charge placement with BOTH real player hands:
     * - Phase 1 (0.00..0.24): Raise folded charge & unfold lower pad flat.
     * - Phase 2 (0.24..0.52): Crisp forward slap flat onto the wall/barricade/hatch.
     * - Phase 3 (0.52..0.78): Both hands smooth downward along the yellow hazard edges.
     * - Phase 4 (0.78..1.00): Right hand taps the center detonator puck -> LED flips to bright armed green!
     */
    private static void renderFirstPersonBreachCharge(
            LocalPlayer player,
            ItemStack stack,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            float partialTick
    ) {
        int total = Math.max(10, stack.getUseDuration(player));
        float remaining = Math.max(0.0F, player.getUseItemRemainingTicks() - partialTick);
        float progress = Mth.clamp((total - remaining) / (float) total, 0.0F, 1.0F);

        float raise = smoothStep(progress / 0.24F);
        float slap = smoothStep((progress - 0.22F) / 0.24F);
        float smoothDown = smoothStep((progress - 0.48F) / 0.28F);
        float armTap = smoothStep((progress - 0.78F) / 0.16F);
        float armClickKick = progress >= 0.84F
                ? Mth.sin(Mth.clamp((progress - 0.84F) / 0.16F, 0.0F, 1.0F) * Mth.PI) * 0.045F
                : 0.0F;

        float matY = Mth.lerp(raise, -0.54F, -0.05F);
        float matZ = Mth.lerp(raise, -0.66F, -0.78F) - slap * 0.15F;
        float matRotX = Mth.lerp(raise, 24.0F, 0.0F);

        breachChargeFoldOverride = Mth.lerp(smoothStep(progress / 0.34F), 0.90F, 0.0F);
        breachChargeLedArmedOverride = (progress >= 0.84F);

        poseStack.pushPose();
        poseStack.translate(0.0F, matY, matZ);
        poseStack.mulPose(Axis.XP.rotationDegrees(matRotX));
        poseStack.scale(0.92F, 0.92F, 0.92F);
        poseStack.translate(-0.5F, -0.5F, -0.5F);
        BreachChargeItemRenderer.getInstance().renderByItem(
                stack,
                ItemDisplayContext.FIRST_PERSON_RIGHT_HAND,
                poseStack,
                buffer,
                packedLight,
                OverlayTexture.NO_OVERLAY
        );
        poseStack.popPose();
        breachChargeFoldOverride = -1.0F;

        Minecraft mc = Minecraft.getInstance();
        EntityRenderer<? super AbstractClientPlayer> renderer = mc.getEntityRenderDispatcher().getRenderer(player);
        if (!(renderer instanceof PlayerRenderer playerRenderer)) return;

        float leftX = -0.32F;
        float leftY = Mth.lerp(raise, -0.44F, 0.06F) - smoothDown * 0.24F;
        float leftZ = matZ + 0.07F;

        float rightX = Mth.lerp(armTap, 0.32F, 0.04F);
        float rightY = Mth.lerp(armTap, Mth.lerp(raise, -0.44F, 0.06F) - smoothDown * 0.24F, -0.05F);
        float rightZ = matZ + 0.07F - armClickKick;

        renderFirstPersonPlayerArm(playerRenderer, player, poseStack, buffer, packedLight, false, leftX, leftY, leftZ);
        renderFirstPersonPlayerArm(playerRenderer, player, poseStack, buffer, packedLight, true, rightX, rightY, rightZ);
    }

    private static void renderFirstPersonPlayerArm(
            PlayerRenderer playerRenderer,
            AbstractClientPlayer player,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            boolean right,
            float targetX,
            float targetY,
            float targetZ
    ) {
        float f = right ? 1.0F : -1.0F;
        // Pre-computed hand anchor after rotY(f * 28 deg) + Vanilla ItemInHandRenderer#renderPlayerArm transform:
        // base_hand = (f * 0.12, -0.51, -1.30)
        float dx = targetX - (f * 0.12F);
        float dy = targetY - (-0.51F);
        float dz = targetZ - (-1.30F);

        poseStack.pushPose();
        poseStack.translate(dx, dy, dz);
        poseStack.mulPose(Axis.YP.rotationDegrees(f * 28.0F));

        // Vanilla ItemInHandRenderer#renderPlayerArm baseline transform
        poseStack.translate(f * 0.64F, -0.60F, -0.72F);
        poseStack.mulPose(Axis.YP.rotationDegrees(f * 45.0F));
        poseStack.translate(f * -1.0F, 3.6F, 3.5F);
        poseStack.mulPose(Axis.ZP.rotationDegrees(f * 120.0F));
        poseStack.mulPose(Axis.XP.rotationDegrees(200.0F));
        poseStack.mulPose(Axis.YP.rotationDegrees(f * -135.0F));
        poseStack.translate(f * 5.6F, 0.0F, 0.0F);

        if (right) {
            playerRenderer.renderRightHand(poseStack, buffer, packedLight, player);
        } else {
            playerRenderer.renderLeftHand(poseStack, buffer, packedLight, player);
        }
        poseStack.popPose();
    }

    private static float smoothStep(float x) {
        float c = Mth.clamp(x, 0.0F, 1.0F);
        return c * c * (3.0F - 2.0F * c);
    }

    @EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
    public static final class GameEvents {
        private GameEvents() {}

        /** First-person two-handed animations with real player skin arms (Thermite unroll + Dokkaebi Logic Bomb)! */
        @SubscribeEvent
        public static void onRenderHand(RenderHandEvent event) {
            Minecraft mc = Minecraft.getInstance();
            LocalPlayer player = mc.player;
            if (player == null || DroneClientController.isLocalPiloting()) return;

            // 1. Thermite 2.5s two-handed unroll
            if (player.isUsingItem() && player.getUseItem().is(Breachable.THERMITE_ITEM.get())) {
                event.setCanceled(true);
                if (event.getHand() == player.getUsedItemHand()) {
                    lastPartialTick = event.getPartialTick();
                    renderFirstPersonThermiteUnroll(
                            player,
                            player.getUseItem(),
                            event.getPoseStack(),
                            event.getMultiBufferSource(),
                            event.getPackedLight(),
                            event.getPartialTick()
                    );
                }
                return;
            }

            // 2. Dokkaebi Signal Hacker two-handed target selection & Logic Bomb execution
            boolean usingHacker = player.isUsingItem() && player.getUseItem().is(Breachable.SIGNAL_HACKER_ITEM.get());
            long sinceSent = System.currentTimeMillis() - hackerSentAnimStartMs;
            boolean postSendHacker = !usingHacker
                    && sinceSent >= 0L && sinceSent < HACKER_POST_SEND_MS
                    && (player.getMainHandItem().is(Breachable.SIGNAL_HACKER_ITEM.get())
                    || player.getOffhandItem().is(Breachable.SIGNAL_HACKER_ITEM.get()));

            if (usingHacker || postSendHacker) {
                event.setCanceled(true);
                InteractionHand renderHand = usingHacker
                        ? player.getUsedItemHand()
                        : (player.getMainHandItem().is(Breachable.SIGNAL_HACKER_ITEM.get()) ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND);
                if (event.getHand() == renderHand) {
                    lastPartialTick = event.getPartialTick();
                    ItemStack stack = usingHacker ? player.getUseItem() : player.getItemInHand(renderHand);
                    renderFirstPersonSignalHacker(
                            player,
                            stack,
                            event.getPoseStack(),
                            event.getMultiBufferSource(),
                            event.getPackedLight(),
                            event.getPartialTick(),
                            postSendHacker
                    );
                }
                return;
            }

            // 3. Pulse Cardiac Sensor & Tactical Target Scanner (3D green-glass tablet held in front of face with both hands!)
            if (player.isUsingItem() && (player.getUseItem().is(Breachable.PULSE_SENSOR_ITEM.get())
                    || player.getUseItem().is(Breachable.TACTICAL_SCANNER_ITEM.get()))) {
                event.setCanceled(true);
                if (event.getHand() == player.getUsedItemHand()) {
                    lastPartialTick = event.getPartialTick();
                    boolean isPulse = player.getUseItem().is(Breachable.PULSE_SENSOR_ITEM.get());
                    renderFirstPersonScannerTablet(
                            player,
                            player.getUseItem(),
                            event.getPoseStack(),
                            event.getMultiBufferSource(),
                            event.getPackedLight(),
                            event.getPartialTick(),
                            isPulse
                    );
                }
                return;
            }

            // 4. R6 Steel Wall Reinforcement (two-handed heavy upward push + red locking crossbar slam!)
            if (player.isUsingItem() && player.getUseItem().is(Breachable.REINFORCEMENT_ITEM.get())) {
                event.setCanceled(true);
                if (event.getHand() == player.getUsedItemHand()) {
                    lastPartialTick = event.getPartialTick();
                    renderFirstPersonReinforcement(
                            player,
                            player.getUseItem(),
                            event.getPoseStack(),
                            event.getMultiBufferSource(),
                            event.getPackedLight(),
                            event.getPartialTick()
                    );
                }
                return;
            }

            // 5. R6 Wood Barricade & Castle Armored Panel (two-handed pull-down + corner nail-in!)
            if (player.isUsingItem() && (player.getUseItem().is(Breachable.BARRICADE_ITEM.get())
                    || player.getUseItem().is(Breachable.CASTLE_BARRICADE_ITEM.get()))) {
                event.setCanceled(true);
                if (event.getHand() == player.getUsedItemHand()) {
                    lastPartialTick = event.getPartialTick();
                    renderFirstPersonBarricade(
                            player,
                            player.getUseItem(),
                            event.getPoseStack(),
                            event.getMultiBufferSource(),
                            event.getPackedLight(),
                            event.getPartialTick()
                    );
                }
                return;
            }

            // 6. R6 Soft Breach Charge (snappy 1.5s two-handed slap, smooth & LED arm!)
            if (player.isUsingItem() && player.getUseItem().is(Breachable.BREACH_CHARGE_ITEM.get())) {
                event.setCanceled(true);
                if (event.getHand() == player.getUsedItemHand()) {
                    lastPartialTick = event.getPartialTick();
                    renderFirstPersonBreachCharge(
                            player,
                            player.getUseItem(),
                            event.getPoseStack(),
                            event.getMultiBufferSource(),
                            event.getPackedLight(),
                            event.getPartialTick()
                    );
                }
            }
        }

        /** Prevents passive chat messages from overlapping the post-round / post-match scoreboard overlay. */
        @SubscribeEvent
        public static void onRenderGuiLayerPre(RenderGuiLayerEvent.Pre event) {
            if (!event.getName().equals(VanillaGuiLayers.CHAT)) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen instanceof ChatScreen) return;

            MatchSyncPayload st = MatchClientState.getLatest();
            if (st != null && ("ROUND_END".equals(st.phase()) || "MATCH_END".equals(st.phase()))) {
                event.setCanceled(true);
            }
        }

        @SubscribeEvent
        public static void onUseItemFinish(LivingEntityUseItemEvent.Finish event) {
            if (!event.getEntity().level().isClientSide()) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && event.getEntity() == mc.player
                    && event.getItem().is(Breachable.SIGNAL_HACKER_ITEM.get())) {
                hackerSentAnimStartMs = System.currentTimeMillis();
            }
        }

        @SubscribeEvent
        public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
            if (!event.getLevel().isClientSide()) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || event.getEntity() != mc.player) return;

            if (event.getItemStack().is(Breachable.BREACH_DETONATOR_ITEM.get())) {
                detonatorAnimStartMs = System.currentTimeMillis();
            }
        }

        @SubscribeEvent
        public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
            if (!event.getLevel().isClientSide()) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || event.getEntity() != mc.player) return;

            if (event.getItemStack().is(Breachable.BREACH_DETONATOR_ITEM.get())) {
                detonatorAnimStartMs = System.currentTimeMillis();
            }
        }

        @SubscribeEvent
        public static void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
            Player player = event.getEntity();
            currentRenderingPlayer = player;
            lastPartialTick = event.getPartialTick();

            PlayerModel<AbstractClientPlayer> model = event.getRenderer().getModel();
            if (isPlayerPiloting(player)) {
                model.rightArmPose = HumanoidModel.ArmPose.CROSSBOW_HOLD;
                model.leftArmPose = HumanoidModel.ArmPose.CROSSBOW_HOLD;
            } else if (player.isUsingItem() && (player.getUseItem().is(Breachable.DEFUSER_ITEM.get())
                    || player.getUseItem().is(Breachable.THERMITE_ITEM.get())
                    || player.getUseItem().is(Breachable.SIGNAL_HACKER_ITEM.get())
                    || player.getUseItem().is(Breachable.PULSE_SENSOR_ITEM.get())
                    || player.getUseItem().is(Breachable.TACTICAL_SCANNER_ITEM.get())
                    || player.getUseItem().is(Breachable.REINFORCEMENT_ITEM.get())
                    || player.getUseItem().is(Breachable.BARRICADE_ITEM.get())
                    || player.getUseItem().is(Breachable.CASTLE_BARRICADE_ITEM.get())
                    || player.getUseItem().is(Breachable.BREACH_CHARGE_ITEM.get()))) {
                model.rightArmPose = HumanoidModel.ArmPose.CROSSBOW_HOLD;
                model.leftArmPose = HumanoidModel.ArmPose.CROSSBOW_HOLD;
            }
        }

        @SubscribeEvent
        public static void onRenderPlayerPost(RenderPlayerEvent.Post event) {
            currentRenderingPlayer = null;
        }

        /** Smoothly locks view onto the wall/doorframe while reinforcing or barricading, with physical impact jolts. */
        @SubscribeEvent
        public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
            Minecraft mc = Minecraft.getInstance();
            LocalPlayer player = mc.player;
            if (player == null) return;

            DeployLockClientState.ActiveEntry lock = DeployLockClientState.get(player.getUUID());
            if (lock == null) return;

            float targetYaw = lock.frontFace.getOpposite().toYRot();
            float p = lock.getProgress();
            float targetPitch;
            float joltPitch = 0.0F;
            float joltRoll = 0.0F;

            if (lock.mode == DeployLockPayload.MODE_REINFORCE) {
                if (p < 0.50F) {
                    // Look down at bottom of wall and follow upward as you pull the steel half-way up
                    targetPitch = Mth.lerp(smoothStep(p / 0.50F), 20.0F, -2.0F);
                    float heave = Math.abs(Mth.sin((p / 0.50F) * Mth.PI * 2.0F));
                    joltPitch = -heave * 1.4F;
                } else if (p < 0.92F) {
                    // Focus on giant red lever & lean into the downward push
                    float crank = smoothStep((p - 0.50F) / 0.42F);
                    targetPitch = Mth.lerp(crank, -4.0F, 9.0F);
                } else {
                    targetPitch = 9.0F;
                    float slam = Mth.sin(Mth.clamp((p - 0.92F) / 0.08F, 0.0F, 1.0F) * Mth.PI);
                    joltPitch = slam * 2.8F;
                    joltRoll = slam * 1.6F;
                }
            } else {
                if (p < 0.52F) {
                    // Look up at top of doorframe and follow downward as you pull the barricade down
                    targetPitch = Mth.lerp(smoothStep(p / 0.52F), -16.0F, 12.0F);
                } else {
                    targetPitch = 4.0F;
                    float strikeFloat = ((p - 0.52F) / 0.48F) * 3.0F;
                    float sub = strikeFloat - (int) strikeFloat;
                    if (sub >= 0.35F && sub <= 0.65F) {
                        float hit = Mth.sin(((sub - 0.35F) / 0.30F) * Mth.PI);
                        joltPitch = -hit * 2.1F;
                        joltRoll = hit * 1.5F;
                    }
                }
            }

            float curYaw = event.getYaw();
            float yawDiff = Mth.wrapDegrees(targetYaw - curYaw);
            event.setYaw(curYaw + yawDiff * 0.45F + joltRoll * 0.35F);
            event.setPitch(Mth.lerp(0.45F, event.getPitch(), targetPitch) + joltPitch);
            event.setRoll(event.getRoll() + joltRoll);
        }

        /**
         * Renders the FULL-SCALE 3D Steel Reinforcement Wall + Giant Red Lever and 3D Barricade
         * FLUSH ON THE ACTUAL WALL / DOORFRAME in world space (100% Iris-shader-safe!).
         */
        @SubscribeEvent
        public static void onRenderLevelStage(RenderLevelStageEvent event) {
            if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
            var entries = DeployLockClientState.getAll();
            if (entries.isEmpty()) return;

            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) return;

            Vec3 camPos = event.getCamera().getPosition();
            PoseStack ps = event.getPoseStack();
            MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();

            ps.pushPose();
            ps.translate(-camPos.x, -camPos.y, -camPos.z);
            Matrix4f mat = ps.last().pose();
            int light = net.minecraft.client.renderer.LightTexture.FULL_BRIGHT;

            for (DeployLockClientState.ActiveEntry entry : entries) {
                float p = entry.getProgress();
                if (entry.mode == DeployLockPayload.MODE_REINFORCE) {
                    R6DeployAnimHelper.renderWorldReinforcement(
                            ps, buffer,
                            entry.minX, entry.minY, entry.minZ,
                            entry.maxX, entry.maxY, entry.maxZ,
                            entry.frontFace, p
                    );
                    buffer.endBatch(net.minecraft.client.renderer.RenderType.entityCutoutNoCull(R6DeployAnimHelper.SOLID_TEX));
                } else if (entry.mode == DeployLockPayload.MODE_BARRICADE_WOOD || entry.mode == DeployLockPayload.MODE_BARRICADE_CASTLE) {
                    renderWorldBarricadeCurtain(buffer, mat, entry, p, light);
                }
            }

            ps.popPose();
        }

        private static void renderWorldReinforcementWall(
                MultiBufferSource.BufferSource buffer,
                Matrix4f mat,
                DeployLockClientState.ActiveEntry e,
                float p,
                int light
        ) {
            VertexConsumer vc = buffer.getBuffer(net.minecraft.client.renderer.RenderType.entityCutoutNoCull(ReinforcementModel.TEXTURE));

            // 1. Height fraction: 0..50% pulled up from bottom by hand; 50..100% driven up by the giant red lever!
            float wallFrac;
            float leverAngleDeg;
            if (p <= 0.50F) {
                wallFrac = Mth.lerp(smoothStep(p / 0.50F), 0.08F, 0.50F);
                leverAngleDeg = 0.0F;
            } else if (p <= 0.58F) {
                wallFrac = 0.50F;
                leverAngleDeg = Mth.lerp(smoothStep((p - 0.50F) / 0.08F), 0.0F, 56.0F);
            } else if (p <= 0.92F) {
                float crank = smoothStep((p - 0.58F) / 0.34F);
                wallFrac = Mth.lerp(crank, 0.50F, 1.00F);
                leverAngleDeg = Mth.lerp(crank, 56.0F, 4.0F);
            } else {
                wallFrac = 1.00F;
                leverAngleDeg = 0.0F;
            }

            double fullH = (e.maxY - e.minY + 1.0);
            double topY = e.minY + fullH * wallFrac;
            double botY = e.minY;

            // Outward normal toward operator
            Direction dir = e.frontFace;
            float nx = dir.getStepX();
            float nz = dir.getStepZ();
            double proud = 0.032;

            double x0 = e.minX + 0.01;
            double x1 = e.maxX + 0.99;
            double z0 = e.minZ + 0.01;
            double z1 = e.maxZ + 0.99;
            if (dir == Direction.NORTH) { z0 = z1 = e.minZ - proud; }
            else if (dir == Direction.SOUTH) { z0 = z1 = e.maxZ + 1.0 + proud; }
            else if (dir == Direction.WEST) { x0 = x1 = e.minX - proud; }
            else if (dir == Direction.EAST) { x0 = x1 = e.maxX + 1.0 + proud; }

            // Corrugated steel panel quad flush on the wall (u: [2..16]/64, v: [2..14]/32)
            float u0 = 2.0F / 64.0F, u1 = 16.0F / 64.0F;
            float v0 = 2.0F / 32.0F, v1 = 14.0F / 32.0F;
            emitWallQuad(vc, mat, dir, x0, botY, z0, x1, topY, z1, u0, v0, u1, v1, nx, nz, light);

            // Top steel edge rail along the rising top edge
            float ru0 = 36.0F / 64.0F, ru1 = 38.0F / 64.0F;
            float rv0 = 2.0F / 32.0F, rv1 = 14.0F / 32.0F;
            emitWallQuad(vc, mat, dir, x0, Math.max(botY, topY - 0.12), z0 + nz * 0.015, x1, topY, z1 + nz * 0.015,
                    ru0, rv0, ru1, rv1, nx, nz, light);

            // 2. GIANT HORIZONTAL RED LEVER BAR + PIVOT ARMS (centered vertically on the steel wall)
            double hingeY = e.minY + fullH * 0.48;
            double leverReach = 0.05 + Math.sin(Math.toRadians(leverAngleDeg)) * 0.42;
            double leverDrop = Math.sin(Math.toRadians(leverAngleDeg)) * 0.16;
            double barHalfH = 0.085;
            double barY0 = hingeY + leverDrop - barHalfH;
            double barY1 = hingeY + leverDrop + barHalfH;

            double lx0 = e.minX + 0.14;
            double lx1 = e.maxX + 0.86;
            double lz0 = e.minZ + 0.14;
            double lz1 = e.maxZ + 0.86;
            if (dir == Direction.NORTH) { lz0 = lz1 = e.minZ - proud - leverReach; }
            else if (dir == Direction.SOUTH) { lz0 = lz1 = e.maxZ + 1.0 + proud + leverReach; }
            else if (dir == Direction.WEST) { lx0 = lx1 = e.minX - proud - leverReach; }
            else if (dir == Direction.EAST) { lx0 = lx1 = e.maxX + 1.0 + proud + leverReach; }

            // Red steel crossbar front face (u: [2..14]/64, v: [18..20]/32)
            emitWallQuad(vc, mat, dir, lx0, barY0, lz0, lx1, barY1, lz1,
                    2.0F / 64.0F, 18.0F / 32.0F, 14.0F / 64.0F, 20.0F / 32.0F, nx, nz, light);

            // Left & right steel pivot arms connecting the red lever back to the steel wall!
            if (leverReach > 0.07) {
                emitLeverArms(vc, mat, dir, e, hingeY, barY0, barY1, proud, leverReach, nx, nz, light);
            }

            buffer.endBatch(net.minecraft.client.renderer.RenderType.entityCutoutNoCull(ReinforcementModel.TEXTURE));
        }

        private static void emitLeverArms(
                VertexConsumer vc, Matrix4f mat, Direction dir,
                DeployLockClientState.ActiveEntry e,
                double hingeY, double barY0, double barY1,
                double proud, double reach, float nx, float nz, int light
        ) {
            float u0 = 36.0F / 64.0F, u1 = 38.0F / 64.0F;
            float v0 = 2.0F / 32.0F, v1 = 14.0F / 32.0F;
            double yA0 = hingeY - 0.06, yA1 = hingeY + 0.06;

            if (dir == Direction.NORTH || dir == Direction.SOUTH) {
                double zWall = (dir == Direction.NORTH) ? (e.minZ - proud) : (e.maxZ + 1.0 + proud);
                double zBar = zWall + nz * reach;
                for (double ax : new double[]{e.minX + 0.24, e.maxX + 0.76}) {
                    vc.addVertex(mat, (float) ax, (float) yA0, (float) zWall).setColor(255, 255, 255, 255).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(1, 0, 0);
                    vc.addVertex(mat, (float) ax, (float) barY0, (float) zBar).setColor(255, 255, 255, 255).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(1, 0, 0);
                    vc.addVertex(mat, (float) ax, (float) barY1, (float) zBar).setColor(255, 255, 255, 255).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(1, 0, 0);
                    vc.addVertex(mat, (float) ax, (float) yA1, (float) zWall).setColor(255, 255, 255, 255).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(1, 0, 0);
                }
            } else {
                double xWall = (dir == Direction.WEST) ? (e.minX - proud) : (e.maxX + 1.0 + proud);
                double xBar = xWall + nx * reach;
                for (double az : new double[]{e.minZ + 0.24, e.maxZ + 0.76}) {
                    vc.addVertex(mat, (float) xWall, (float) yA0, (float) az).setColor(255, 255, 255, 255).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 0, 1);
                    vc.addVertex(mat, (float) xBar, (float) barY0, (float) az).setColor(255, 255, 255, 255).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 0, 1);
                    vc.addVertex(mat, (float) xBar, (float) barY1, (float) az).setColor(255, 255, 255, 255).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 0, 1);
                    vc.addVertex(mat, (float) xWall, (float) yA1, (float) az).setColor(255, 255, 255, 255).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 0, 1);
                }
            }
        }

        private static void renderWorldBarricadeCurtain(
                MultiBufferSource.BufferSource buffer,
                Matrix4f mat,
                DeployLockClientState.ActiveEntry e,
                float p,
                int light
        ) {
            boolean castle = (e.mode == DeployLockPayload.MODE_BARRICADE_CASTLE);
            ResourceLocation tex = castle ? BarricadeModel.CASTLE_TEXTURE : BarricadeModel.WOOD_TEXTURE;
            VertexConsumer vc = buffer.getBuffer(net.minecraft.client.renderer.RenderType.entityCutoutNoCull(tex));

            // 0..52%: pull curtain DOWN from top of doorframe to floor; 52..100%: 3 R6 slams into frame!
            float pullFrac = (p <= 0.52F) ? Mth.lerp(smoothStep(p / 0.52F), 0.12F, 1.00F) : 1.00F;
            float slamJolt = 0.0F;
            if (p > 0.52F) {
                float strikeFloat = ((p - 0.52F) / 0.48F) * 3.0F;
                float sub = strikeFloat - (int) strikeFloat;
                if (sub >= 0.35F && sub <= 0.65F) {
                    slamJolt = Mth.sin(((sub - 0.35F) / 0.30F) * Mth.PI) * 0.032F;
                }
            }

            double fullH = (e.maxY - e.minY + 1.0);
            double topY = e.maxY + 1.0;
            double botY = topY - fullH * pullFrac;

            Direction dir = e.frontFace;
            float nx = dir.getStepX();
            float nz = dir.getStepZ();
            // Centered in the doorway opening, slightly proud toward the operator so it overlays cleanly
            double planeOffset = 0.46 - slamJolt;

            double x0 = e.minX + 0.01;
            double x1 = e.maxX + 0.99;
            double z0 = e.minZ + 0.01;
            double z1 = e.maxZ + 0.99;
            if (dir == Direction.NORTH) { z0 = z1 = e.minZ + (1.0 - planeOffset); }
            else if (dir == Direction.SOUTH) { z0 = z1 = e.minZ + planeOffset; }
            else if (dir == Direction.WEST) { x0 = x1 = e.minX + (1.0 - planeOffset); }
            else if (dir == Direction.EAST) { x0 = x1 = e.minX + planeOffset; }

            // Upper half + lower half yellow-X wood / Castle Kevlar UV
            float u0 = 2.0F / 64.0F, u1 = 16.0F / 64.0F;
            if (pullFrac <= 0.52F) {
                emitWallQuad(vc, mat, dir, x0, botY, z0, x1, topY, z1,
                        u0, 2.0F / 32.0F, u1, 8.0F / 32.0F, nx, nz, light);
            } else {
                double midY = topY - fullH * 0.50;
                emitWallQuad(vc, mat, dir, x0, midY, z0, x1, topY, z1,
                        u0, 2.0F / 32.0F, u1, 8.0F / 32.0F, nx, nz, light);
                emitWallQuad(vc, mat, dir, x0, botY, z0, x1, midY, z1,
                        u0, 12.0F / 32.0F, u1, 18.0F / 32.0F, nx, nz, light);
            }

            buffer.endBatch(net.minecraft.client.renderer.RenderType.entityCutoutNoCull(tex));
        }

        private static void emitWallQuad(
                VertexConsumer vc, Matrix4f mat, Direction dir,
                double x0, double y0, double z0,
                double x1, double y1, double z1,
                float u0, float v0, float u1, float v1,
                float nx, float nz, int light
        ) {
            if (dir == Direction.NORTH) {
                vc.addVertex(mat, (float) x1, (float) y0, (float) z0).setColor(255, 255, 255, 255).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, nz);
                vc.addVertex(mat, (float) x0, (float) y0, (float) z0).setColor(255, 255, 255, 255).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, nz);
                vc.addVertex(mat, (float) x0, (float) y1, (float) z0).setColor(255, 255, 255, 255).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, nz);
                vc.addVertex(mat, (float) x1, (float) y1, (float) z0).setColor(255, 255, 255, 255).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, nz);
            } else if (dir == Direction.SOUTH) {
                vc.addVertex(mat, (float) x0, (float) y0, (float) z0).setColor(255, 255, 255, 255).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, nz);
                vc.addVertex(mat, (float) x1, (float) y0, (float) z0).setColor(255, 255, 255, 255).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, nz);
                vc.addVertex(mat, (float) x1, (float) y1, (float) z0).setColor(255, 255, 255, 255).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, nz);
                vc.addVertex(mat, (float) x0, (float) y1, (float) z0).setColor(255, 255, 255, 255).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, nz);
            } else if (dir == Direction.WEST) {
                vc.addVertex(mat, (float) x0, (float) y0, (float) z0).setColor(255, 255, 255, 255).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, nz);
                vc.addVertex(mat, (float) x0, (float) y0, (float) z1).setColor(255, 255, 255, 255).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, nz);
                vc.addVertex(mat, (float) x0, (float) y1, (float) z1).setColor(255, 255, 255, 255).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, nz);
                vc.addVertex(mat, (float) x0, (float) y1, (float) z0).setColor(255, 255, 255, 255).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, nz);
            } else if (dir == Direction.EAST) {
                vc.addVertex(mat, (float) x0, (float) y0, (float) z1).setColor(255, 255, 255, 255).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, nz);
                vc.addVertex(mat, (float) x0, (float) y0, (float) z0).setColor(255, 255, 255, 255).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, nz);
                vc.addVertex(mat, (float) x0, (float) y1, (float) z0).setColor(255, 255, 255, 255).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, nz);
                vc.addVertex(mat, (float) x0, (float) y1, (float) z1).setColor(255, 255, 255, 255).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, nz);
            }
        }


        @SubscribeEvent
        public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
            DronePilotsClientState.clear();
            DeployLockClientState.clear();
            currentRenderingPlayer = null;
            detonatorAnimStartMs = 0L;
            hackerSentAnimStartMs = 0L;
            activeThermiteFoldOverride = -1.0F;
            activeHackerScreenFrame = -1;
            pulseOpenOverride = -1.0F;
            scannerActiveRender = false;
            reinforceLockOverride = -1.0F;
            barricadeUnrollOverride = -1.0F;
            breachChargeFoldOverride = -1.0F;
        }
    }
}
