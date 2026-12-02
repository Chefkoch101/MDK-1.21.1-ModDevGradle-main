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

    @Nullable
    private static Player currentRenderingPlayer = null;
    private static float lastPartialTick = 0.0F;
    private static float lastThermiteEquip = 0.0F;
    private static float activeThermiteFoldOverride = -1.0F;
    private static boolean activeThermiteLedOverride = false;
    private static long detonatorAnimStartMs = 0L;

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

    @SubscribeEvent
    public static void registerLayerDefinitions(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(DefuserModel.LAYER_LOCATION, DefuserModel::createBodyLayer);
        event.registerLayerDefinition(ThermiteModel.LAYER_LOCATION, ThermiteModel::createBodyLayer);
        DefuserItemRenderer.invalidateModel();
        ThermiteItemRenderer.invalidateModel();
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

        /** First-person 2.5s R6 Thermite unroll animation with BOTH real player hands! */
        @SubscribeEvent
        public static void onRenderHand(RenderHandEvent event) {
            Minecraft mc = Minecraft.getInstance();
            LocalPlayer player = mc.player;
            if (player == null || DroneClientController.isLocalPiloting()) return;
            if (!player.isUsingItem() || !player.getUseItem().is(Breachable.THERMITE_ITEM.get())) return;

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
                    || player.getUseItem().is(Breachable.THERMITE_ITEM.get()))) {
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
            activeThermiteFoldOverride = -1.0F;
        }
    }
}
