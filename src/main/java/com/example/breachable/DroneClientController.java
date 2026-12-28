package com.example.breachable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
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

/**
 * Client camera hijack, decoupled mouse-delta input forwarding (freezing the player body & looking down
 * at the 3D Drone Controller Tablet without spinning the character), and tactical drone/camera HUD.
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class DroneClientController {
    private static final float CONTROLLER_LOOK_PITCH = 34.0F;

    private static boolean localActive = false;
    private static int activeDroneId = -1;
    private static float savedPlayerYaw = 0.0F;
    private static float savedPlayerPitch = 0.0F;
    private static float droneYaw = 0.0F;
    private static float dronePitch = 0.0F;
    private static boolean pendingScan = false;
    private static boolean pendingCycle = false;

    private DroneClientController() {}

    public static boolean isLocalPiloting() {
        return localActive && DroneClientState.isPiloting();
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        forceRestoreCamera();
        DroneClientState.clear();
    }

    /**
     * Captures any mouse rotation delta BEFORE LocalPlayer.tick() sends position/rotation packets to the server,
     * keeping the player's body completely stationary and staring down at their 3D Drone Controller Tablet.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onClientTickPre(ClientTickEvent.Pre event) {
        if (!localActive || !DroneClientState.isPiloting()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return;

        boolean isCam = isStaticCamEntity(mc.getCameraEntity());
        consumeMouseDeltaAndLockPlayer(player, isCam);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;

        if (player == null || mc.level == null) {
            localActive = false;
            activeDroneId = -1;
            return;
        }

        boolean shouldPilot = DroneClientState.isPiloting();
        if (!shouldPilot) {
            if (localActive || mc.getCameraEntity() instanceof ReconDroneEntity) {
                forceRestoreCamera();
            }
            sanitizeCrosshairTarget(mc);
            return;
        }

        int targetId = DroneClientState.getDroneEntityId();
        Entity entity = mc.level.getEntity(targetId);

        if (!(entity instanceof ReconDroneEntity drone) || !drone.isAlive()) {
            if (mc.getCameraEntity() instanceof ReconDroneEntity cam && !cam.isAlive()) {
                forceRestoreCamera();
            }
            sanitizeCrosshairTarget(mc);
            return;
        }

        boolean isCam = isStaticCamEntity(drone);

        // Bind client camera to drone on entry or cycle
        if (!localActive || activeDroneId != targetId || mc.getCameraEntity() != drone) {
            if (!localActive) {
                savedPlayerYaw = player.getYRot();
                savedPlayerPitch = player.getXRot();
            }
            localActive = true;
            activeDroneId = targetId;
            droneYaw = drone.getYRot();
            dronePitch = clampDronePitch(drone.getXRot(), isCam);
            lockPlayerPoseToController(player);
            mc.setCameraEntity(drone);
        }

        // Harvest any mouse delta, keep player locked on controller, and sync local drone orientation immediately
        consumeMouseDeltaAndLockPlayer(player, isCam);
        if (!DroneClientState.isJammed()) {
            drone.setYRot(droneYaw);
            drone.yRotO = droneYaw;
            drone.setYHeadRot(droneYaw);
            drone.yHeadRotO = droneYaw;
            drone.setXRot(dronePitch);
            drone.xRotO = dronePitch;
        }

        sanitizeCrosshairTarget(mc);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderGuiPre(RenderGuiEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            sanitizeCrosshairTarget(mc);
        }
    }

    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!localActive || !DroneClientState.isPiloting()) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;

        boolean isCam = isStaticCamEntity(mc.getCameraEntity());
        consumeMouseDeltaAndLockPlayer(player, isCam);

        Input input = event.getInput();
        float forward = mc.screen == null ? input.forwardImpulse : 0.0F;
        float strafe = mc.screen == null ? input.leftImpulse : 0.0F;
        boolean jump = mc.screen == null && input.jumping;
        boolean exit = mc.screen == null && input.shiftKeyDown;

        // Freeze player body movement while piloting
        input.forwardImpulse = 0.0F;
        input.leftImpulse = 0.0F;
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
        input.jumping = false;
        input.shiftKeyDown = false;

        boolean scanNow = pendingScan;
        boolean cycleNow = pendingCycle;
        pendingScan = false;
        pendingCycle = false;

        PacketDistributor.sendToServer(new DroneControlPayload(
                activeDroneId,
                forward,
                strafe,
                droneYaw,
                dronePitch,
                jump,
                scanNow,
                cycleNow,
                exit
        ));

        if (exit) {
            DroneClientState.clear();
            forceRestoreCamera();
        }
    }

    @SubscribeEvent
    public static void onInteractionClick(InputEvent.InteractionKeyMappingTriggered event) {
        if (!localActive || !DroneClientState.isPiloting()) return;

        event.setCanceled(true);
        event.setSwingHand(false);

        if (event.isAttack()) {
            pendingScan = true;
        } else if (event.isUseItem()) {
            pendingCycle = true;
        }
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (localActive && DroneClientState.isPiloting()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!localActive || !DroneClientState.isPiloting()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !(mc.getCameraEntity() instanceof ReconDroneEntity drone)) return;

        boolean isCam = isStaticCamEntity(drone);
        consumeMouseDeltaAndLockPlayer(player, isCam);

        if (DroneClientState.isJammed()) {
            long t = System.currentTimeMillis();
            float jitterYaw = (float) (Math.sin(t * 0.09) * 1.8);
            float jitterPitch = (float) (Math.cos(t * 0.13) * 1.4);
            event.setYaw(droneYaw + jitterYaw);
            event.setPitch(dronePitch + jitterPitch);
            event.setRoll((float) (Math.sin(t * 0.17) * 2.2));
        } else {
            event.setYaw(droneYaw);
            event.setPitch(dronePitch);
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!localActive || !DroneClientState.isPiloting()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;

        GuiGraphics gg = event.getGuiGraphics();
        int w = gg.guiWidth();
        int h = gg.guiHeight();
        boolean jammed = DroneClientState.isJammed();
        long now = System.currentTimeMillis();

        Entity camEnt = mc.getCameraEntity();
        boolean isStickyCam = camEnt instanceof StickyCamEntity;
        boolean isTwinShell = camEnt instanceof TwinShellEntity;
        boolean isDemoDrone = camEnt instanceof DemolitionDroneEntity;
        boolean isHoloDecoy = camEnt instanceof HoloDecoyEntity;
        boolean isOverrideDrone = camEnt instanceof OverrideDroneEntity;

        // Camera tint and subtle scanlines
        int tintCol = jammed ? 0x38280000 : (isDemoDrone ? 0x18260E08 : (isOverrideDrone ? 0x1607221B : (isHoloDecoy ? 0x120A1E2E : 0x16081A24)));
        gg.fill(0, 0, w, h, tintCol);
        int scanAlpha = jammed ? 0x26FFFFFF : (isHoloDecoy ? 0x0A88EEFF : 0x0CFFFFFF);
        for (int y = 0; y < h; y += 4) {
            gg.fill(0, y, w, y + 1, scanAlpha);
        }

        // Corner brackets
        int borderCol = jammed ? 0xCCFF3333 : (isDemoDrone ? 0xCCFF6622 : (isOverrideDrone ? 0xCC2BE8A8 : (isHoloDecoy ? 0xAA55EEFF : 0x9944DDFF)));
        int pad = 10;
        int c = 20;
        gg.fill(pad, pad, pad + c, pad + 2, borderCol);
        gg.fill(pad, pad, pad + 2, pad + c, borderCol);
        gg.fill(w - pad - c, pad, w - pad, pad + 2, borderCol);
        gg.fill(w - pad - 2, pad, w - pad, pad + c, borderCol);
        gg.fill(pad, h - pad - 2, pad + c, h - pad, borderCol);
        gg.fill(pad, h - pad - c, pad + 2, h - pad, borderCol);
        gg.fill(w - pad - c, h - pad - 2, w - pad, h - pad, borderCol);
        gg.fill(w - pad - 2, h - pad - c, w - pad, h - pad, borderCol);

        // Top camera title bar with blinking REC indicator
        String title;
        if (isHoloDecoy) {
            title = I18n.get("hud.breachable.holo_decoy.title");
        } else if (isDemoDrone) {
            title = I18n.get("hud.breachable.demo_drone.title");
        } else if (isOverrideDrone && camEnt instanceof OverrideDroneEntity od) {
            title = I18n.get("hud.breachable.override_drone.title", od.getChargesRemaining(), od.getMaxCharges(), DroneClientState.getDroneIndex(), DroneClientState.getTotalDrones());
        } else if (isTwinShell) {
            title = I18n.get("hud.breachable.twin_shell.title", DroneClientState.getDroneIndex(), DroneClientState.getTotalDrones());
        } else if (isStickyCam && camEnt instanceof StickyCamEntity sc && sc.isDefaultCam()) {
            String camLbl = sc.getCamLabel().isEmpty() ? "CAM" : sc.getCamLabel();
            title = I18n.get("hud.breachable.default_cam.title", camLbl, DroneClientState.getDroneIndex(), DroneClientState.getTotalDrones());
        } else if (isStickyCam) {
            title = I18n.get("hud.breachable.sticky_cam.title", DroneClientState.getDroneIndex(), DroneClientState.getTotalDrones());
        } else {
            title = I18n.get("hud.breachable.drone.cam_title", DroneClientState.getDroneIndex(), DroneClientState.getTotalDrones());
        }

        int titleW = mc.font.width(title);
        int barX = (w - titleW) / 2 - 14;
        gg.fill(barX, pad + 2, barX + titleW + 24, pad + 16, 0x99060C12);
        boolean recBlink = ((now / 500L) & 1L) == 0L;
        if (recBlink) {
            int dotCol = isHoloDecoy ? 0xFF44EEFF : 0xFFFF3333;
            gg.fill(barX + 5, pad + 6, barX + 10, pad + 11, dotCol);
        }
        gg.drawString(mc.font, title, barX + 15, pad + 5, jammed ? 0xFFFF6666 : 0xFFE6F8FF);

        // Center tactical reticle
        int cx = w / 2;
        int cy = h / 2;
        int retCol = jammed ? 0xCCFF4444 : borderCol;
        gg.fill(cx - 10, cy, cx - 4, cy + 1, retCol);
        gg.fill(cx + 5, cy, cx + 11, cy + 1, retCol);
        gg.fill(cx, cy - 10, cx + 1, cy - 4, retCol);
        gg.fill(cx, cy + 5, cx + 1, cy + 11, retCol);
        gg.fill(cx, cy, cx + 1, cy + 1, 0xEEFFFFFF);

        // Jammed warning banner
        if (jammed) {
            String jamTxt = I18n.get("hud.breachable.drone.jammed");
            int jw = mc.font.width(jamTxt);
            gg.fill(cx - jw / 2 - 8, cy + 20, cx + jw / 2 + 8, cy + 34, 0xCC2A0404);
            gg.drawCenteredString(mc.font, jamTxt, cx, cy + 23, 0xFFFF5555);
        }

        // Mozzie Pest proximity warning for enemy Recon / Demolition drone pilots
        if (!jammed && camEnt instanceof ReconDroneEntity pilotedDrone
                && !pilotedDrone.isHacked() && !isStickyCam && !isTwinShell && !isHoloDecoy
                && mc.level != null && Wave8Config.PEST_ENABLED.get()) {
            double warnR = Wave8Config.PEST_WARNING_RADIUS.get();
            var warnBox = pilotedDrone.getBoundingBox().inflate(warnR);
            boolean pestNear = false;
            for (PestBotEntity pest : mc.level.getEntitiesOfClass(PestBotEntity.class, warnBox)) {
                if (pest.isVisuallyDisabled()) continue;
                if (PestBotRenderer.isFriendlyToViewer(pest, mc.player)) continue;
                if (pest.distanceToSqr(pilotedDrone) <= warnR * warnR) {
                    pestNear = true;
                    break;
                }
            }
            if (pestNear) {
                boolean flash = ((now / 220L) & 1L) == 0L;
                String pestTxt = I18n.get("hud.breachable.drone.pest_warning");
                int pw = mc.font.width(pestTxt);
                gg.fill(cx - pw / 2 - 8, cy + 22, cx + pw / 2 + 8, cy + 36, flash ? 0xDD381804 : 0xBB142838);
                gg.renderOutline(cx - pw / 2 - 8, cy + 22, pw + 16, 14, flash ? 0xFFFFAA22 : 0xFF44DDFF);
                gg.drawCenteredString(mc.font, pestTxt, cx, cy + 25, flash ? 0xFFFFCC44 : 0xFF66EEFF);
            }
        }

        // Bottom meter bars (Jump + Scan / Drive Timer / Holo Duration)
        int meterY = h - 42;
        int barW = 82;
        int barH = 5;
        if (isHoloDecoy) {
            drawCooldownBar(
                    gg, mc, cx - barW / 2, meterY, barW, barH,
                    I18n.get("hud.breachable.holo_decoy.duration"),
                    DroneClientState.getScanReadyFrac(),
                    0xFF44EEFF
            );
        } else if (isDemoDrone) {
            drawCooldownBar(
                    gg, mc, cx - barW - 10, meterY, barW, barH,
                    I18n.get("hud.breachable.drone.jump"),
                    DroneClientState.getJumpReadyFrac(),
                    0xFF44DDFF
            );
            drawCooldownBar(
                    gg, mc, cx + 10, meterY, barW, barH,
                    I18n.get("hud.breachable.demo_drone.timer"),
                    DroneClientState.getScanReadyFrac(),
                    0xFFFF7722
            );
        } else if (isOverrideDrone && camEnt instanceof OverrideDroneEntity od) {
            drawCooldownBar(
                    gg, mc, cx - barW - 10, meterY, barW, barH,
                    I18n.get("hud.breachable.drone.jump"),
                    DroneClientState.getJumpReadyFrac(),
                    0xFF44DDFF
            );
            drawCooldownBar(
                    gg, mc, cx + 10, meterY, barW, barH,
                    I18n.get("hud.breachable.override_drone.pulse", od.getChargesRemaining(), od.getMaxCharges()),
                    DroneClientState.getScanReadyFrac(),
                    od.getChargesRemaining() > 0 ? 0xFF2BE8A8 : 0xFF667777
            );
        } else if (isStickyCam || isTwinShell) {
            drawCooldownBar(
                    gg, mc, cx - barW / 2, meterY, barW, barH,
                    I18n.get("hud.breachable.drone.scan"),
                    DroneClientState.getScanReadyFrac(),
                    0xFF55FF88
            );
        } else {
            drawCooldownBar(
                    gg, mc, cx - barW - 10, meterY, barW, barH,
                    I18n.get("hud.breachable.drone.jump"),
                    DroneClientState.getJumpReadyFrac(),
                    0xFF44DDFF
            );
            drawCooldownBar(
                    gg, mc, cx + 10, meterY, barW, barH,
                    I18n.get("hud.breachable.drone.scan"),
                    DroneClientState.getScanReadyFrac(),
                    0xFF55FF88
            );
        }

        String controls;
        if (isHoloDecoy) {
            controls = I18n.get("hud.breachable.holo_decoy.controls");
        } else if (isDemoDrone) {
            controls = I18n.get("hud.breachable.demo_drone.controls");
        } else if (isOverrideDrone) {
            controls = I18n.get("hud.breachable.override_drone.controls");
        } else if (isStickyCam || isTwinShell) {
            controls = I18n.get("hud.breachable.sticky_cam.controls");
        } else {
            controls = I18n.get("hud.breachable.drone.controls");
        }
        gg.drawCenteredString(mc.font, controls, w / 2, h - 20, 0xCCDDDD);
    }

    private static boolean isStaticCamEntity(Entity entity) {
        return (entity instanceof StickyCamEntity)
                || (entity instanceof HoloDecoyEntity)
                || (entity instanceof TwinShellEntity);
    }

    private static float clampDronePitch(float pitch, boolean isCam) {
        return Mth.clamp(pitch, isCam ? -85.0F : -55.0F, isCam ? 85.0F : 35.0F);
    }

    private static void consumeMouseDeltaAndLockPlayer(LocalPlayer player, boolean isCam) {
        float deltaYaw = Mth.wrapDegrees(player.getYRot() - savedPlayerYaw);
        float deltaPitch = player.getXRot() - CONTROLLER_LOOK_PITCH;

        if (!DroneClientState.isJammed()) {
            if (Math.abs(deltaYaw) > 0.0001F) {
                droneYaw = Mth.wrapDegrees(droneYaw + deltaYaw);
            }
            if (Math.abs(deltaPitch) > 0.0001F) {
                dronePitch = clampDronePitch(dronePitch + deltaPitch, isCam);
            }
        }

        lockPlayerPoseToController(player);
    }

    private static void lockPlayerPoseToController(LocalPlayer player) {
        player.setYRot(savedPlayerYaw);
        player.yRotO = savedPlayerYaw;
        player.setYHeadRot(savedPlayerYaw);
        player.yHeadRotO = savedPlayerYaw;
        player.yBodyRot = savedPlayerYaw;
        player.yBodyRotO = savedPlayerYaw;
        player.setXRot(CONTROLLER_LOOK_PITCH);
        player.xRotO = CONTROLLER_LOOK_PITCH;
    }

    private static void drawCooldownBar(
            GuiGraphics gg,
            Minecraft mc,
            int x,
            int y,
            int w,
            int h,
            String label,
            float frac,
            int readyCol
    ) {
        gg.drawCenteredString(mc.font, label, x + w / 2, y - 10, 0xCCCCCC);
        gg.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xAA000000);
        int fillW = Math.round(w * Mth.clamp(frac, 0.0F, 1.0F));
        int col = frac >= 0.99F ? readyCol : 0xFF888888;
        gg.fill(x, y, x + fillW, y + h, col);
    }

    private static void sanitizeCrosshairTarget(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null) return;

        boolean inDroneCam = localActive || mc.getCameraEntity() instanceof ReconDroneEntity;

        if (mc.crosshairPickEntity == player || (inDroneCam && mc.crosshairPickEntity != null)) {
            mc.crosshairPickEntity = null;
        }
        if (mc.hitResult instanceof EntityHitResult ehr
                && (ehr.getEntity() == player || inDroneCam)) {
            mc.hitResult = BlockHitResult.miss(
                    ehr.getLocation(),
                    Direction.UP,
                    BlockPos.containing(ehr.getLocation())
            );
        }
    }

    private static void forceRestoreCamera() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            if (localActive) {
                mc.player.setYRot(savedPlayerYaw);
                mc.player.yRotO = savedPlayerYaw;
                mc.player.setYHeadRot(savedPlayerYaw);
                mc.player.yHeadRotO = savedPlayerYaw;
                mc.player.setXRot(savedPlayerPitch);
                mc.player.xRotO = savedPlayerPitch;
            }
            if (mc.getCameraEntity() != mc.player) {
                mc.setCameraEntity(mc.player);
            }
        }
        localActive = false;
        activeDroneId = -1;
        pendingScan = false;
        pendingCycle = false;
        sanitizeCrosshairTarget(mc);
    }
}
