package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.util.Mth;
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
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.Nullable;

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

    @SubscribeEvent
    public static void registerLayerDefinitions(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(DefuserModel.LAYER_LOCATION, DefuserModel::createBodyLayer);
        event.registerLayerDefinition(ThermiteModel.LAYER_LOCATION, ThermiteModel::createBodyLayer);
        event.registerLayerDefinition(SignalHackerModel.LAYER_LOCATION, SignalHackerModel::createBodyLayer);
        event.registerLayerDefinition(PulseSensorModel.LAYER_LOCATION, PulseSensorModel::createBodyLayer);
        event.registerLayerDefinition(TacticalScannerModel.LAYER_LOCATION, TacticalScannerModel::createBodyLayer);
        DefuserItemRenderer.invalidateModel();
        ThermiteItemRenderer.invalidateModel();
        SignalHackerItemRenderer.invalidateModel();
        PulseSensorItemRenderer.invalidateModel();
        TacticalScannerItemRenderer.invalidateModel();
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
                    || player.getUseItem().is(Breachable.TACTICAL_SCANNER_ITEM.get()))) {
                model.rightArmPose = HumanoidModel.ArmPose.CROSSBOW_HOLD;
                model.leftArmPose = HumanoidModel.ArmPose.CROSSBOW_HOLD;
            }
        }

        @SubscribeEvent
        public static void onRenderPlayerPost(RenderPlayerEvent.Post event) {
            currentRenderingPlayer = null;
        }

        @SubscribeEvent
        public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
            DronePilotsClientState.clear();
            currentRenderingPlayer = null;
            detonatorAnimStartMs = 0L;
            hackerSentAnimStartMs = 0L;
            activeThermiteFoldOverride = -1.0F;
            activeHackerScreenFrame = -1;
            pulseOpenOverride = -1.0F;
            scannerActiveRender = false;
        }
    }
}
