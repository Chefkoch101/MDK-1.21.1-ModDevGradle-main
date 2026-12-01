package com.example.breachable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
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

/** Client camera hijack, input forwarding (freezing the player body), and tactical drone HUD. */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class DroneClientController {
    private static boolean localActive = false;
    private static int activeDroneId = -1;
    private static float savedPlayerYaw = 0.0f;
    private static float savedPlayerPitch = 0.0f;
    private static boolean pendingScan = false;
    private static boolean pendingCycle = false;

    private DroneClientController() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        forceRestoreCamera();
        DroneClientState.clear();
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
            // Wait briefly if spawn packet lags by a tick; restore immediately if camera points at a dead drone
            if (mc.getCameraEntity() instanceof ReconDroneEntity cam && !cam.isAlive()) {
                forceRestoreCamera();
            }
            sanitizeCrosshairTarget(mc);
            return;
        }

        // Bind client camera to drone on entry or cycle
        if (!localActive || activeDroneId != targetId || mc.getCameraEntity() != drone) {
            if (!localActive) {
                savedPlayerYaw = player.getYRot();
                savedPlayerPitch = player.getXRot();
            }
            localActive = true;
            activeDroneId = targetId;
            player.setYRot(drone.getYRot());
            player.yRotO = drone.getYRot();
            boolean isCam = (drone instanceof StickyCamEntity) || (drone instanceof HoloDecoyEntity) || (drone instanceof TwinShellEntity);
            player.setXRot(Mth.clamp(drone.getXRot(), isCam ? -85.0f : -55.0f, isCam ? 85.0f : 35.0f));
            player.xRotO = player.getXRot();
            mc.setCameraEntity(drone);
        }

        // Sync look angles locally right away for lag-free mouse aim
        if (!DroneClientState.isJammed()) {
            boolean isCam = (drone instanceof StickyCamEntity) || (drone instanceof HoloDecoyEntity) || (drone instanceof TwinShellEntity);
            float yaw = player.getYRot();
            float pitch = Mth.clamp(player.getXRot(), isCam ? -85.0f : -55.0f, isCam ? 85.0f : 35.0f);
            player.setXRot(pitch);
            drone.setYRot(yaw);
            drone.yRotO = yaw;
            drone.setYHeadRot(yaw);
            drone.yHeadRotO = yaw;
            drone.setXRot(pitch);
            drone.xRotO = pitch;
        }

        // Prevents third-party HUD crashes (e.g. TarkovCraft) when the drone camera looks back at the player's own body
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

        Input input = event.getInput();
        float forward = mc.screen == null ? input.forwardImpulse : 0.0f;
        float strafe = mc.screen == null ? input.leftImpulse : 0.0f;
        boolean jump = mc.screen == null && input.jumping;
        boolean exit = mc.screen == null && input.shiftKeyDown;

        // Freeze player body movement while piloting
        input.forwardImpulse = 0.0f;
        input.leftImpulse = 0.0f;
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

        boolean isCam = (mc.getCameraEntity() instanceof StickyCamEntity) || (mc.getCameraEntity() instanceof HoloDecoyEntity) || (mc.getCameraEntity() instanceof TwinShellEntity);
        float yaw = player.getYRot();
        float pitch = Mth.clamp(player.getXRot(), isCam ? -85.0f : -55.0f, isCam ? 85.0f : 35.0f);

        PacketDistributor.sendToServer(new DroneControlPayload(
                activeDroneId,
                forward,
                strafe,
                yaw,
                pitch,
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
        if (player == null || !(mc.getCameraEntity() instanceof ReconDroneEntity)) return;

        boolean isCam = (mc.getCameraEntity() instanceof StickyCamEntity) || (mc.getCameraEntity() instanceof HoloDecoyEntity) || (mc.getCameraEntity() instanceof TwinShellEntity);
        float yaw = player.getYRot();
        float pitch = Mth.clamp(player.getXRot(), isCam ? -85.0f : -55.0f, isCam ? 85.0f : 35.0f);

        if (DroneClientState.isJammed()) {
            long t = System.currentTimeMillis();
            float jitterYaw = (float) (Math.sin(t * 0.09) * 1.8);
            float jitterPitch = (float) (Math.cos(t * 0.13) * 1.4);
            event.setYaw(yaw + jitterYaw);
            event.setPitch(pitch + jitterPitch);
            event.setRoll((float) (Math.sin(t * 0.17) * 2.2));
        } else {
            event.setYaw(yaw);
            event.setPitch(pitch);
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

        // Camera tint and subtle scanlines
        int tintCol = jammed ? 0x38280000 : (isDemoDrone ? 0x18260E08 : (isHoloDecoy ? 0x120A1E2E : 0x16081A24));
        gg.fill(0, 0, w, h, tintCol);
        int scanAlpha = jammed ? 0x26FFFFFF : (isHoloDecoy ? 0x0A88EEFF : 0x0CFFFFFF);
        for (int y = 0; y < h; y += 4) {
            gg.fill(0, y, w, y + 1, scanAlpha);
        }

        // Corner brackets
        int borderCol = jammed ? 0xCCFF3333 : (isDemoDrone ? 0xCCFF6622 : (isHoloDecoy ? 0xAA55EEFF : 0x9944DDFF));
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

        // Top-left REC header
        boolean blink = (now / 500L) % 2L == 0L;
        if (blink) {
            int dotCol = isHoloDecoy ? 0xFF44EEFF : (isDemoDrone ? 0xFFFF6622 : 0xFFFF2222);
            gg.fill(pad + 8, pad + 8, pad + 14, pad + 14, dotCol);
        }
        String camTitle;
        if (isHoloDecoy) {
            camTitle = I18n.get("hud.breachable.holo_decoy.title");
        } else if (isDemoDrone) {
            camTitle = I18n.get("hud.breachable.demo_drone.title");
        } else if (isTwinShell) {
            camTitle = I18n.get("hud.breachable.twin_shell.title",
                    DroneClientState.getDroneIndex(), DroneClientState.getTotalDrones());
        } else {
            camTitle = I18n.get(isStickyCam ? "hud.breachable.sticky_cam.title" : "hud.breachable.drone.cam_title",
                    DroneClientState.getDroneIndex(), DroneClientState.getTotalDrones());
        }
        int titleCol = jammed ? 0xFF5555 : (isDemoDrone ? 0xFFAA55 : 0x88EEFF);
        gg.drawString(mc.font, camTitle, pad + 18, pad + 7, titleCol);

        // Static interference overlay when jammed
        if (jammed) {
            int seed = (int) (now / 45L);
            for (int i = 0; i < 24; i++) {
                int hash = (seed * 31 + i * 97) * 0x9E3779B1;
                int sy = Math.abs(hash) % Math.max(1, h - 8);
                int sh = 2 + (Math.abs(hash >> 8) % 8);
                int alpha = 0x35 + (Math.abs(hash >> 16) % 0x55);
                int col = (alpha << 24) | 0xCCCCCC;
                gg.fill(0, sy, w, Math.min(h, sy + sh), col);
            }
            gg.drawCenteredString(mc.font, I18n.get("hud.breachable.drone.jammed"), w / 2, h / 2 - 12, 0xFF3333);
        } else {
            // Minimal center crosshair
            int cx = w / 2;
            int cy = h / 2;
            gg.fill(cx - 8, cy, cx - 3, cy + 1, 0xAA66EEFF);
            gg.fill(cx + 4, cy, cx + 9, cy + 1, 0xAA66EEFF);
            gg.fill(cx, cy - 8, cx + 1, cy - 3, 0xAA66EEFF);
            gg.fill(cx, cy + 4, cx + 1, cy + 9, 0xAA66EEFF);
            gg.fill(cx, cy, cx + 1, cy + 1, 0xFFFFFFFF);
        }

        // Bottom cooldown bars (jump & scan)
        int barW = 72;
        int barH = 5;
        int baseY = h - 38;

        if (isHoloDecoy) {
            drawCooldownBar(gg, mc, w / 2 - barW / 2, baseY, barW, barH, I18n.get("hud.breachable.holo_decoy.duration"), DroneClientState.getScanReadyFrac(), 0xFF44EEFF);
        } else if (isDemoDrone) {
            drawCooldownBar(gg, mc, w / 2 - barW - 16, baseY, barW, barH, I18n.get("hud.breachable.drone.jump"), DroneClientState.getJumpReadyFrac(), 0xFFFFAA33);
            drawCooldownBar(gg, mc, w / 2 + 16, baseY, barW, barH, I18n.get("hud.breachable.demo_drone.timer"), DroneClientState.getScanReadyFrac(), 0xFFFF4422);
        } else if (isStickyCam || isTwinShell) {
            drawCooldownBar(gg, mc, w / 2 - barW / 2, baseY, barW, barH, I18n.get("hud.breachable.drone.scan"), DroneClientState.getScanReadyFrac(), 0xFFFF5555);
        } else {
            drawCooldownBar(gg, mc, w / 2 - barW - 16, baseY, barW, barH, I18n.get("hud.breachable.drone.jump"), DroneClientState.getJumpReadyFrac(), 0xFF44DDFF);
            drawCooldownBar(gg, mc, w / 2 + 16, baseY, barW, barH, I18n.get("hud.breachable.drone.scan"), DroneClientState.getScanReadyFrac(), 0xFFFF5555);
        }

        // Bottom controls hint
        String controls;
        if (isHoloDecoy) {
            controls = I18n.get("hud.breachable.holo_decoy.controls");
        } else if (isDemoDrone) {
            controls = I18n.get("hud.breachable.demo_drone.controls");
        } else if (isStickyCam || isTwinShell) {
            controls = I18n.get("hud.breachable.sticky_cam.controls");
        } else {
            controls = I18n.get("hud.breachable.drone.controls");
        }
        gg.drawCenteredString(mc.font, controls, w / 2, h - 20, 0xCCDDDD);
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
        int fillW = Math.round(w * Mth.clamp(frac, 0.0f, 1.0f));
        int col = frac >= 0.99f ? readyCol : 0xFF888888;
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