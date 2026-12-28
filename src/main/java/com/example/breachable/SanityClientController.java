package com.example.breachable;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Client-side Sanity symptoms & custom Blockbench TaCZ fumble player:
 * 1. Subtle, realistic hand & camera micro-tremor ONLY while reloading at low Sanity (zero seizure/bone glitching).
 * 2. Automatically detects and plays custom Blockbench fumble animations inside any TaCZ gunpack:
 *      - reload_tactical_fumble / reload_empty_fumble (and *_xmag_*_fumble)
 *      - reload_tactical_drop / reload_empty_drop (optional at very low Sanity)
 *    Automatically reads the custom clip's exact duration and syncs the extra reload time to the server.
 * 3. True per-single-keypress 1-in-N control inversion (A<->D, W<->S, Space<->Shift, LMB<->RMB) that
 *    clears immediately upon releasing that single key.
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class SanityClientController {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Random RNG = new Random();

    // Per-single-keypress inversion tracking (clears immediately on release)
    private static int invertedStrafeKey = -1;
    private static long invertedStrafeMaxUntilMs = 0L;
    private static int invertedForwardKey = -1;
    private static long invertedForwardMaxUntilMs = 0L;
    private static int invertedJumpSneakKey = -1;
    private static long invertedJumpSneakMaxUntilMs = 0L;

    private static int invertedMouseOrigBtn = -1;
    private static int invertedMouseSwappedBtn = -1;
    private static int hallucinationCooldownTicks = 120;

    // Cached TaCZ 1.2.0 reflection handles
    private static boolean taczReflectionInitialized = false;
    private static boolean taczReflectionAvailable = false;
    private static Method timelessGetGunDisplay;
    private static Method displayGetStateMachine;
    private static Method asmGetAnimationController;
    private static Field ctrlCurrentRunnersField;
    private static Field ctrlPrototypesField;
    private static Method ctrlContainPrototype;
    private static Method ctrlRunAnimation;
    private static Object playOnceStopEnum;
    private static Method runnerGetAnimation;
    private static Method runnerIsRunning;
    private static Method runnerIsTransitioning;
    private static Method runnerGetProgressNs;
    private static Method runnerSetProgressNs;
    private static Field animNameField;
    private static Method animGetMaxEndTimeS;
    private static Method iGunOperatorFromLiving;
    private static Method iGunOperatorGetSynReloadState;
    private static Method reloadStateGetStateType;
    private static Method stateTypeIsReloading;

    private SanityClientController() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        SanityClientState.clear();
        clearInversions();
    }

    private static void clearInversions() {
        if (invertedMouseSwappedBtn != -1) {
            KeyMapping.set(InputConstants.Type.MOUSE.getOrCreate(invertedMouseSwappedBtn), false);
        }
        invertedStrafeKey = -1;
        invertedStrafeMaxUntilMs = 0L;
        invertedForwardKey = -1;
        invertedForwardMaxUntilMs = 0L;
        invertedJumpSneakKey = -1;
        invertedJumpSneakMaxUntilMs = 0L;
        invertedMouseOrigBtn = -1;
        invertedMouseSwappedBtn = -1;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !SanityClientState.isEnabled()) {
            clearInversions();
            return;
        }

        // 1. Check if a custom Blockbench fumble clip should replace the active TaCZ reload animation
        int pendingType = SanityClientState.getPendingFumbleType();
        if (pendingType != SanityClientState.FUMBLE_NONE) {
            ItemStack main = player.getMainHandItem();
            if (!main.isEmpty()) {
                boolean preview = SanityClientState.isPendingPreviewCommand();
                if (tryPlayCustomFumbleAnimation(player, main, pendingType, preview)) {
                    SanityClientState.clearPendingFumble();
                } else if (preview) {
                    // Preview command finished reporting missing clip name; clear immediately
                    SanityClientState.clearPendingFumble();
                }
            }
        }

        // 2. Occasional phantom audio hallucinations in panic / critical states (< 0.45 sanity)
        float sanity = SanityClientState.getSanity();
        if (Wave8Config.SANITY_AUDIO_HALLUCINATIONS.get() && sanity < 0.45f && mc.level != null) {
            if (--hallucinationCooldownTicks <= 0) {
                hallucinationCooldownTicks = 110 + RNG.nextInt(180);
                double ang = RNG.nextDouble() * Math.PI * 2.0;
                double dist = 2.5 + RNG.nextDouble() * 4.0;
                double hx = player.getX() + Math.cos(ang) * dist;
                double hy = player.getY();
                double hz = player.getZ() + Math.sin(ang) * dist;
                int pick = RNG.nextInt(3);
                if (pick == 0) {
                    mc.level.playLocalSound(hx, hy, hz, SoundEvents.STONE_STEP, SoundSource.PLAYERS, 0.55f, 0.95f, false);
                } else if (pick == 1) {
                    mc.level.playLocalSound(hx, hy, hz, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.PLAYERS, 0.35f, 1.55f, false);
                } else {
                    mc.level.playLocalSound(player.getX(), player.getY(), player.getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 0.55f, 0.9f, false);
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // True Per-Single-Keypress 1-in-N Inversion (A<->D, W<->S, Space<->Shift, LMB<->RMB)
    // -------------------------------------------------------------------------
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onKeyInput(InputEvent.Key event) {
        int key = event.getKey();
        int scan = event.getScanCode();
        int action = event.getAction();

        if (action == GLFW.GLFW_RELEASE) {
            if (key == invertedStrafeKey) invertedStrafeKey = -1;
            if (key == invertedForwardKey) invertedForwardKey = -1;
            if (key == invertedJumpSneakKey) invertedJumpSneakKey = -1;
            return;
        }

        if (action != GLFW.GLFW_PRESS) return;
        if (!SanityClientState.isEnabled()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;

        float sanity = SanityClientState.getSanity();
        if (sanity >= Wave8Config.SANITY_INVERT_THRESHOLD.get().floatValue()) return;

        long now = System.currentTimeMillis();
        long maxDurMs = Wave8Config.SANITY_INVERT_DURATION_MS.get();

        if (mc.options.keyLeft.matches(key, scan) || mc.options.keyRight.matches(key, scan)) {
            if (invertedStrafeKey == -1 && rollInputInvertChance()) {
                invertedStrafeKey = key;
                invertedStrafeMaxUntilMs = now + maxDurMs;
            }
        } else if (mc.options.keyUp.matches(key, scan) || mc.options.keyDown.matches(key, scan)) {
            if (invertedForwardKey == -1 && rollInputInvertChance()) {
                invertedForwardKey = key;
                invertedForwardMaxUntilMs = now + maxDurMs;
            }
        } else if (mc.options.keyJump.matches(key, scan) || mc.options.keyShift.matches(key, scan)) {
            if (invertedJumpSneakKey == -1 && rollInputInvertChance()) {
                invertedJumpSneakKey = key;
                invertedJumpSneakMaxUntilMs = now + maxDurMs;
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onMovementInputUpdate(MovementInputUpdateEvent event) {
        if (!SanityClientState.isEnabled()) return;
        if (SanityClientState.getSanity() >= Wave8Config.SANITY_INVERT_THRESHOLD.get().floatValue()) {
            invertedStrafeKey = -1;
            invertedForwardKey = -1;
            invertedJumpSneakKey = -1;
            return;
        }

        long now = System.currentTimeMillis();
        var input = event.getInput();

        if (invertedStrafeKey != -1) {
            if (now > invertedStrafeMaxUntilMs || (!input.left && !input.right)) {
                invertedStrafeKey = -1;
            } else {
                boolean l = input.left;
                input.left = input.right;
                input.right = l;
                input.leftImpulse = -input.leftImpulse;
            }
        }
        if (invertedForwardKey != -1) {
            if (now > invertedForwardMaxUntilMs || (!input.up && !input.down)) {
                invertedForwardKey = -1;
            } else {
                boolean u = input.up;
                input.up = input.down;
                input.down = u;
                input.forwardImpulse = -input.forwardImpulse;
            }
        }
        if (invertedJumpSneakKey != -1) {
            if (now > invertedJumpSneakMaxUntilMs || (!input.jumping && !input.shiftKeyDown)) {
                invertedJumpSneakKey = -1;
            } else {
                boolean j = input.jumping;
                input.jumping = input.shiftKeyDown;
                input.shiftKeyDown = j;
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onMouseButtonPre(InputEvent.MouseButton.Pre event) {
        int btn = event.getButton();
        int action = event.getAction();

        if (action == GLFW.GLFW_RELEASE && btn == invertedMouseOrigBtn) {
            int swapped = invertedMouseSwappedBtn;
            invertedMouseOrigBtn = -1;
            invertedMouseSwappedBtn = -1;
            if (swapped != -1) {
                KeyMapping.set(InputConstants.Type.MOUSE.getOrCreate(swapped), false);
            }
            event.setCanceled(true);
            return;
        }

        if (action != GLFW.GLFW_PRESS || !SanityClientState.isEnabled()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;
        if (SanityClientState.getSanity() >= Wave8Config.SANITY_INVERT_THRESHOLD.get().floatValue()) return;
        if (btn != GLFW.GLFW_MOUSE_BUTTON_LEFT && btn != GLFW.GLFW_MOUSE_BUTTON_RIGHT) return;

        if (invertedMouseOrigBtn == -1 && rollInputInvertChance()) {
            int swappedBtn = (btn == GLFW.GLFW_MOUSE_BUTTON_LEFT)
                    ? GLFW.GLFW_MOUSE_BUTTON_RIGHT
                    : GLFW.GLFW_MOUSE_BUTTON_LEFT;
            invertedMouseOrigBtn = btn;
            invertedMouseSwappedBtn = swappedBtn;
            var key = InputConstants.Type.MOUSE.getOrCreate(swappedBtn);
            KeyMapping.set(key, true);
            KeyMapping.click(key);
            event.setCanceled(true);
        }
    }

    private static boolean rollInputInvertChance() {
        int denom = Math.max(1, Wave8Config.SANITY_INVERT_CHANCE_DENOM.get());
        return RNG.nextInt(denom) == 0;
    }

    // -------------------------------------------------------------------------
    // Configurable Micro-Tremor ONLY During Reload (zero normal-play shaking!)
    // -------------------------------------------------------------------------
    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!SanityClientState.isEnabled()) return;
        if (!Wave8Config.SANITY_RELOAD_TREMOR_ENABLED.get()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;

        float sanity = SanityClientState.getSanity();
        float thresh = Wave8Config.SANITY_TREMOR_THRESHOLD.get().floatValue();
        if (sanity >= thresh) return;
        if (!isPlayerReloadingTacz(player)) return;

        float mult = Wave8Config.SANITY_TREMOR_INTENSITY.get().floatValue()
                * Wave8Config.SANITY_RELOAD_CAMERA_TREMOR_INTENSITY.get().floatValue();
        if (mult <= 0.0001f) return;

        float stress = Mth.clamp((thresh - sanity) / Math.max(0.05f, thresh), 0.0f, 1.0f);
        double speed = Wave8Config.SANITY_RELOAD_TREMOR_SPEED.get();
        double t = System.currentTimeMillis() * 0.026 * speed;
        float yawJitter = (float) (Math.sin(t * 1.9) * 0.08 + Math.cos(t * 3.1) * 0.04) * stress * mult;
        float pitchJitter = (float) (Math.cos(t * 2.3) * 0.08 + Math.sin(t * 3.5) * 0.04) * stress * mult;
        float rollJitter = (float) (Math.sin(t * 2.7) * 0.18) * stress * mult;

        event.setYaw(event.getYaw() + yawJitter);
        event.setPitch(event.getPitch() + pitchJitter);
        event.setRoll(event.getRoll() + rollJitter);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderHand(RenderHandEvent event) {
        if (!SanityClientState.isEnabled()) return;
        if (!Wave8Config.SANITY_RELOAD_TREMOR_ENABLED.get()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;

        float sanity = SanityClientState.getSanity();
        float thresh = Wave8Config.SANITY_TREMOR_THRESHOLD.get().floatValue();
        if (sanity >= thresh) return;
        if (!isPlayerReloadingTacz(player)) return;

        float mult = Wave8Config.SANITY_TREMOR_INTENSITY.get().floatValue()
                * Wave8Config.SANITY_RELOAD_HAND_TREMOR_INTENSITY.get().floatValue();
        if (mult <= 0.0001f) return;

        float stress = Mth.clamp((thresh - sanity) / Math.max(0.05f, thresh), 0.0f, 1.0f);
        float amp = 0.0018f * stress * mult;
        double speed = Wave8Config.SANITY_RELOAD_TREMOR_SPEED.get();

        double t = System.currentTimeMillis() * 0.036 * speed;
        float jx = (float) (Math.sin(t * 2.3) + 0.4 * Math.cos(t * 4.1)) * amp;
        float jy = (float) (Math.cos(t * 2.7) + 0.4 * Math.sin(t * 3.7)) * amp;
        float rotZ = (float) Math.sin(t * 3.1) * 0.40f * stress * mult;

        PoseStack ps = event.getPoseStack();
        ps.translate(jx, jy, 0.0f);
        ps.mulPose(Axis.ZP.rotationDegrees(rotZ));
    }

    // -------------------------------------------------------------------------
    // Optional Compact Sanity Indicator (no screen-edge vignette)
    // -------------------------------------------------------------------------
    @SubscribeEvent
    public static void onRenderGuiPost(RenderGuiEvent.Post event) {
        if (!SanityClientState.isEnabled()) return;
        if (!Wave8Config.SANITY_SHOW_HUD.get()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;

        float sanity = SanityClientState.getSanity();
        float thresh = Wave8Config.SANITY_TREMOR_THRESHOLD.get().floatValue();
        GuiGraphics gg = event.getGuiGraphics();
        int w = gg.guiWidth();
        int h = gg.guiHeight();

        int pct = Math.round(sanity * 100.0f);
        String colorCode = sanity >= thresh ? "§a" : (sanity >= 0.35f ? "§e" : "§c");
        String label = "§7SANITY " + colorCode + pct + "%";
        int boxW = mc.font.width(label) + 10;
        int x = w / 2 - boxW / 2;
        int y = h - 52;
        gg.fill(x, y, x + boxW, y + 11, 0x990B1018);
        gg.drawCenteredString(mc.font, label, w / 2, y + 2, 0xFFFFFF);
    }

    // -------------------------------------------------------------------------
    // Custom Blockbench Fumble Animation Playback via TaCZ 1.2.0 AnimationController
    // -------------------------------------------------------------------------
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void ensureTaczReflection() {
        if (taczReflectionInitialized) return;
        taczReflectionInitialized = true;
        try {
            Class<?> timelessCls = Class.forName("com.tacz.guns.api.TimelessAPI");
            timelessGetGunDisplay = timelessCls.getMethod("getGunDisplay", ItemStack.class);

            Class<?> displayCls = Class.forName("com.tacz.guns.client.resource.GunDisplayInstance");
            displayGetStateMachine = displayCls.getMethod("getAnimationStateMachine");

            Class<?> asmCls = Class.forName("com.tacz.guns.api.client.animation.statemachine.AnimationStateMachine");
            asmGetAnimationController = asmCls.getMethod("getAnimationController");

            Class<?> playTypeCls = Class.forName("com.tacz.guns.api.client.animation.ObjectAnimation$PlayType");
            playOnceStopEnum = Enum.valueOf((Class<? extends Enum>) playTypeCls, "PLAY_ONCE_STOP");

            Class<?> ctrlCls = Class.forName("com.tacz.guns.api.client.animation.AnimationController");
            ctrlCurrentRunnersField = ctrlCls.getDeclaredField("currentRunners");
            ctrlCurrentRunnersField.setAccessible(true);
            ctrlPrototypesField = ctrlCls.getDeclaredField("prototypes");
            ctrlPrototypesField.setAccessible(true);
            ctrlContainPrototype = ctrlCls.getMethod("containPrototype", String.class);
            ctrlRunAnimation = ctrlCls.getMethod("runAnimation", int.class, String.class, playTypeCls, float.class);

            Class<?> runnerCls = Class.forName("com.tacz.guns.api.client.animation.ObjectAnimationRunner");
            runnerGetAnimation = runnerCls.getMethod("getAnimation");
            runnerIsRunning = runnerCls.getMethod("isRunning");
            runnerIsTransitioning = runnerCls.getMethod("isTransitioning");
            runnerGetProgressNs = runnerCls.getMethod("getProgressNs");
            runnerSetProgressNs = runnerCls.getMethod("setProgressNs", long.class);

            Class<?> animCls = Class.forName("com.tacz.guns.api.client.animation.ObjectAnimation");
            animNameField = animCls.getField("name");
            animGetMaxEndTimeS = animCls.getMethod("getMaxEndTimeS");

            Class<?> opCls = Class.forName("com.tacz.guns.api.entity.IGunOperator");
            iGunOperatorFromLiving = opCls.getMethod("fromLivingEntity", LivingEntity.class);
            iGunOperatorGetSynReloadState = opCls.getMethod("getSynReloadState");

            Class<?> rsCls = Class.forName("com.tacz.guns.api.entity.ReloadState");
            reloadStateGetStateType = rsCls.getMethod("getStateType");

            Class<?> stCls = Class.forName("com.tacz.guns.api.entity.ReloadState$StateType");
            stateTypeIsReloading = stCls.getMethod("isReloading");

            taczReflectionAvailable = true;
            LOGGER.info("[Breachable] TaCZ 1.2.0 custom fumble clip hook initialized.");
        } catch (Throwable t) {
            taczReflectionAvailable = false;
            LOGGER.warn("[Breachable] TaCZ animation hook unavailable: {}", t.toString());
        }
    }

    private static boolean isPlayerReloadingTacz(LocalPlayer player) {
        ensureTaczReflection();
        if (!taczReflectionAvailable) return false;
        try {
            Object op = iGunOperatorFromLiving.invoke(null, player);
            if (op == null) return false;
            Object rs = iGunOperatorGetSynReloadState.invoke(op);
            if (rs == null) return false;
            Object st = reloadStateGetStateType.invoke(rs);
            if (st == null) return false;
            return Boolean.TRUE.equals(stateTypeIsReloading.invoke(st));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Object getAnimationControllerFor(ItemStack stack) {
        ensureTaczReflection();
        if (!taczReflectionAvailable) return null;
        try {
            Object optDisplay = timelessGetGunDisplay.invoke(null, stack);
            if (!(optDisplay instanceof java.util.Optional<?> opt) || opt.isEmpty()) return null;
            Object asm = displayGetStateMachine.invoke(opt.get());
            if (asm == null) return null;
            return asmGetAnimationController.invoke(asm);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Checks whether the held gun's .animation.json contains a matching custom Blockbench fumble clip:
     *   - For FUMBLE_MISSED_MAGWELL: <orig>_fumble, reload_tactical_fumble, reload_empty_fumble
     *   - For FUMBLE_DROPPED_MAG:    <orig>_drop, <orig>_fumble, reload_tactical_drop, reload_empty_drop, ...
     * If found, plays it on the reload track and tells the server the exact extra duration in ms.
     */
    private static boolean tryPlayCustomFumbleAnimation(LocalPlayer player, ItemStack stack, int fumbleType, boolean previewCommand) {
        Object ctrl = getAnimationControllerFor(stack);
        if (ctrl == null) return false;
        try {
            Object rawList = ctrlCurrentRunnersField.get(ctrl);
            if (!(rawList instanceof List<?> runners)) return false;

            int reloadTrack = -1;
            String origName = null;
            float origDurationS = 0.0f;
            long origProgressNs = 0L;

            for (int i = 0; i < runners.size(); i++) {
                Object runner = runners.get(i);
                if (runner == null) continue;
                if (!Boolean.TRUE.equals(runnerIsRunning.invoke(runner))) continue;
                Object anim = runnerGetAnimation.invoke(runner);
                if (anim == null) continue;
                String name = String.valueOf(animNameField.get(anim));
                String lower = name.toLowerCase();
                if (lower.contains("reload") && !lower.endsWith("_fumble") && !lower.endsWith("_drop")) {
                    // Wait if this track is still mid-transition so the hot-swap happens cleanly without snapping
                    if (!previewCommand && Boolean.TRUE.equals(runnerIsTransitioning.invoke(runner))) {
                        return false;
                    }
                    reloadTrack = i;
                    origName = name;
                    origDurationS = (Float) animGetMaxEndTimeS.invoke(anim);
                    origProgressNs = (Long) runnerGetProgressNs.invoke(runner);
                    break;
                }
            }

            // During a natural reload, wait until TaCZ has actually started the reload runner on a track
            if (reloadTrack == -1 && !previewCommand) {
                return false;
            }

            // Build candidate custom clip names in priority order
            List<String> candidates = new ArrayList<>();
            boolean isEmpty = origName != null && origName.toLowerCase().contains("empty");
            if (fumbleType == SanityClientState.FUMBLE_DROPPED_MAG) {
                if (origName != null) {
                    candidates.add(origName + "_drop");
                    candidates.add(origName + "_fumble");
                }
                candidates.add(isEmpty ? "reload_empty_drop" : "reload_tactical_drop");
                candidates.add(isEmpty ? "reload_empty_fumble" : "reload_tactical_fumble");
                candidates.add("reload_tactical_drop");
                candidates.add("reload_empty_drop");
                candidates.add("reload_tactical_fumble");
                candidates.add("reload_empty_fumble");
            } else {
                if (origName != null) {
                    candidates.add(origName + "_fumble");
                }
                candidates.add(isEmpty ? "reload_empty_fumble" : "reload_tactical_fumble");
                candidates.add("reload_tactical_fumble");
                candidates.add("reload_empty_fumble");
            }

            String chosenClip = null;
            for (String cand : candidates) {
                if (Boolean.TRUE.equals(ctrlContainPrototype.invoke(ctrl, cand))) {
                    chosenClip = cand;
                    break;
                }
            }

            if (chosenClip == null) {
                if (previewCommand) {
                    String expected = (fumbleType == SanityClientState.FUMBLE_DROPPED_MAG)
                            ? "reload_tactical_drop / reload_empty_drop"
                            : "reload_tactical_fumble / reload_empty_fumble";
                    player.displayClientMessage(
                            Component.literal("§e[Sanity] §7Keine Custom-Animation (§f" + expected + "§7) in dieser Waffe gefunden."),
                            false
                    );
                }
                return true; // Do not retry or block normal reload when gun has no custom fumble clip yet
            }

            // For idle preview command, default to track 9 (default_state_machine_v2 MAIN_TRACK) or last non-empty static track
            int targetTrack = reloadTrack >= 0 ? reloadTrack : Math.min(9, Math.max(0, runners.size() - 1));

            // Seamless hot-swap during an active reload: 0.0f transition + carry over exact progressNs
            // so the gun NEVER dips down and re-raises from 0.0s!
            float transitionS = (reloadTrack >= 0) ? 0.0f : 0.15f;
            ctrlRunAnimation.invoke(ctrl, targetTrack, chosenClip, playOnceStopEnum, transitionS);

            if (reloadTrack >= 0) {
                float customDurationS = origDurationS;
                Object rawProtos = ctrlPrototypesField.get(ctrl);
                if (rawProtos instanceof Map<?, ?> protoMap) {
                    Object customProto = protoMap.get(chosenClip);
                    if (customProto != null) {
                        customDurationS = (Float) animGetMaxEndTimeS.invoke(customProto);
                    }
                }

                // Immediately seek the new fumble runner to the exact nanosecond the normal reload had reached
                if (targetTrack < runners.size()) {
                    Object newRunner = runners.get(targetTrack);
                    if (newRunner != null && origProgressNs > 0L) {
                        long maxNs = Math.max(0L, Math.round(customDurationS * 1_000_000_000.0) - 50_000_000L);
                        long clampedNs = Math.min(origProgressNs, maxNs);
                        runnerSetProgressNs.invoke(newRunner, clampedNs);
                    }
                }

                // Sync exact extra duration to the server so TaCZ ammo feed waits for the custom Blockbench animation!
                long extraMs = Math.max(0L, Math.round((customDurationS - origDurationS) * 1000.0f));
                if (extraMs > 0L) {
                    PacketDistributor.sendToServer(new MatchActionPayload("SANITY_EXTEND_RELOAD", String.valueOf(extraMs), ""));
                }
            }

            if (fumbleType == SanityClientState.FUMBLE_DROPPED_MAG) {
                player.displayClientMessage(Component.translatable("msg.breachable.sanity_fumble_drop"), true);
            } else {
                player.displayClientMessage(Component.translatable("msg.breachable.sanity_fumble_miss"), true);
            }
            return true;
        } catch (Throwable t) {
            LOGGER.warn("[Breachable] Failed playing custom fumble clip: {}", t.toString());
            return true;
        }
    }
}
