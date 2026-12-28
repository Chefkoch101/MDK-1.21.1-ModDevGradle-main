package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.Random;

/**
 * 100% Stealth Client-Side NeuraLink Hallucination Engine:
 * - Renders a purely local peripheral-vision phantom using the Psychologist's real skin, armor & TaCZ main weapon
 * - Spawns 35-55 deg to the victim's left/right on real solid floor with line-of-sight
 * - Vanishes silently ~170ms after direct crosshair contact (or instantly if shot at!)
 * - Plays subtle directional footsteps, clicks & distant voices with ZERO HUD warnings or alarm beeps
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class PsychologistClientController {
    private static final Random RNG = new Random();

    @Nullable private static PsychologistTripPayload activeTrip = null;
    private static long tripEndsAtMs = 0L;

    // Local render-only phantom entity (never added to world, invisible to everyone else)
    @Nullable private static HoloDecoyEntity activePhantom = null;
    private static long phantomSpawnedAtMs = 0L;
    private static long phantomMaxLifeUntilMs = 0L;
    private static long phantomLookedAtUntilMs = 0L;
    private static long nextPhantomSpawnAfterMs = 0L;
    private static long nextSoundAtMs = 0L;

    // Buff #5: Stealth Fake-HUD Mindgame Interference state
    private static int fakeHudPulsesRemaining = 0;
    private static long nextFakeHudAtMs = 0L;
    private static int activeFakeHudType = -1; // 0 = Fake Hit Indicator, 1 = Fake Spotted, 2 = Fake Footprints Scanned
    private static long fakeHudStartMs = 0L;
    private static long fakeHudEndsMs = 0L;
    private static float fakeHitAngleRad = 0.0f;

    private PsychologistClientController() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clearAll();
    }

    public static void clearAll() {
        activeTrip = null;
        tripEndsAtMs = 0L;
        activePhantom = null;
        phantomSpawnedAtMs = 0L;
        phantomMaxLifeUntilMs = 0L;
        phantomLookedAtUntilMs = 0L;
        nextPhantomSpawnAfterMs = 0L;
        nextSoundAtMs = 0L;
        fakeHudPulsesRemaining = 0;
        nextFakeHudAtMs = 0L;
        activeFakeHudType = -1;
        fakeHudStartMs = 0L;
        fakeHudEndsMs = 0L;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null) {
            clearAll();
            return;
        }

        // Consume any newly arrived stealth trip packet
        PsychologistTripPayload incoming = PsychologistClientState.consumePendingTrip();
        if (incoming != null) {
            long now = System.currentTimeMillis();
            activeTrip = incoming;
            tripEndsAtMs = now + Math.max(2500L, incoming.durationTicks() * 50L);
            activePhantom = null;
            phantomLookedAtUntilMs = 0L;
            nextPhantomSpawnAfterMs = now + 250L; // Spawn first corner-of-eye mirage almost immediately
            nextSoundAtMs = now + 600L + RNG.nextInt(900);
            if (Wave8Config.PSYCH_FAKE_HUD_ENABLED.get()
                    && (!incoming.teamWide() || Wave8Config.PSYCH_FAKE_HUD_ON_TEAM_HACK.get())) {
                int maxP = Math.max(1, Wave8Config.PSYCH_FAKE_HUD_MAX_PULSES.get());
                fakeHudPulsesRemaining = incoming.teamWide() ? 1 : (1 + RNG.nextInt(maxP));
                nextFakeHudAtMs = now + 1200L + RNG.nextInt(1800);
            } else {
                fakeHudPulsesRemaining = 0;
            }
            activeFakeHudType = -1;
        }

        if (activeTrip == null) return;
        long now = System.currentTimeMillis();
        if (now >= tripEndsAtMs || !player.isAlive() || player.isSpectator()) {
            clearAll();
            return;
        }

        // 1. Directional phantom footsteps & faint voices (no alarm/hack sounds!)
        if (now >= nextSoundAtMs) {
            nextSoundAtMs = now + 1700L + RNG.nextInt(1900);
            playDirectionalHallucinationSound(level, player);
        }

        // 1b. Buff #5: Trigger delayed Fake-HUD mindgame pulse (makes victim look away or doubt intel)
        if (activeFakeHudType >= 0 && now >= fakeHudEndsMs) {
            activeFakeHudType = -1;
        }
        if (activeFakeHudType < 0 && fakeHudPulsesRemaining > 0 && now >= nextFakeHudAtMs) {
            fakeHudPulsesRemaining--;
            triggerFakeHudPulse(level, player, now);
            nextFakeHudAtMs = now + 3200L + RNG.nextInt(2600);
        }

        // 2. Manage active peripheral mirage
        if (activePhantom != null) {
            if (now >= phantomMaxLifeUntilMs) {
                despawnPhantom(now);
            } else {
                // Keep phantom facing the victim naturally
                Vec3 toVictim = player.position().subtract(activePhantom.position());
                float yaw = (float) (Mth.atan2(toVictim.z, toVictim.x) * (180.0 / Math.PI)) - 90.0f;
                activePhantom.setYRot(yaw);
                activePhantom.yRotO = yaw;
                activePhantom.yBodyRot = yaw;
                activePhantom.yBodyRotO = yaw;
                activePhantom.yHeadRot = yaw;
                activePhantom.yHeadRotO = yaw;
                activePhantom.setXRot(0.0f);
                activePhantom.xRotO = 0.0f;

                // Check if victim has turned their crosshair directly onto the phantom
                double angleDeg = computeLookAngleDeg(player, activePhantom.position().add(0.0, 1.15, 0.0));
                if (angleDeg <= 16.5) {
                    if (phantomLookedAtUntilMs == 0L) {
                        // Brief 170ms glimpse so the victim either flinches/fires OR reads the weapon/kit
                        phantomLookedAtUntilMs = now + 170L;
                    } else if (now >= phantomLookedAtUntilMs) {
                        despawnPhantom(now);
                    }
                } else if (activePhantom.position().distanceToSqr(player.position()) > 16.0 * 16.0) {
                    despawnPhantom(now);
                }
            }
        } else if (now >= nextPhantomSpawnAfterMs) {
            trySpawnPeripheralPhantom(level, player, now);
        }
    }

    private static void triggerFakeHudPulse(ClientLevel level, LocalPlayer player, long now) {
        int roll = RNG.nextInt(3);
        activeFakeHudType = roll;
        fakeHudStartMs = now;
        if (roll == 0) {
            // Fake directional shot/damage indicator from behind or flank (95..265 deg off-center)
            fakeHudEndsMs = now + 1150L;
            float deg = 95.0f + RNG.nextFloat() * 170.0f;
            fakeHitAngleRad = deg * Mth.DEG_TO_RAD;
            double worldYaw = Math.toRadians(player.getYRot()) + fakeHitAngleRad;
            double sx = player.getX() - Math.sin(worldYaw) * 2.2;
            double sz = player.getZ() + Math.cos(worldYaw) * 2.2;
            level.playLocalSound(sx, player.getEyeY(), sz,
                    SoundEvents.ARROW_HIT, SoundSource.PLAYERS, 0.35f, 1.55f, false);
        } else if (roll == 1) {
            // Fake Drone "YOU HAVE BEEN SPOTTED" warning banner
            fakeHudEndsMs = now + 1950L;
            level.playLocalSound(player.getX(), player.getEyeY(), player.getZ(),
                    SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.65f, 0.6f, false);
        } else {
            // Fake Jackal "FOOTPRINTS SCANNED" alert banner
            fakeHudEndsMs = now + 2050L;
            level.playLocalSound(player.getX(), player.getEyeY(), player.getZ(),
                    SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.62f, 0.65f, false);
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (activeFakeHudType < 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.player.isSpectator()) return;
        long now = System.currentTimeMillis();
        if (now >= fakeHudEndsMs) {
            activeFakeHudType = -1;
            return;
        }

        GuiGraphics gg = event.getGuiGraphics();
        int w = gg.guiWidth();
        int h = gg.guiHeight();
        int cx = w / 2;
        int cy = h / 2;
        float progress = Mth.clamp((now - fakeHudStartMs) / (float) Math.max(1L, fakeHudEndsMs - fakeHudStartMs), 0.0f, 1.0f);

        if (activeFakeHudType == 0) {
            // Convincing red directional hit chevron/arc around crosshair at fakeHitAngleRad
            float fade = progress < 0.25f ? 1.0f : Mth.clamp(1.0f - (progress - 0.25f) / 0.75f, 0.0f, 1.0f);
            int alpha = Mth.clamp(Math.round(fade * 220.0f), 10, 230) << 24;
            int coreCol = alpha | 0xFF2828;
            int edgeCol = ((Mth.clamp(Math.round(fade * 120.0f), 8, 140)) << 24) | 0xFF5533;
            float radius = 34.0f;
            for (int step = -5; step <= 5; step++) {
                float a = fakeHitAngleRad + step * 0.075f;
                int px = cx + Math.round(Mth.sin(a) * radius);
                int py = cy - Math.round(Mth.cos(a) * radius);
                int thick = Math.abs(step) <= 2 ? 3 : 2;
                gg.fill(px - thick, py - thick, px + thick, py + thick, Math.abs(step) <= 2 ? coreCol : edgeCol);
            }
            // Subtle brief red directional screen-edge flash on that flank
            int sideAlpha = Mth.clamp(Math.round(fade * 42.0f), 0, 50) << 24;
            if (Mth.sin(fakeHitAngleRad) < -0.2f) {
                gg.fill(0, 0, 14, h, sideAlpha | 0xCC1818);
            } else if (Mth.sin(fakeHitAngleRad) > 0.2f) {
                gg.fill(w - 14, 0, w, h, sideAlpha | 0xCC1818);
            }
        } else {
            // Fake "YOU HAVE BEEN SPOTTED" or "FOOTPRINTS SCANNED" banner with subtle glitch fade-out
            boolean glitchSkip = progress > 0.78f && ((now / 55L) & 1L) == 0L;
            if (glitchSkip) return;
            String key = activeFakeHudType == 1 ? "hud.breachable.psych.fake_spotted" : "hud.breachable.psych.fake_scanned";
            String txt = I18n.get(key);
            int tw = mc.font.width(txt);
            int bx = cx - tw / 2 - 10;
            int by = cy - 48;
            int bg = activeFakeHudType == 1 ? 0xCC2E0608 : 0xCC220A2E;
            int border = activeFakeHudType == 1 ? 0xEEFF3333 : 0xEECC55FF;
            int textCol = activeFakeHudType == 1 ? 0xFFFF5555 : 0xFFEE88FF;
            gg.fill(bx, by, bx + tw + 20, by + 16, bg);
            gg.renderOutline(bx, by, tw + 20, 16, border);
            gg.drawCenteredString(mc.font, txt, cx, by + 4, textCol);
        }
    }

    /** If the victim panic-fires at the mirage, dissolve it immediately while their real shot gives them away. */
    @SubscribeEvent
    public static void onMouseClick(InputEvent.MouseButton.Pre event) {
        if (event.getAction() != GLFW.GLFW_PRESS || event.getButton() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return;
        if (activePhantom == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;

        double angleDeg = computeLookAngleDeg(mc.player, activePhantom.position().add(0.0, 1.15, 0.0));
        if (angleDeg <= 24.0) {
            despawnPhantom(System.currentTimeMillis());
        }
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        if (activePhantom == null || EchoVisorClientState.isBlindActive()) return;

        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) return;

        Vec3 camPos = event.getCamera().getPosition();
        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);

        BlockPos lightPos = BlockPos.containing(activePhantom.getX(), activePhantom.getEyeY(), activePhantom.getZ());
        int packedLight = LevelRenderer.getLightColor(level, lightPos);

        ps.pushPose();
        dispatcher.render(
                activePhantom,
                activePhantom.getX() - camPos.x,
                activePhantom.getY() - camPos.y,
                activePhantom.getZ() - camPos.z,
                activePhantom.getYRot(),
                partialTick,
                ps,
                buffer,
                packedLight
        );
        ps.popPose();
        buffer.endBatch();
    }

    private static void despawnPhantom(long now) {
        activePhantom = null;
        phantomLookedAtUntilMs = 0L;
        nextPhantomSpawnAfterMs = now + 2200L + RNG.nextInt(1800);
    }

    private static void trySpawnPeripheralPhantom(ClientLevel level, LocalPlayer player, long now) {
        if (activeTrip == null) return;
        Vec3 eye = player.getEyePosition();
        float baseYawRad = (float) Math.toRadians(player.getYRot());
        Vec3 forward = new Vec3(-Mth.sin(baseYawRad), 0.0, Mth.cos(baseYawRad)).normalize();

        // Try 14 candidate spots 35-55 degrees left or right in the victim's peripheral vision
        int sideStart = RNG.nextBoolean() ? 1 : -1;
        for (int attempt = 0; attempt < 14; attempt++) {
            int side = (attempt % 2 == 0) ? sideStart : -sideStart;
            double deg = 35.0 + RNG.nextDouble() * 22.0; // 35°..57° peripheral angle
            double rad = Math.toRadians(deg * side);
            double cos = Math.cos(rad);
            double sin = Math.sin(rad);

            Vec3 dir = new Vec3(
                    forward.x * cos - forward.z * sin,
                    0.0,
                    forward.x * sin + forward.z * cos
            ).normalize();

            double dist = 4.5 + RNG.nextDouble() * 5.0; // 4.5..9.5 blocks away
            double cx = player.getX() + dir.x * dist;
            double cz = player.getZ() + dir.z * dist;

            // Find real solid floor near player's Y level (-2..+2 blocks)
            BlockPos standPos = findStandableFloor(level, Mth.floor(cx), Mth.floor(player.getY()), Mth.floor(cz));
            if (standPos == null) continue;

            Vec3 spawnPos = new Vec3(standPos.getX() + 0.5, standPos.getY(), standPos.getZ() + 0.5);
            Vec3 phantomEye = spawnPos.add(0.0, 1.5, 0.0);

            // Require clear line-of-sight so the mirage actually appears in the victim's room/corridor
            BlockHitResult hit = level.clip(new ClipContext(
                    eye, phantomEye, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
            ));
            if (hit.getType() != HitResult.Type.MISS) continue;

            HoloDecoyEntity mirage = new HoloDecoyEntity(Breachable.HOLO_DECOY_ENTITY.get(), level);
            mirage.configureClientPhantom(
                    activeTrip.mirageOwnerUuid(),
                    activeTrip.mainWeapon(),
                    activeTrip.headArmor(),
                    activeTrip.chestArmor(),
                    activeTrip.legsArmor(),
                    activeTrip.feetArmor()
            );

            Vec3 toVictim = player.position().subtract(spawnPos);
            float yaw = (float) (Mth.atan2(toVictim.z, toVictim.x) * (180.0 / Math.PI)) - 90.0f;
            mirage.setPos(spawnPos.x, spawnPos.y, spawnPos.z);
            mirage.xo = spawnPos.x;
            mirage.yo = spawnPos.y;
            mirage.zo = spawnPos.z;
            mirage.setYRot(yaw);
            mirage.yRotO = yaw;
            mirage.yBodyRot = yaw;
            mirage.yBodyRotO = yaw;
            mirage.yHeadRot = yaw;
            mirage.yHeadRotO = yaw;

            activePhantom = mirage;
            phantomSpawnedAtMs = now;
            phantomMaxLifeUntilMs = now + 2800L + RNG.nextInt(1400);
            phantomLookedAtUntilMs = 0L;

            // Play one quiet footstep right at the mirage's spot to pull the victim's attention there
            level.playLocalSound(spawnPos.x, spawnPos.y, spawnPos.z, SoundEvents.STONE_STEP, SoundSource.PLAYERS, 0.65f, 0.92f + RNG.nextFloat() * 0.14f, false);
            return;
        }

        // Retry shortly if victim is staring straight into a tight wall corner
        nextPhantomSpawnAfterMs = now + 450L;
    }

    @Nullable
    private static BlockPos findStandableFloor(ClientLevel level, int x, int baseY, int z) {
        int[] offsets = {0, -1, 1, -2, 2};
        for (int dy : offsets) {
            BlockPos pos = new BlockPos(x, baseY + dy, z);
            BlockPos below = pos.below();
            BlockPos above = pos.above();
            if (!level.getBlockState(below).isSolid()) continue;
            if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) continue;
            if (!level.getBlockState(above).getCollisionShape(level, above).isEmpty()) continue;
            return pos;
        }
        return null;
    }

    private static double computeLookAngleDeg(LocalPlayer player, Vec3 targetPos) {
        Vec3 look = player.getLookAngle().normalize();
        Vec3 toTarget = targetPos.subtract(player.getEyePosition()).normalize();
        double dot = Mth.clamp(look.dot(toTarget), -1.0, 1.0);
        return Math.toDegrees(Math.acos(dot));
    }

    private static void playDirectionalHallucinationSound(ClientLevel level, LocalPlayer player) {
        // Place sound behind or to the flank of the victim (90-170 deg off-axis)
        float baseYawRad = (float) Math.toRadians(player.getYRot());
        double side = RNG.nextBoolean() ? 1.0 : -1.0;
        double offsetRad = Math.toRadians(side * (95.0 + RNG.nextDouble() * 75.0));
        double ang = baseYawRad + offsetRad;
        double dist = 2.8 + RNG.nextDouble() * 4.0;
        double sx = player.getX() - Math.sin(ang) * dist;
        double sy = player.getY() + 0.5;
        double sz = player.getZ() + Math.cos(ang) * dist;

        int pick = RNG.nextInt(4);
        if (pick == 0) {
            level.playLocalSound(sx, sy, sz, SoundEvents.STONE_STEP, SoundSource.PLAYERS, 0.65f, 0.9f + RNG.nextFloat() * 0.18f, false);
        } else if (pick == 1) {
            level.playLocalSound(sx, sy, sz, SoundEvents.WOOD_STEP, SoundSource.PLAYERS, 0.60f, 0.88f + RNG.nextFloat() * 0.16f, false);
        } else if (pick == 2) {
            level.playLocalSound(sx, sy, sz, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.PLAYERS, 0.32f, 1.48f, false);
        } else {
            // Subtle eerie whisper from behind
            level.playLocalSound(sx, sy + 0.8, sz, SoundEvents.VEX_AMBIENT, SoundSource.PLAYERS, 0.24f, 0.52f + RNG.nextFloat() * 0.12f, false);
        }
    }
}
