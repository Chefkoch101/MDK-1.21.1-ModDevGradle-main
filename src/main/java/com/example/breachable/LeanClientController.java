package com.example.breachable;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mixin-backed Client Controller for R6-style Q/E tactical leaning:
 * - Registers rebindable Q (Lean Left) & E (Lean Right) KeyMappings with smart weapon-only guard
 * - Drives LeanCameraMixin (exact camera peek inside Camera.setup TAIL) + 1st-person camera roll
 * - Drives LeanHumanoidModelMixin (natural waist-pivoted upper-body tilt with planted straight legs!)
 * - Syncs client-side player AABB hitboxes (F3+B & local raycasts) with server leaning hitboxes
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class LeanClientController {
    public static final KeyMapping KEY_LEAN_LEFT = new KeyMapping(
            "key.breachable.lean_left",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_Q,
            "key.categories.breachable"
    );
    public static final KeyMapping KEY_LEAN_RIGHT = new KeyMapping(
            "key.breachable.lean_right",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_E,
            "key.categories.breachable"
    );

    private static final Map<Class<?>, Boolean> WEAPON_CLASS_CACHE = new ConcurrentHashMap<>();
    private static final Set<UUID> SHIFTED_CLIENT_BOX = new HashSet<>();

    private static int localTargetLean = 0;
    private static boolean prevLeftDown = false;
    private static boolean prevRightDown = false;
    private static long lastFrameNs = 0L;
    private static int firstPersonHandRenderDepth = 0;
    private static float lastCameraWallScale = 0.0f;
    private static Vec3 smoothedCameraOffset = Vec3.ZERO;

    public static void enterFirstPersonHandRender() {
        firstPersonHandRenderDepth++;
    }

    public static void exitFirstPersonHandRender() {
        if (firstPersonHandRenderDepth > 0) {
            firstPersonHandRenderDepth--;
        }
    }

    public static boolean isFirstPersonHandRender() {
        return firstPersonHandRenderDepth > 0;
    }

    public static boolean isLocalReloading(LocalPlayer player) {
        return BreachSniperClientController.isReloading() || LeanManager.isEntityReloadingTacz(player);
    }

    public static void cancelLocalLeanNow() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player != null && localTargetLean != 0) {
            applyLocalTarget(player, 0);
        } else {
            localTargetLean = 0;
        }
    }

    private LeanClientController() {}

    @EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModEvents {
        private ModEvents() {}

        @SubscribeEvent
        public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
            event.register(KEY_LEAN_LEFT);
            event.register(KEY_LEAN_RIGHT);
        }
    }

    public static float getLocalLeanFraction() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return 0.0f;
        return LeanClientState.getSmoothed(mc.player.getUUID());
    }

    public static boolean isHoldingLeanableWeapon(Player player) {
        ItemStack main = player.getMainHandItem();
        if (main.isEmpty()) return false;
        Item item = main.getItem();
        return WEAPON_CLASS_CACHE.computeIfAbsent(item.getClass(), cls -> {
            if (BreachSniperItem.class.isAssignableFrom(cls)) return true;
            if (ProjectileWeaponItem.class.isAssignableFrom(cls)) return true;
            String name = cls.getName();
            if (name.startsWith("com.tacz.") || name.contains("superbwarfare")) {
                try {
                    cls.getMethod("getGunId", ItemStack.class);
                    return true;
                } catch (NoSuchMethodException ignored) {}
                return name.toLowerCase().contains("gun");
            }
            return false;
        });
    }

    private static boolean canLocalLean(LocalPlayer player) {
        if (!Wave8Config.LEAN_ENABLED.get()) return false;
        if (!player.isAlive() || player.isSpectator() || player.isSleeping() || player.isPassenger()) return false;
        if (DroneClientController.isLocalPiloting()) return false;
        if (DeployLockClientState.get(player.getUUID()) != null) return false;
        if (Wave8Config.LEAN_ONLY_WITH_WEAPON.get() && !isHoldingLeanableWeapon(player)) return false;
        return true;
    }

    private static boolean isKeyCurrentlyDown(Minecraft mc, KeyMapping mapping) {
        if (mapping.isUnbound()) return false;
        InputConstants.Key key = mapping.getKey();
        long win = mc.getWindow().getWindow();
        if (key.getType() == InputConstants.Type.KEYSYM) {
            return InputConstants.isKeyDown(win, key.getValue());
        } else if (key.getType() == InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(win, key.getValue()) == GLFW.GLFW_PRESS;
        }
        return false;
    }

    private static void suppressConflictingVanillaKey(Minecraft mc, KeyMapping leanKey) {
        if (leanKey.isUnbound()) return;
        InputConstants.Key k = leanKey.getKey();
        if (mc.options.keyDrop.getKey().equals(k)) {
            while (mc.options.keyDrop.consumeClick()) {}
            KeyMapping.set(k, false);
        }
        if (mc.options.keyInventory.getKey().equals(k)) {
            while (mc.options.keyInventory.consumeClick()) {}
            KeyMapping.set(k, false);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onClientTickPre(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;

        if (mc.screen != null) {
            prevLeftDown = false;
            prevRightDown = false;
            return;
        }

        boolean allowed = canLocalLean(player);
        if (!allowed) {
            if (localTargetLean != 0) {
                applyLocalTarget(player, 0);
            }
            prevLeftDown = false;
            prevRightDown = false;
            return;
        }

        boolean leftDown = isKeyCurrentlyDown(mc, KEY_LEAN_LEFT);
        boolean rightDown = isKeyCurrentlyDown(mc, KEY_LEAN_RIGHT);
        if (leftDown) suppressConflictingVanillaKey(mc, KEY_LEAN_LEFT);
        if (rightDown) suppressConflictingVanillaKey(mc, KEY_LEAN_RIGHT);
        while (KEY_LEAN_LEFT.consumeClick()) {}
        while (KEY_LEAN_RIGHT.consumeClick()) {}

        int desired = localTargetLean;
        if (Wave8Config.LEAN_CANCEL_ON_SPRINT.get() && player.isSprinting()) {
            desired = 0;
        } else if (Wave8Config.LEAN_CANCEL_ON_RELOAD.get() && isLocalReloading(player)) {
            desired = 0;
        } else if (Wave8Config.LEAN_TOGGLE_MODE.get()) {
            boolean leftEdge = leftDown && !prevLeftDown;
            boolean rightEdge = rightDown && !prevRightDown;
            if (leftEdge) {
                desired = (localTargetLean == -1) ? 0 : -1;
            } else if (rightEdge) {
                desired = (localTargetLean == 1) ? 0 : 1;
            }
        } else {
            if (leftDown && !rightDown) desired = -1;
            else if (rightDown && !leftDown) desired = 1;
            else desired = 0;
        }

        prevLeftDown = leftDown;
        prevRightDown = rightDown;

        if (desired != localTargetLean) {
            applyLocalTarget(player, desired);
        }
    }

    /** Keeps client-side hitboxes (including F3+B view & client raycasts) in sync with server leaning hitboxes. */
    @SubscribeEvent
    public static void onClientTickPost(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        boolean shiftBox = Wave8Config.LEAN_ENABLED.get() && !Wave8Config.DYN_HITBOX_ENABLED.get() && Wave8Config.LEAN_SHIFT_HITBOX.get();

        for (Player p : mc.level.players()) {
            UUID id = p.getUUID();
            float lean = LeanClientState.getSmoothed(id);
            if (!shiftBox || Math.abs(lean) < 0.01f || !p.isAlive() || p.isSpectator()
                    || p.isSleeping() || p.isPassenger()) {
                if (SHIFTED_CLIENT_BOX.remove(id)) {
                    LeanManager.restoreBaseBoundingBox(p);
                }
                continue;
            }
            if (LeanManager.applyLeaningBoundingBox(p, lean)) {
                SHIFTED_CLIENT_BOX.add(id);
            } else if (SHIFTED_CLIENT_BOX.remove(id)) {
                LeanManager.restoreBaseBoundingBox(p);
            }
        }
    }

    private static void applyLocalTarget(LocalPlayer player, int desired) {
        localTargetLean = desired;
        LeanClientState.setLocalImmediate(player.getUUID(), desired);
        PacketDistributor.sendToServer(new LeanActionPayload(desired));
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        localTargetLean = 0;
        prevLeftDown = false;
        prevRightDown = false;
        SHIFTED_CLIENT_BOX.clear();
        firstPersonHandRenderDepth = 0;
        lastCameraWallScale = 0.0f;
        smoothedCameraOffset = Vec3.ZERO;
        LeanClientState.clear();
    }

    /**
     * Called directly from LeanCameraMixin at Camera.setup() TAIL!
     * Advances frame smoothing and returns the wall-safe shifted 1st-person camera position.
     */
    @Nullable
    public static Vec3 computeShiftedCameraPosition(Entity entity, float camYawDeg, Vec3 currentPos, float partialTick) {
        long nowNs = System.nanoTime();
        float dt = (lastFrameNs == 0L) ? 0.016f : Mth.clamp((nowNs - lastFrameNs) / 1_000_000_000.0f, 0.001f, 0.06f);
        lastFrameNs = nowNs;

        if (!Wave8Config.LEAN_ENABLED.get()) {
            lastCameraWallScale = 0.0f;
            smoothedCameraOffset = Vec3.ZERO;
            return null;
        }
        LeanClientState.stepSmoothing(dt, Wave8Config.LEAN_SPEED.get().floatValue());

        if (!(entity instanceof Player player)
                || !player.isAlive() || player.isSpectator() || player.isSleeping() || player.isPassenger()
                || DroneClientController.isLocalPiloting()) {
            lastCameraWallScale = 0.0f;
            smoothedCameraOffset = Vec3.ZERO;
            return null;
        }

        float lean = LeanClientState.getSmoothed(player.getUUID());
        if (Math.abs(lean) < 0.002f) {
            lastCameraWallScale = 0.0f;
            smoothedCameraOffset = Vec3.ZERO;
            return null;
        }

        Vec3 targetOffset = LeanManager.computeSafeLeanOffsetFromOrigin(player, camYawDeg, lean, currentPos);

        // Smooth camera offset & roll transitions so brushing corners or turning near walls never snaps abruptly,
        // while hard-clamping immediately if the intermediate point would touch any wall or thin barricade!
        float smoothAlpha = 1.0f - (float) Math.exp(-22.0f * dt);
        Vec3 blended = new Vec3(
                Mth.lerp(smoothAlpha, smoothedCameraOffset.x, targetOffset.x),
                Mth.lerp(smoothAlpha, smoothedCameraOffset.y, targetOffset.y),
                Mth.lerp(smoothAlpha, smoothedCameraOffset.z, targetOffset.z)
        );
        if (blended.lengthSqr() > 1.0E-6 && LeanManager.isLeanCameraPointSafe(player, currentPos, currentPos.add(blended))) {
            smoothedCameraOffset = blended;
        } else {
            smoothedCameraOffset = targetOffset;
        }

        double maxOff = Math.max(0.05, Wave8Config.LEAN_MAX_OFFSET_BLOCKS.get());
        double actualHoriz = Math.hypot(smoothedCameraOffset.x, smoothedCameraOffset.z);
        float targetWallScale = Mth.clamp((float) (actualHoriz / (Math.abs(lean) * maxOff)), 0.0f, 1.0f);
        lastCameraWallScale = Mth.lerp(smoothAlpha, lastCameraWallScale, targetWallScale);
        if (targetWallScale <= 0.005f && lastCameraWallScale < 0.015f) {
            lastCameraWallScale = 0.0f;
        }

        if (smoothedCameraOffset.lengthSqr() <= 1.0E-6) return null;
        return currentPos.add(smoothedCameraOffset);
    }

    /** Applies crisp first-person roll tilt (strictly 0 deg when blocked against a barricade/wall) while keeping F5 level. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!Wave8Config.LEAN_ENABLED.get()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.getCameraEntity() != player || DroneClientController.isLocalPiloting()) return;
        if (!mc.options.getCameraType().isFirstPerson()) return;

        float lean = LeanClientState.getSmoothed(player.getUUID());
        if (Math.abs(lean) < 0.002f) return;

        // Strictly 0 deg roll when camera lean is blocked against a thin barricade or wall so frustum corners never tilt into it!
        if (lastCameraWallScale <= 0.01f) return;
        float maxRoll = Wave8Config.LEAN_MAX_ROLL_DEGREES.get().floatValue();
        float effectiveRoll = lean * maxRoll * lastCameraWallScale;
        event.setRoll(event.getRoll() + effectiveRoll);
    }

    /**
     * Called directly from LeanHumanoidModelMixin at HumanoidModel.setupAnim() TAIL.
     * Pivots ONLY the upper body (head, torso, left & right arms) smoothly around the waist
     * while leaving both legs straight and planted — PlayerModel automatically copies this to hat/jacket/sleeves!
     */
    public static void applyUpperBodyModelLean(
            Player player,
            ModelPart head,
            ModelPart body,
            ModelPart rightArm,
            ModelPart leftArm
    ) {
        if (!Wave8Config.LEAN_ENABLED.get()) return;
        if (!player.isAlive() || player.isSpectator() || player.isSleeping() || player.isPassenger()) return;

        float lean = LeanClientState.getSmoothed(player.getUUID());
        if (Math.abs(lean) < 0.005f) return;

        // Match visual lean angle cleanly to actual wall-safe peek clearance
        Vec3 offset = LeanManager.computeSafeLeanOffset(player, player.getYRot(), lean, 1.0f);
        double maxOff = Math.max(0.05, Wave8Config.LEAN_MAX_OFFSET_BLOCKS.get());
        double actualHoriz = Math.hypot(offset.x, offset.z);
        float wallScale = Mth.clamp((float) (actualHoriz / (Math.abs(lean) * maxOff)), 0.0f, 1.0f);
        float effLean = lean * wallScale;
        if (Math.abs(effLean) < 0.005f) return;

        // In HumanoidModel local coordinates: -X = Player's RIGHT, +X = Player's LEFT, +Y = DOWN.
        // Rotating by zRot = -effLean * 22 deg tilts upper body RIGHT (-X) when effLean > 0 (E)
        // and LEFT (+X) when effLean < 0 (Q), with ZERO waist gap!
        float zRotRad = -effLean * (22.0F * Mth.DEG_TO_RAD);
        float waistY = 12.0F + body.y;

        pivotPartAroundWaist(head, waistY, zRotRad);
        pivotPartAroundWaist(body, waistY, zRotRad);
        pivotPartAroundWaist(rightArm, waistY, zRotRad);
        pivotPartAroundWaist(leftArm, waistY, zRotRad);
    }

    private static void pivotPartAroundWaist(ModelPart part, float waistY, float zRotRad) {
        float rx = part.x;
        float ry = part.y - waistY;
        float c = Mth.cos(zRotRad);
        float s = Mth.sin(zRotRad);
        part.x = rx * c - ry * s;
        part.y = rx * s + ry * c + waistY;
        part.zRot += zRotRad;
    }

    /** Subtle tactical lean chevron indicator near crosshair while leaning. */
    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!Wave8Config.LEAN_ENABLED.get() || !Wave8Config.LEAN_SHOW_HUD_INDICATOR.get()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.player.isSpectator()) return;
        float lean = LeanClientState.getSmoothed(mc.player.getUUID());
        if (Math.abs(lean) < 0.15f) return;

        GuiGraphics gg = event.getGuiGraphics();
        int cx = gg.guiWidth() / 2;
        int cy = gg.guiHeight() / 2;
        int alpha = Mth.clamp(Math.round(Math.abs(lean) * 0xCC), 0x30, 0xCC) << 24;
        int col = alpha | 0x33EEFF;
        if (lean < 0) {
            gg.drawString(mc.font, "◀", cx - 22, cy - 4, col, false);
        } else {
            gg.drawString(mc.font, "▶", cx + 16, cy - 4, col, false);
        }
    }
}
