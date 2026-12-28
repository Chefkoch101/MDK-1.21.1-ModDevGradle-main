package com.example.breachable;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Full Shader-Compatible Blind NeuraLink Echo Visor Renderer (Wave 27):
 * 1. Pitch-black world blackout in AFTER_LEVEL (preserves real world depth buffer & keeps TaCZ first-person gun + red-dot reticle visible!)
 * 2. Depth-occluded 3D structural wall/door/corner/breach-hole sonar (passive close awareness + expanding [H] Echo-Ping wave + sound-lit walls!)
 * 3. Through-wall 3D acoustic wallhack: enemy humanoid 3D silhouettes (color-coded by gunshot/sprint/walk/scanner), gadgets, drones, and client PlaySoundEvent instant rings!
 * 4. Always-on cyan NeuraLink 3D teammate wireframes + projected name/distance HUD tags.
 * 5. Complete IR / Thermal Optic Block for TaCZ thermal scopes, Superb Warfare thermal/NVG overlays, and Breachable M99-HE Sniper thermal mode.
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class EchoVisorClientRenderer {
    public static final KeyMapping KEY_ECHO_PING = new KeyMapping(
            "key.breachable.echo_ping",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_H,
            "key.categories.breachable"
    );

    private static final Matrix4f LAST_MODEL_VIEW = new Matrix4f();
    private static final Matrix4f LAST_PROJECTION = new Matrix4f();
    private static Vec3 lastCamPos = Vec3.ZERO;
    private static boolean hasMatrix = false;

    // Cached structural edges: 6 floats per segment [x1, y1, z1, x2, y2, z2]
    private static float[] cachedEdges = new float[0];
    private static int cachedEdgeCount = 0;
    private static float[] cachedFloorEdges = new float[0];
    private static int cachedFloorEdgeCount = 0;
    private static float[] cachedDropEdges = new float[0];
    private static int cachedDropEdgeCount = 0;
    private static BlockPos lastScanCenter = null;
    private static long lastScanMs = 0L;
    private static int lastScanRadius = 0;
    private static long lastSelfStepWaveMs = 0L;
    private static long lastAutoPingMs = 0L;

    // Reflection cache for TaCZ / SBW thermal scope inspection
    private static boolean taczReflectInit = false;
    @Nullable private static Class<?> cIGun;
    @Nullable private static Class<?> cAttachmentType;
    @Nullable private static Object enumScope;
    @Nullable private static Method mGetAttachmentId;
    @Nullable private static Class<?> cIClientGunOp;
    @Nullable private static Method mGetAimingProgress;

    private static boolean irOpticBlockedNow = false;

    private EchoVisorClientRenderer() {}

    @EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModEvents {
        private ModEvents() {}

        @SubscribeEvent
        public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
            event.register(KEY_ECHO_PING);
        }
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        EchoVisorClientState.clear();
        cachedEdgeCount = 0;
        cachedFloorEdgeCount = 0;
        cachedDropEdgeCount = 0;
        lastScanCenter = null;
        hasMatrix = false;
        irOpticBlockedNow = false;
        lastAutoPingMs = 0L;
    }

    /** Captures EVERY client sound (TaCZ, Superb Warfare, Presence Footsteps, Vanilla) for zero-latency acoustic ripples! */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onPlaySound(PlaySoundEvent event) {
        if (!EchoVisorClientState.isBlindActive()) return;
        SoundInstance sound = event.getSound();
        if (sound == null) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null) return;

        ResourceLocation loc = sound.getLocation();
        String ns = loc.getNamespace().toLowerCase(Locale.ROOT);
        String path = loc.getPath().toLowerCase(Locale.ROOT);
        if (path.contains("music") || path.contains("ambient") || path.contains("weather")
                || path.contains("ui.button") || path.contains("beacon.activate")) {
            return;
        }

        if (sound.isRelative()) {
            // Player's own footstep or subtle movement triggers a soft local passive echo ripple!
            if (isStepSound(ns, path)) {
                long now = System.currentTimeMillis();
                if (now - lastSelfStepWaveMs > 520L) {
                    lastSelfStepWaveMs = now;
                    EchoVisorClientState.spawnSonarWave(
                            player.position().add(0.0, 0.25, 0.0),
                            Wave8Config.ECHO_VISOR_PASSIVE_WALL_RANGE.get().floatValue() + 2.5F,
                            11.0F, 0.14F, 0.72F, 1.0F, 820L
                    );
                }
            }
            return;
        }

        double sx = sound.getX();
        double sy = sound.getY();
        double sz = sound.getZ();
        double dSq = player.position().distanceToSqr(sx, sy, sz);
        double maxR = Wave8Config.ECHO_VISOR_HEARING_RANGE.get();
        if (dSq > maxR * maxR) return;

        // Player's own footsteps at feet -> soft blue local echo wave instead of red ping!
        if (dSq < 2.2 && isStepSound(ns, path)) {
            long now = System.currentTimeMillis();
            if (now - lastSelfStepWaveMs > 520L) {
                lastSelfStepWaveMs = now;
                EchoVisorClientState.spawnSonarWave(
                        new Vec3(sx, sy + 0.15, sz),
                        Wave8Config.ECHO_VISOR_PASSIVE_WALL_RANGE.get().floatValue() + 2.5F,
                        11.0F, 0.14F, 0.72F, 1.0F, 820L
                );
            }
            return;
        }

        // Ignore suppressed footsteps from players using SilentStep
        if (isStepSound(ns, path)) {
            for (Player p : level.players()) {
                if (p.isSilent() && p.position().distanceToSqr(sx, sy, sz) < 3.0) {
                    return;
                }
            }
        }

        byte cat;
        long durMs;
        if (path.contains("explode") || path.contains("explosion") || path.contains("boom") || path.contains("detonat")) {
            cat = 6;
            durMs = 2400L;
            EchoVisorClientState.spawnSonarWave(new Vec3(sx, sy, sz), 11.0F, 18.0F, 1.0F, 0.22F, 0.16F, 1100L);
        } else if ("tacz".equals(ns) || "superbwarfare".equals(ns) || "scguns".equals(ns)
                || path.contains("shoot") || path.contains("gun") || path.contains("silence")) {
            if (path.contains("reload") || path.contains("draw") || path.contains("bolt") || path.contains("mag") || path.contains("dry_fire")) {
                cat = 1;
                durMs = 1100L;
            } else {
                cat = 0;
                durMs = 2000L;
                // Gunshot illuminates surrounding walls in crimson!
                if (dSq > 2.5) {
                    EchoVisorClientState.spawnSonarWave(new Vec3(sx, sy, sz), 6.5F, 15.0F, 1.0F, 0.22F, 0.20F, 850L);
                } else {
                    // Own gunshot illuminates your immediate room briefly!
                    EchoVisorClientState.spawnSonarWave(new Vec3(sx, sy, sz), 9.5F, 18.0F, 0.45F, 0.85F, 1.0F, 750L);
                    return;
                }
            }
        } else if (isStepSound(ns, path)) {
            cat = 2;
            durMs = 780L;
        } else if (path.contains("door") || path.contains("trapdoor") || path.contains("break")
                || path.contains("place") || path.contains("glass") || path.contains("wood") || path.contains("hurt")) {
            cat = 1;
            durMs = 1150L;
        } else {
            cat = 4;
            durMs = 900L;
        }

        EchoVisorClientState.addLocalPing(sx, sy, sz, cat, 1.0F, durMs);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null) {
            irOpticBlockedNow = false;
            return;
        }

        if (!EchoVisorClientState.isBlindActive()) {
            irOpticBlockedNow = false;
            lastAutoPingMs = 0L;
            return;
        }

        long now = System.currentTimeMillis();
        EchoVisorSyncPayload sync = EchoVisorClientState.getSynced();

        // 1A. Automatic periodic Echo-Ping sonar wave (configurable interval, default 3.0s = 60 ticks!)
        if (Wave8Config.ECHO_VISOR_AUTO_PING_ENABLED.get() && !sync.jammed() && sync.overloadTicks() <= 0) {
            long intervalMs = Math.max(500L, Wave8Config.ECHO_VISOR_AUTO_PING_INTERVAL_TICKS.get() * 50L);
            if (lastAutoPingMs == 0L || (now - lastAutoPingMs) >= intervalMs) {
                lastAutoPingMs = now;
                float pingRadius = Wave8Config.ECHO_VISOR_PING_RADIUS.get().floatValue();
                long waveDurMs = Math.min(2400L, Math.max(1100L, intervalMs - 150L));
                EchoVisorClientState.spawnSonarWave(
                        player.getEyePosition(), pingRadius, 22.0F,
                        0.32F, 0.96F, 1.0F, waveDurMs
                );
                rebuildEdgeCache(level, player.blockPosition(), Math.min(20, (int) Math.ceil(pingRadius)));
                level.playLocalSound(player.getX(), player.getY(), player.getZ(),
                        SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.24F, 1.68F, false);
                // Always trigger server-side LoS sweep for stationary/crouching enemies (world sound obeys config!)
                PacketDistributor.sendToServer(new EchoPingActionPayload(false));
            }
        }

        // 1B. Manual [H] Echo-Ping key press (still works anytime for an instant manual sweep!)
        while (KEY_ECHO_PING.consumeClick()) {
            if (!sync.jammed() && sync.pingCooldownTicks() <= 0) {
                PacketDistributor.sendToServer(new EchoPingActionPayload(true));
                lastAutoPingMs = now;
                float pingRadius = Wave8Config.ECHO_VISOR_PING_RADIUS.get().floatValue();
                EchoVisorClientState.spawnSonarWave(
                        player.getEyePosition(), pingRadius, 22.0F,
                        0.32F, 0.96F, 1.0F, 2400L
                );
                // Force immediate expanded wall cache rebuild for the full ping radius!
                rebuildEdgeCache(level, player.blockPosition(), Math.min(20, (int) Math.ceil(pingRadius)));
            } else {
                level.playLocalSound(player.getX(), player.getY(), player.getZ(),
                        SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.4F, 0.55F, false);
            }
        }

        // 2. Refresh structural wall edge cache smoothly (every ~280ms or after moving > 1.25 blocks)
        boolean hasActiveWideWave = false;
        for (EchoVisorClientState.SonarWave w : EchoVisorClientState.getActiveWaves(now)) {
            if (w.maxRadius() > 11.0F) {
                hasActiveWideWave = true;
                break;
            }
        }
        int desiredRadius = hasActiveWideWave
                ? Math.min(20, (int) Math.ceil(Wave8Config.ECHO_VISOR_PING_RADIUS.get()))
                : Math.max(8, Math.min(16, (int) Math.ceil(Wave8Config.ECHO_VISOR_PASSIVE_WALL_RANGE.get() + 4.0)));

        BlockPos curPos = player.blockPosition();
        if (lastScanCenter == null
                || curPos.distSqr(lastScanCenter) >= 2.0
                || desiredRadius > lastScanRadius
                || (now - lastScanMs) > 320L) {
            rebuildEdgeCache(level, curPos, desiredRadius);
        }

        // 3. Evaluate whether player is currently aiming through a blocked IR / Thermal optic!
        irOpticBlockedNow = Wave8Config.ECHO_VISOR_BLOCK_THERMAL_SCOPES.get() && isUsingBlockedIrOptic(mc, player);
    }

    /** Pitch-black fog backup so sky/distant chunks never bleed through. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        if (!EchoVisorClientState.isBlindActive()) return;
        event.setRed(0.008F);
        event.setGreen(0.014F);
        event.setBlue(0.024F);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (!EchoVisorClientState.isBlindActive()) return;
        event.setNearPlaneDistance(0.05F);
        event.setFarPlaneDistance(0.25F);
        event.setCanceled(true);
    }

    /** Cancels Superb Warfare / mod thermal & night-vision HUD layers whenever Echo Visor is active! */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderGuiLayerPre(RenderGuiLayerEvent.Pre event) {
        if (!Wave8Config.ECHO_VISOR_BLOCK_THERMAL_SCOPES.get()) return;
        if (!EchoVisorClientState.isBlindActive()) return;
        String id = event.getName().toString().toLowerCase(Locale.ROOT);
        if (id.contains("thermal") || id.contains("night_vision") || id.contains("nvg") || id.contains("infrared")) {
            event.setCanceled(true);
        }
    }

    /**
     * Core 3D Shader-Safe NeuraLink Echo World Pass:
     * Runs at AFTER_LEVEL (after Iris/Vanilla world pass, BEFORE First-Person TaCZ gun & red-dot sight!).
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        if (!EchoVisorClientState.isBlindActive()) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return;

        LAST_MODEL_VIEW.set(event.getModelViewMatrix());
        LAST_PROJECTION.set(event.getProjectionMatrix());
        lastCamPos = event.getCamera().getPosition();
        hasMatrix = true;

        long now = System.currentTimeMillis();
        EchoVisorSyncPayload sync = EchoVisorClientState.getSynced();
        List<EchoVisorClientState.SonarWave> waves = EchoVisorClientState.getActiveWaves(now);
        List<EchoVisorClientState.LocalAcousticPing> localPings = EchoVisorClientState.getActiveLocalPings(now);

        Matrix4fStack mvStack = RenderSystem.getModelViewStack();
        mvStack.pushMatrix();
        mvStack.set(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();

        try {
            // =========================================================================
            // PASS 1: PITCH-BLACK OPTICAL BLACKOUT (100% Iris Shader & Vanilla safe!)
            // Uses disableDepthTest + depthMask(false) so the real world depth buffer stays intact!
            // =========================================================================
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);

            PoseStack ps = event.getPoseStack();
            ps.pushPose();
            Matrix4f camMat = ps.last().pose();
            BufferBuilder quadBuf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            emitBlackoutCube(quadBuf, camMat, 0.28F, 0.008F, 0.014F, 0.024F, 1.0F);
            MeshData blackoutMesh = quadBuf.build();
            if (blackoutMesh != null) {
                BufferUploader.drawWithShader(blackoutMesh);
            }
            ps.popPose();

            // =========================================================================
            // PASS 2: DEPTH-OCCLUDED 3D STRUCTURAL ROOM & WALL EDGE SONAR
            // Walls in front naturally occlude walls behind them! Doorways & breach holes shine through!
            // =========================================================================
            ps.pushPose();
            ps.translate(-lastCamPos.x, -lastCamPos.y, -lastCamPos.z);
            Matrix4f worldMat = ps.last().pose();

            double passiveRange = Wave8Config.ECHO_VISOR_PASSIVE_WALL_RANGE.get();
            boolean jammed = sync.jammed();

            if (cachedEdgeCount > 0 && !jammed) {
                RenderSystem.enableDepthTest();
                RenderSystem.depthFunc(GL11.GL_LEQUAL);
                RenderSystem.depthMask(false);
                RenderSystem.setShader(GameRenderer::getRendertypeLinesShader);
                RenderSystem.lineWidth(2.0F);

                BufferBuilder wallBuf = Tesselator.getInstance().begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL);
                boolean hasWallLines = false;

                double camX = lastCamPos.x, camY = lastCamPos.y, camZ = lastCamPos.z;
                for (int i = 0; i < cachedEdgeCount; i++) {
                    int idx = i * 6;
                    float x1 = cachedEdges[idx];
                    float y1 = cachedEdges[idx + 1];
                    float z1 = cachedEdges[idx + 2];
                    float x2 = cachedEdges[idx + 3];
                    float y2 = cachedEdges[idx + 4];
                    float z2 = cachedEdges[idx + 5];

                    double mx = (x1 + x2) * 0.5;
                    double my = (y1 + y2) * 0.5;
                    double mz = (z1 + z2) * 0.5;

                    double dxCam = mx - camX;
                    double dyCam = my - camY;
                    double dzCam = mz - camZ;
                    double distCam = Math.sqrt(dxCam * dxCam + dyCam * dyCam + dzCam * dzCam);

                    float bestA = 0.0F;
                    float bestR = 0.12F, bestG = 0.58F, bestB = 0.92F;

                    // A. Permanent close-range room edge sonar (effortless navigation & leaning!)
                    if (distCam < passiveRange) {
                        float t = (float) (1.0 - distCam / passiveRange);
                        bestA = 0.16F + 0.42F * t * t;
                    }

                    // B. Expanding sonar waves (player footsteps, [H] Echo-Ping, gunshots, explosions!)
                    for (int wIdx = 0; wIdx < waves.size(); wIdx++) {
                        EchoVisorClientState.SonarWave w = waves.get(wIdx);
                        float elapsedSec = (now - w.createdMs()) * 0.001F;
                        float waveR = elapsedSec * w.speedBlocksPerSec();
                        if (waveR > w.maxRadius() + 2.5F) continue;
                        double dW = Math.sqrt((mx - w.x()) * (mx - w.x()) + (my - w.y()) * (my - w.y()) + (mz - w.z()) * (mz - w.z()));
                        float band = 2.6F;
                        float diff = Math.abs((float) dW - waveR);
                        if (diff < band) {
                            float life = 1.0F - Mth.clamp((now - w.createdMs()) / (float) w.durationMs(), 0.0F, 1.0F);
                            float ring = (1.0F - diff / band) * life * 0.92F;
                            if (ring > bestA) {
                                bestA = ring;
                                bestR = w.r();
                                bestG = w.g();
                                bestB = w.b();
                            }
                        } else if (dW < waveR && w.maxRadius() > 12.0F) {
                            // Subtle lingering architectural outline behind the active [H] Echo-Ping sweep
                            float life = 1.0F - Mth.clamp((now - w.createdMs()) / (float) w.durationMs(), 0.0F, 1.0F);
                            float trail = life * 0.36F;
                            if (trail > bestA) {
                                bestA = trail;
                                bestR = w.r() * 0.75F;
                                bestG = w.g() * 0.85F;
                                bestB = w.b();
                            }
                        }
                    }

                    // C. Server sound sources briefly illuminate surrounding wall edges within 4.2 blocks!
                    List<EchoVisorSyncPayload.SoundEntry> srvSounds = sync.sounds();
                    for (int sIdx = 0; sIdx < srvSounds.size(); sIdx++) {
                        EchoVisorSyncPayload.SoundEntry se = srvSounds.get(sIdx);
                        if (se.category() == 4 || se.category() == 5) continue; // Only loud actions/scanners light walls
                        double dSqS = (mx - se.x()) * (mx - se.x()) + (my - (se.y() + 0.8)) * (my - (se.y() + 0.8)) + (mz - se.z()) * (mz - se.z());
                        double lightR = (se.category() == 0 || se.category() == 6) ? 5.2 : 3.4;
                        if (dSqS < lightR * lightR) {
                            float life = 1.0F - Mth.clamp(se.ageTicks() / (float) se.maxTicks(), 0.0F, 1.0F);
                            float falloff = 1.0F - (float) (Math.sqrt(dSqS) / lightR);
                            float contrib = life * falloff * 0.78F;
                            if (contrib > bestA) {
                                bestA = contrib;
                                float[] rgb = colorForCategory(se.category());
                                bestR = rgb[0];
                                bestG = rgb[1];
                                bestB = rgb[2];
                            }
                        }
                    }

                    if (bestA < 0.04F) continue;

                    // Nudge segment 0.018 blocks toward camera so edges never Z-fight against depth buffer!
                    double invD = distCam > 0.05 ? (0.018 / distCam) : 0.0;
                    float ox = (float) (-dxCam * invD);
                    float oy = (float) (-dyCam * invD);
                    float oz = (float) (-dzCam * invD);

                    emitLine(wallBuf, worldMat, x1 + ox, y1 + oy, z1 + oz, x2 + ox, y2 + oy, z2 + oz,
                            bestR, bestG, bestB, Mth.clamp(bestA, 0.0F, 1.0F));
                    hasWallLines = true;
                }

                if (hasWallLines) {
                    MeshData wallMesh = wallBuf.build();
                    if (wallMesh != null) {
                        BufferUploader.drawWithShader(wallMesh);
                    }
                } else {
                    MeshData empty = wallBuf.build();
                    if (empty != null) empty.close();
                }
            }

            // PASS 2B: ELEVATED FLOOR GRID & REAL COLLISION BOXES (stairs/slabs/cover) + HIGH-CONTRAST DROP-OFFS/HATCHES
            if ((cachedFloorEdgeCount > 0 || cachedDropEdgeCount > 0) && !jammed) {
                RenderSystem.enableDepthTest();
                RenderSystem.depthFunc(GL11.GL_LEQUAL);
                RenderSystem.depthMask(false);
                RenderSystem.setShader(GameRenderer::getRendertypeLinesShader);
                RenderSystem.lineWidth(2.2F);

                BufferBuilder floorBuf = Tesselator.getInstance().begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL);
                boolean hasFloorLines = false;
                double camX = lastCamPos.x, camY = lastCamPos.y, camZ = lastCamPos.z;
                double floorVisRange = Math.max(passiveRange + 3.0, 10.5);

                for (int i = 0; i < cachedFloorEdgeCount; i++) {
                    int idx = i * 6;
                    float x1 = cachedFloorEdges[idx], y1 = cachedFloorEdges[idx + 1], z1 = cachedFloorEdges[idx + 2];
                    float x2 = cachedFloorEdges[idx + 3], y2 = cachedFloorEdges[idx + 4], z2 = cachedFloorEdges[idx + 5];
                    double mx = (x1 + x2) * 0.5, my = (y1 + y2) * 0.5, mz = (z1 + z2) * 0.5;
                    double dxCam = mx - camX, dyCam = my - camY, dzCam = mz - camZ;
                    double distCam = Math.sqrt(dxCam * dxCam + dyCam * dyCam + dzCam * dzCam);

                    float alpha = 0.0F;
                    if (distCam < floorVisRange) {
                        float t = (float) (1.0 - distCam / floorVisRange);
                        alpha = 0.20F + 0.48F * t * t;
                    }
                    for (int wIdx = 0; wIdx < waves.size(); wIdx++) {
                        EchoVisorClientState.SonarWave w = waves.get(wIdx);
                        float waveR = ((now - w.createdMs()) * 0.001F) * w.speedBlocksPerSec();
                        if (waveR > w.maxRadius() + 2.5F) continue;
                        double dW = Math.sqrt((mx - w.x()) * (mx - w.x()) + (my - w.y()) * (my - w.y()) + (mz - w.z()) * (mz - w.z()));
                        float diff = Math.abs((float) dW - waveR);
                        if (diff < 2.8F) {
                            float life = 1.0F - Mth.clamp((now - w.createdMs()) / (float) w.durationMs(), 0.0F, 1.0F);
                            alpha = Math.max(alpha, (1.0F - diff / 2.8F) * life * 0.85F);
                        }
                    }
                    if (alpha < 0.04F) continue;
                    double invD = distCam > 0.05 ? (0.020 / distCam) : 0.0;
                    emitLine(floorBuf, worldMat,
                            x1 + (float) (-dxCam * invD), y1 + (float) (-dyCam * invD), z1 + (float) (-dzCam * invD),
                            x2 + (float) (-dxCam * invD), y2 + (float) (-dyCam * invD), z2 + (float) (-dzCam * invD),
                            0.14F, 0.72F, 0.78F, Mth.clamp(alpha, 0.0F, 0.92F));
                    hasFloorLines = true;
                }

                // High-contrast Amber-Gold ledges, stairwell drop-offs & hatches!
                for (int i = 0; i < cachedDropEdgeCount; i++) {
                    int idx = i * 6;
                    float x1 = cachedDropEdges[idx], y1 = cachedDropEdges[idx + 1], z1 = cachedDropEdges[idx + 2];
                    float x2 = cachedDropEdges[idx + 3], y2 = cachedDropEdges[idx + 4], z2 = cachedDropEdges[idx + 5];
                    double mx = (x1 + x2) * 0.5, my = (y1 + y2) * 0.5, mz = (z1 + z2) * 0.5;
                    double dxCam = mx - camX, dyCam = my - camY, dzCam = mz - camZ;
                    double distCam = Math.sqrt(dxCam * dxCam + dyCam * dyCam + dzCam * dzCam);

                    float alpha = 0.0F;
                    if (distCam < floorVisRange + 2.5) {
                        float t = (float) (1.0 - distCam / (floorVisRange + 2.5));
                        alpha = 0.42F + 0.54F * t;
                    }
                    for (int wIdx = 0; wIdx < waves.size(); wIdx++) {
                        EchoVisorClientState.SonarWave w = waves.get(wIdx);
                        float waveR = ((now - w.createdMs()) * 0.001F) * w.speedBlocksPerSec();
                        if (waveR > w.maxRadius() + 2.5F) continue;
                        double dW = Math.sqrt((mx - w.x()) * (mx - w.x()) + (my - w.y()) * (my - w.y()) + (mz - w.z()) * (mz - w.z()));
                        if (dW <= waveR + 2.2F) {
                            float life = 1.0F - Mth.clamp((now - w.createdMs()) / (float) w.durationMs(), 0.0F, 1.0F);
                            alpha = Math.max(alpha, life * 0.95F);
                        }
                    }
                    if (alpha < 0.05F) continue;
                    double invD = distCam > 0.05 ? (0.024 / distCam) : 0.0;
                    emitLine(floorBuf, worldMat,
                            x1 + (float) (-dxCam * invD), y1 + (float) (-dyCam * invD), z1 + (float) (-dzCam * invD),
                            x2 + (float) (-dxCam * invD), y2 + (float) (-dyCam * invD), z2 + (float) (-dzCam * invD),
                            1.00F, 0.72F, 0.14F, Mth.clamp(alpha, 0.0F, 0.98F));
                    hasFloorLines = true;
                }

                if (hasFloorLines) {
                    MeshData floorMesh = floorBuf.build();
                    if (floorMesh != null) {
                        BufferUploader.drawWithShader(floorMesh);
                    }
                } else {
                    MeshData emptyF = floorBuf.build();
                    if (emptyF != null) emptyF.close();
                }
            }

            // =========================================================================
            // PASS 3: THROUGH-WALL 3D ACOUSTIC WALLHACK, GADGET RINGS & TEAMMATE OUTLINES
            // disableDepthTest() so every sound silhouette & teammate shines straight through walls!
            // =========================================================================
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.setShader(GameRenderer::getRendertypeLinesShader);
            RenderSystem.lineWidth(2.6F);

            BufferBuilder xRayBuf = Tesselator.getInstance().begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL);
            boolean hasXRay = false;
            float pulse = 0.5F + 0.5F * Mth.sin(now * 0.011F);

            // 3A. NeuraLink Teammate 3D Outlines (crisp glowing Cyan!)
            if (!jammed) {
                for (EchoVisorSyncPayload.TeammateEntry mate : sync.teammates()) {
                    emitHumanoidWireframe(xRayBuf, worldMat,
                            mate.x(), mate.y(), mate.z(), mate.yaw(), mate.height(), mate.crouching(),
                            0.18F, 0.92F, 1.00F, 0.92F);
                    hasXRay = true;
                }
            }

            // 3B. Server-Tracked Acoustic Wallhack (Enemies, Active Scanners, Gadgets, Drones, Explosions)
            if (!jammed) {
                for (EchoVisorSyncPayload.SoundEntry s : sync.sounds()) {
                    float life = 1.0F - Mth.clamp(s.ageTicks() / (float) s.maxTicks(), 0.0F, 1.0F);
                    float alpha = Mth.clamp(life * 0.95F, 0.08F, 0.98F);
                    float[] rgb = colorForCategory(s.category());

                    if (s.category() <= 3) {
                        // Enemy 3D humanoid wireframe silhouette!
                        emitHumanoidWireframe(xRayBuf, worldMat,
                                s.x(), s.y(), s.z(), s.yaw(), s.height(), s.crouching(),
                                rgb[0], rgb[1], rgb[2], alpha);

                        // Expanding acoustic floor ring (or twin pulsing radar rings for enemy scanners!)
                        float progress = 1.0F - life;
                        float ringR = (s.category() == 0 ? 1.85F : (s.category() == 3 ? 2.1F : 1.15F)) * (0.25F + progress * 0.95F);
                        emitHorizontalRing(xRayBuf, worldMat, s.x(), s.y() + 0.08, s.z(), ringR, 18, rgb[0], rgb[1], rgb[2], alpha * 0.85F);
                        if (s.category() == 3) {
                            // Violet vertical & upper radar wave for Solid Snake Radar / Heartbeat / Scanner!
                            emitHorizontalRing(xRayBuf, worldMat, s.x(), s.y() + 1.15, s.z(), ringR * 0.72F, 16, 0.92F, 0.35F, 1.0F, alpha * 0.9F);
                            emitDiamond(xRayBuf, worldMat, s.x(), s.y() + s.height() + 0.32, s.z(), 0.24F, 0.95F, 0.35F, 1.0F, alpha);
                        } else if (s.category() == 0) {
                            // High-priority gunshot reticle diamond above enemy head!
                            emitDiamond(xRayBuf, worldMat, s.x(), s.y() + s.height() + 0.28, s.z(), 0.26F, 1.0F, 0.20F, 0.18F, alpha);
                        }
                        hasXRay = true;
                    } else if (s.category() == 4 || s.category() == 5) {
                        // Active Gadget (yellow-gold) or Drone (lime-yellow) acoustic emitter!
                        float ringR = 0.28F + (1.0F - life) * (s.category() == 5 ? 0.85F : 0.65F);
                        emitHorizontalRing(xRayBuf, worldMat, s.x(), s.y(), s.z(), ringR, 14, rgb[0], rgb[1], rgb[2], 0.45F + pulse * 0.45F);
                        emitDiamond(xRayBuf, worldMat, s.x(), s.y(), s.z(), 0.18F, rgb[0], rgb[1], rgb[2], 0.85F);
                        hasXRay = true;
                    } else if (s.category() == 6) {
                        // Massive Explosion acoustic burst!
                        float progress = 1.0F - life;
                        float r1 = 0.6F + progress * 3.8F;
                        emitHorizontalRing(xRayBuf, worldMat, s.x(), s.y(), s.z(), r1, 24, 1.0F, 0.24F, 0.15F, alpha);
                        emitHorizontalRing(xRayBuf, worldMat, s.x(), s.y() + 0.5, s.z(), r1 * 0.65F, 18, 1.0F, 0.85F, 0.45F, alpha);
                        emitDiamond(xRayBuf, worldMat, s.x(), s.y(), s.z(), 0.45F, 1.0F, 0.25F, 0.15F, alpha);
                        hasXRay = true;
                    }
                }

                // 3C. Zero-Latency Client PlaySoundEvent Acoustic Ripples (TaCZ, SBW, Presence Footsteps, Doors!)
                for (EchoVisorClientState.LocalAcousticPing lp : localPings) {
                    float progress = Mth.clamp((now - lp.createdMs()) / (float) lp.durationMs(), 0.0F, 1.0F);
                    float alpha = (1.0F - progress) * 0.88F;
                    float[] rgb = colorForCategory(lp.category());
                    float rad = (lp.category() == 0 || lp.category() == 6 ? 1.65F : 0.95F) * (0.20F + progress * 0.95F);
                    emitHorizontalRing(xRayBuf, worldMat, lp.x(), lp.y() + 0.08, lp.z(), rad, 16, rgb[0], rgb[1], rgb[2], alpha);
                    if (lp.category() == 0 || lp.category() == 6) {
                        emitDiamond(xRayBuf, worldMat, lp.x(), lp.y() + 0.2, lp.z(), 0.22F, rgb[0], rgb[1], rgb[2], alpha);
                    }
                    hasXRay = true;
                }
            }

            if (hasXRay) {
                MeshData xRayMesh = xRayBuf.build();
                if (xRayMesh != null) {
                    BufferUploader.drawWithShader(xRayMesh);
                }
            } else {
                MeshData empty = xRayBuf.build();
                if (empty != null) empty.close();
            }

            ps.popPose();
        } finally {
            // Restore pristine OpenGL state for TaCZ First-Person gun & HUD!
            RenderSystem.lineWidth(1.0F);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            mvStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /**
     * Renders NeuraLink Teammate Name Tags, Visor HUD status, Jammer/EMP Static, Acoustic Overload,
     * and the IR / Thermal Scope Blocker overlay!
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!EchoVisorClientState.isBlindActive()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui) return;

        GuiGraphics gg = event.getGuiGraphics();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        EchoVisorSyncPayload sync = EchoVisorClientState.getSynced();
        long now = System.currentTimeMillis();

        // 1. IR / Thermal Scope Blocked Overlay (keeps normal non-thermal reticles 100% unobstructed!)
        if (irOpticBlockedNow) {
            int cx = sw / 2;
            int cy = sh / 2;
            int r = Math.min(sw, sh) * 34 / 100;
            gg.fill(cx - r, cy - r, cx + r, cy + r, 0xF204080F);
            gg.renderOutline(cx - r, cy - r, r * 2, r * 2, 0xCCFF3848);
            // Animated scanline static inside the blocked thermal lens
            int step = 6;
            for (int y = cy - r + 4; y < cy + r - 4; y += step) {
                int hash = (int) ((y * 31L + (now / 45L) * 17L) & 0xFF);
                if (hash < 95) {
                    gg.fill(cx - r + 4, y, cx + r - 4, y + 2, 0x26FF4455);
                }
            }
            gg.drawCenteredString(mc.font, I18n.get("hud.breachable.echo_visor.ir_blocked"), cx, cy - 10, 0xFFFF4455);
            gg.drawCenteredString(mc.font, I18n.get("hud.breachable.echo_visor.ir_blocked_sub"), cx, cy + 4, 0xFF88CCDD);
        }

        // 2. Projected Cyan NeuraLink Teammate Name Tags through walls
        if (hasMatrix && !sync.jammed() && !sync.teammates().isEmpty()) {
            for (EchoVisorSyncPayload.TeammateEntry mate : sync.teammates()) {
                double tx = mate.x() - lastCamPos.x;
                double ty = (mate.y() + mate.height() + 0.38) - lastCamPos.y;
                double tz = mate.z() - lastCamPos.z;
                Vector4f clip = new Vector4f((float) tx, (float) ty, (float) tz, 1.0F);
                LAST_MODEL_VIEW.transform(clip);
                LAST_PROJECTION.transform(clip);
                if (clip.w <= 0.08F) continue;
                float ndcX = clip.x / clip.w;
                float ndcY = clip.y / clip.w;
                if (ndcX < -1.05F || ndcX > 1.05F || ndcY < -1.05F || ndcY > 1.05F) continue;

                int sx = (int) ((ndcX * 0.5F + 0.5F) * sw);
                int sy = (int) ((1.0F - (ndcY * 0.5F + 0.5F)) * sh);
                int dist = (int) Math.round(Math.sqrt(tx * tx + ty * ty + tz * tz));
                String tag = mate.name() + " §7[" + dist + "m]";
                int tw = mc.font.width(tag);
                gg.fill(sx - tw / 2 - 3, sy - 2, sx + tw / 2 + 3, sy + 10, 0x8A031824);
                gg.drawCenteredString(mc.font, tag, sx, sy, 0xFF42F5FF);
            }
        }

        // 3. Mute Jammer / EMP Static Interference Overlay
        if (sync.jammed()) {
            for (int y = 0; y < sh; y += 5) {
                int hsh = (int) ((y * 19L + (now / 35L) * 43L) & 0xFF);
                if (hsh < 110) {
                    gg.fill(0, y, sw, y + 2, 0x3A2098CC);
                }
            }
            gg.drawCenteredString(mc.font, I18n.get("hud.breachable.echo_visor.jammed"), sw / 2, sh / 2 - 28, 0xFFFF4444);
        }

        // 4. Close-Explosion Acoustic Overload (brief white/cyan audio saturation flash!)
        if (sync.overloadTicks() > 0) {
            float maxOv = Math.max(1.0F, Wave8Config.ECHO_VISOR_EXPLOSION_OVERLOAD_TICKS.get());
            float frac = Mth.clamp(sync.overloadTicks() / maxOv, 0.0F, 1.0F);
            int a = Mth.clamp((int) (frac * 215.0F), 0, 225);
            gg.fill(0, 0, sw, sh, (a << 24) | 0xD8F4FF);
            gg.drawCenteredString(mc.font, I18n.get("hud.breachable.echo_visor.overload"), sw / 2, sh / 2 - 42, 0xFF102030);
        }

        // 5. Subtle NeuraLink Visor Corner Brackets + Bottom Echo-Ping Readiness Bar
        int frameCol = sync.jammed() ? 0x99FF3344 : 0x6622CCEE;
        gg.fill(8, 8, 28, 10, frameCol);
        gg.fill(8, 8, 10, 28, frameCol);
        gg.fill(sw - 28, 8, sw - 8, 10, frameCol);
        gg.fill(sw - 10, 8, sw - 8, 28, frameCol);
        gg.fill(8, sh - 10, 28, sh - 8, frameCol);
        gg.fill(8, sh - 28, 10, sh - 8, frameCol);
        gg.fill(sw - 28, sh - 10, sw - 8, sh - 8, frameCol);
        gg.fill(sw - 10, sh - 28, sw - 8, sh - 8, frameCol);

        int barW = 128;
        int bx = (sw - barW) / 2;
        int by = sh - 46;
        String keyLabel = KEY_ECHO_PING.getTranslatedKeyMessage().getString().toUpperCase(Locale.ROOT);
        String statusText;
        float readyFrac;
        int barCol;
        if (sync.jammed()) {
            statusText = I18n.get("hud.breachable.echo_visor.status_jammed");
            readyFrac = 0.0F;
            barCol = 0xFFFF3848;
        } else if (Wave8Config.ECHO_VISOR_AUTO_PING_ENABLED.get()) {
            long intervalMs = Math.max(500L, Wave8Config.ECHO_VISOR_AUTO_PING_INTERVAL_TICKS.get() * 50L);
            long elapsed = lastAutoPingMs > 0L ? Math.max(0L, now - lastAutoPingMs) : intervalMs;
            long remMs = Math.max(0L, intervalMs - elapsed);
            readyFrac = Mth.clamp(elapsed / (float) intervalMs, 0.0F, 1.0F);
            statusText = I18n.get("hud.breachable.echo_visor.auto_ping", String.format(Locale.ROOT, "%.1f", remMs / 1000.0F));
            barCol = remMs < 350L ? 0xFF70FFFF : 0xFF36F0FF;
        } else if (sync.pingCooldownTicks() > 0) {
            float sec = sync.pingCooldownTicks() / 20.0F;
            statusText = I18n.get("hud.breachable.echo_visor.ping_cd", keyLabel, String.format(Locale.ROOT, "%.1f", sec));
            readyFrac = 1.0F - Mth.clamp(sync.pingCooldownTicks() / (float) Math.max(1, sync.pingMaxCooldownTicks()), 0.0F, 1.0F);
            barCol = 0xFF2288AA;
        } else {
            statusText = I18n.get("hud.breachable.echo_visor.ping_ready", keyLabel);
            readyFrac = 1.0F;
            barCol = 0xFF36F0FF;
        }
        if (sync.matchLocked()) {
            statusText += " §8[§cLOCKED§8]";
        }

        gg.drawCenteredString(mc.font, statusText, sw / 2, by - 11, sync.jammed() ? 0xFFFF5555 : 0xFF55F0FF);
        gg.fill(bx - 1, by - 1, bx + barW + 1, by + 5, 0xB0020A12);
        gg.fill(bx, by, bx + Math.round(barW * readyFrac), by + 4, barCol);
    }

    // =========================================================================
    // STRUCTURAL ROOM EDGE EXTRACTOR (corners, doorways, floors, ceilings, stairs, breach holes!)
    // =========================================================================
    private static void rebuildEdgeCache(ClientLevel level, BlockPos center, int radius) {
        lastScanCenter = center.immutable();
        lastScanMs = System.currentTimeMillis();
        lastScanRadius = radius;

        int rx = radius;
        int ry = Math.min(8, radius);
        int sx = rx * 2 + 2;
        int sy = ry * 2 + 2;
        int sz = rx * 2 + 2;

        // Occupancy grid: 0 = air/passable, 1 = full solid wall/floor, 2 = partial structural block (stairs/doors/barricades/chiseled)
        byte[] occ = new byte[sx * sy * sz];
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        int ox = center.getX() - rx;
        int oy = center.getY() - ry;
        int oz = center.getZ() - rx;

        for (int dx = 0; dx < sx; dx++) {
            int wx = ox + dx;
            for (int dy = 0; dy < sy; dy++) {
                int wy = oy + dy;
                for (int dz = 0; dz < sz; dz++) {
                    int wz = oz + dz;
                    mp.set(wx, wy, wz);
                    BlockState st = level.getBlockState(mp);
                    if (st.isAir() || !st.getFluidState().isEmpty()) {
                        continue;
                    }
                    byte val = st.isCollisionShapeFullBlock(level, mp) ? (byte) 1 : (byte) 2;
                    occ[(dx * sy + dy) * sz + dz] = val;
                }
            }
        }

        int maxEdges = 2600;
        if (cachedEdges.length < maxEdges * 6) {
            cachedEdges = new float[maxEdges * 6];
        }
        int count = 0;

        for (int dx = 1; dx < sx - 1 && count < maxEdges; dx++) {
            int wx = ox + dx;
            for (int dy = 1; dy < sy - 1 && count < maxEdges; dy++) {
                int wy = oy + dy;
                for (int dz = 1; dz < sz - 1 && count < maxEdges; dz++) {
                    int wz = oz + dz;

                    byte c000 = occ[(dx * sy + dy) * sz + dz];
                    byte c0_0 = occ[(dx * sy + (dy - 1)) * sz + dz];
                    byte c00_ = occ[(dx * sy + dy) * sz + (dz - 1)];
                    byte c0__ = occ[(dx * sy + (dy - 1)) * sz + (dz - 1)];

                    // 1. X-aligned edge from (wx, wy, wz) -> (wx+1, wy, wz)
                    if (isStructuralEdge(c000, c0_0, c00_, c0__)) {
                        int k = count * 6;
                        cachedEdges[k] = wx; cachedEdges[k + 1] = wy; cachedEdges[k + 2] = wz;
                        cachedEdges[k + 3] = wx + 1; cachedEdges[k + 4] = wy; cachedEdges[k + 5] = wz;
                        count++;
                        if (count >= maxEdges) break;
                    }

                    // 2. Y-aligned edge from (wx, wy, wz) -> (wx, wy+1, wz)
                    byte c_00 = occ[((dx - 1) * sy + dy) * sz + dz];
                    byte c_0_ = occ[((dx - 1) * sy + dy) * sz + (dz - 1)];
                    if (isStructuralEdge(c000, c_00, c00_, c_0_)) {
                        int k = count * 6;
                        cachedEdges[k] = wx; cachedEdges[k + 1] = wy; cachedEdges[k + 2] = wz;
                        cachedEdges[k + 3] = wx; cachedEdges[k + 4] = wy + 1; cachedEdges[k + 5] = wz;
                        count++;
                        if (count >= maxEdges) break;
                    }

                    // 3. Z-aligned edge from (wx, wy, wz) -> (wx, wy, wz+1)
                    byte c__0 = occ[((dx - 1) * sy + (dy - 1)) * sz + dz];
                    if (isStructuralEdge(c000, c_00, c0_0, c__0)) {
                        int k = count * 6;
                        cachedEdges[k] = wx; cachedEdges[k + 1] = wy; cachedEdges[k + 2] = wz;
                        cachedEdges[k + 3] = wx; cachedEdges[k + 4] = wy; cachedEdges[k + 5] = wz + 1;
                        count++;
                    }
                }
            }
        }
        cachedEdgeCount = count;

        // Wave 28a: Build dedicated elevated floor grid + real VoxelShape collision boxes (stairs/slabs/cover)
        // AND high-contrast drop-off / abyss / hatch ledge markers!
        int maxFloorEdges = 2200;
        if (cachedFloorEdges.length < maxFloorEdges * 6) {
            cachedFloorEdges = new float[maxFloorEdges * 6];
        }
        int maxDropEdges = 1200;
        if (cachedDropEdges.length < maxDropEdges * 6) {
            cachedDropEdges = new float[maxDropEdges * 6];
        }
        int fCount = 0;
        int dCount = 0;

        int floorRx = Math.min(radius, 14);
        int floorRy = Math.min(5, ry);
        int minFx = center.getX() - floorRx;
        int maxFx = center.getX() + floorRx;
        int minFy = center.getY() - floorRy;
        int maxFy = center.getY() + floorRy;
        int minFz = center.getZ() - floorRx;
        int maxFz = center.getZ() + floorRx;

        BlockPos.MutableBlockPos abovePos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos nPos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos nBelowPos = new BlockPos.MutableBlockPos();

        for (int wx = minFx; wx <= maxFx && (fCount < maxFloorEdges || dCount < maxDropEdges); wx++) {
            for (int wy = minFy; wy <= maxFy && (fCount < maxFloorEdges || dCount < maxDropEdges); wy++) {
                for (int wz = minFz; wz <= maxFz && (fCount < maxFloorEdges || dCount < maxDropEdges); wz++) {
                    mp.set(wx, wy, wz);
                    BlockState st = level.getBlockState(mp);
                    if (st.isAir() || !st.getFluidState().isEmpty()) continue;

                    net.minecraft.world.phys.shapes.VoxelShape colShape = st.getCollisionShape(level, mp);
                    if (colShape.isEmpty()) continue;

                    boolean isTrapdoorOrHatch = st.getBlock() instanceof net.minecraft.world.level.block.TrapDoorBlock;
                    boolean isFullBlock = st.isCollisionShapeFullBlock(level, mp);

                    // 1. Partial collision blocks (stairs, slabs, shields, barricades, fences, half-cover) -> draw exact real collision AABBs!
                    if (!isFullBlock) {
                        for (net.minecraft.world.phys.AABB box : colShape.toAabbs()) {
                            float bx0 = (float) (wx + box.minX);
                            float by0 = (float) (wy + box.minY);
                            float bz0 = (float) (wz + box.minZ);
                            float bx1 = (float) (wx + box.maxX);
                            float by1 = (float) (wy + box.maxY + 0.025);
                            float bz1 = (float) (wz + box.maxZ);
                            if (isTrapdoorOrHatch) {
                                // Hatches / trapdoors get high-contrast amber outline + X cross!
                                dCount = pushEdge(cachedDropEdges, dCount, maxDropEdges, bx0, by1, bz0, bx1, by1, bz0);
                                dCount = pushEdge(cachedDropEdges, dCount, maxDropEdges, bx1, by1, bz0, bx1, by1, bz1);
                                dCount = pushEdge(cachedDropEdges, dCount, maxDropEdges, bx1, by1, bz1, bx0, by1, bz1);
                                dCount = pushEdge(cachedDropEdges, dCount, maxDropEdges, bx0, by1, bz1, bx0, by1, bz0);
                                dCount = pushEdge(cachedDropEdges, dCount, maxDropEdges, bx0, by1, bz0, bx1, by1, bz1);
                            } else {
                                // Top face + vertical step risers of stairs / slabs / cover
                                fCount = pushEdge(cachedFloorEdges, fCount, maxFloorEdges, bx0, by1, bz0, bx1, by1, bz0);
                                fCount = pushEdge(cachedFloorEdges, fCount, maxFloorEdges, bx1, by1, bz0, bx1, by1, bz1);
                                fCount = pushEdge(cachedFloorEdges, fCount, maxFloorEdges, bx1, by1, bz1, bx0, by1, bz1);
                                fCount = pushEdge(cachedFloorEdges, fCount, maxFloorEdges, bx0, by1, bz1, bx0, by1, bz0);
                                // Vertical front/step corners for immediate depth readability
                                fCount = pushEdge(cachedFloorEdges, fCount, maxFloorEdges, bx0, by0, bz0, bx0, by1, bz0);
                                fCount = pushEdge(cachedFloorEdges, fCount, maxFloorEdges, bx1, by0, bz0, bx1, by1, bz0);
                                fCount = pushEdge(cachedFloorEdges, fCount, maxFloorEdges, bx0, by0, bz1, bx0, by1, bz1);
                                fCount = pushEdge(cachedFloorEdges, fCount, maxFloorEdges, bx1, by0, bz1, bx1, by1, bz1);
                            }
                        }
                        continue;
                    }

                    // 2. Walkable full floor blocks (non-full / air block above): elevated floor grid + drop-off/abyss ledge detection!
                    abovePos.set(wx, wy + 1, wz);
                    BlockState aboveSt = level.getBlockState(abovePos);
                    if (aboveSt.isCollisionShapeFullBlock(level, abovePos)) continue;

                    float fy = wy + 1.032F; // Elevated 0.032 blocks above real floor so it never Z-fights!

                    // Clean 2-block elevated floor grid for spatial orientation & depth perception
                    if ((wx & 1) == 0) {
                        fCount = pushEdge(cachedFloorEdges, fCount, maxFloorEdges, wx, fy, wz, wx, fy, wz + 1.0F);
                    }
                    if ((wz & 1) == 0) {
                        fCount = pushEdge(cachedFloorEdges, fCount, maxFloorEdges, wx, fy, wz, wx + 1.0F, fy, wz);
                    }

                    // Check all 4 cardinal neighbors for a >= 2-block drop-off / stairwell abyss / open hatch!
                    int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                    for (int[] d : dirs) {
                        int nx = wx + d[0];
                        int nz = wz + d[1];
                        nPos.set(nx, wy, nz);
                        if (!level.getBlockState(nPos).getCollisionShape(level, nPos).isEmpty()) continue;
                        nBelowPos.set(nx, wy - 1, nz);
                        boolean isDropOff = level.getBlockState(nBelowPos).getCollisionShape(level, nBelowPos).isEmpty();
                        if (!isDropOff) continue;

                        if (d[0] == 1) {
                            dCount = pushEdge(cachedDropEdges, dCount, maxDropEdges, wx + 1.0F, fy + 0.015F, wz, wx + 1.0F, fy + 0.015F, wz + 1.0F);
                        } else if (d[0] == -1) {
                            dCount = pushEdge(cachedDropEdges, dCount, maxDropEdges, wx, fy + 0.015F, wz, wx, fy + 0.015F, wz + 1.0F);
                        } else if (d[1] == 1) {
                            dCount = pushEdge(cachedDropEdges, dCount, maxDropEdges, wx, fy + 0.015F, wz + 1.0F, wx + 1.0F, fy + 0.015F, wz + 1.0F);
                        } else {
                            dCount = pushEdge(cachedDropEdges, dCount, maxDropEdges, wx, fy + 0.015F, wz, wx + 1.0F, fy + 0.015F, wz);
                        }
                    }
                }
            }
        }
        cachedFloorEdgeCount = fCount;
        cachedDropEdgeCount = dCount;
    }

    private static int pushEdge(float[] arr, int count, int max, float x1, float y1, float z1, float x2, float y2, float z2) {
        if (count >= max) return count;
        int k = count * 6;
        arr[k] = x1; arr[k + 1] = y1; arr[k + 2] = z1;
        arr[k + 3] = x2; arr[k + 4] = y2; arr[k + 5] = z2;
        return count + 1;
    }

    /**
     * Returns true ONLY for real architectural corners, seams, openings, doorways, stairs, and chiseled holes —
     * skips boring interior seams on flat continuous walls!
     */
    private static boolean isStructuralEdge(byte a, byte b, byte c, byte d) {
        if (a == 0 && b == 0 && c == 0 && d == 0) return false;
        if (a == 1 && b == 1 && c == 1 && d == 1) return false;
        // Partial blocks (stairs, doors, barricades, shields, chiseled blocks) touching air or full blocks form visible structure
        if ((a == 2 || b == 2 || c == 2 || d == 2) && (a == 0 || b == 0 || c == 0 || d == 0)) {
            return true;
        }
        int solid = (a > 0 ? 1 : 0) + (b > 0 ? 1 : 0) + (c > 0 ? 1 : 0) + (d > 0 ? 1 : 0);
        if (solid == 1 || solid == 3) return true;
        // solid == 2: draw ONLY if diagonally opposite (a & d, or b & c), NOT side-by-side flat wall!
        return (a > 0 && d > 0) || (b > 0 && c > 0);
    }

    // =========================================================================
    // IR / THERMAL OPTIC DETECTION (TaCZ + Superb Warfare + Breach Sniper)
    // =========================================================================
    private static void initTaczReflect() {
        if (taczReflectInit) return;
        taczReflectInit = true;
        try {
            cIGun = Class.forName("com.tacz.guns.api.item.IGun");
            cAttachmentType = Class.forName("com.tacz.guns.api.item.attachment.AttachmentType");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object sc = Enum.valueOf((Class<? extends Enum>) cAttachmentType, "SCOPE");
            enumScope = sc;
            mGetAttachmentId = cIGun.getMethod("getAttachmentId", ItemStack.class, cAttachmentType);
        } catch (Throwable ignored) {
            cIGun = null;
        }
        try {
            cIClientGunOp = Class.forName("com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator");
            mGetAimingProgress = cIClientGunOp.getMethod("getClientAimingProgress", float.class);
        } catch (Throwable ignored) {
            cIClientGunOp = null;
        }
    }

    private static boolean isUsingBlockedIrOptic(Minecraft mc, LocalPlayer player) {
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) return false;

        // 1. Check TaCZ gun aiming with an IR / Thermal scope attachment
        initTaczReflect();
        if (cIGun != null && mGetAttachmentId != null && enumScope != null && cIGun.isInstance(held.getItem())) {
            try {
                Object idObj = mGetAttachmentId.invoke(held.getItem(), held, enumScope);
                if (idObj != null && matchesThermalKeyword(idObj.toString())) {
                    float aim = 0.0F;
                    if (cIClientGunOp != null && mGetAimingProgress != null && cIClientGunOp.isInstance(player)) {
                        Object prog = mGetAimingProgress.invoke(player, 1.0F);
                        if (prog instanceof Number n) aim = n.floatValue();
                    }
                    if (aim > 0.35F || mc.options.keyUse.isDown()) {
                        return true;
                    }
                }
            } catch (Throwable ignored) {}
        }

        // 2. Check Superb Warfare or generic thermal/NVG/IR optic items while aiming (right-click)
        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(held.getItem());
        if (itemId != null && matchesThermalKeyword(itemId.toString()) && mc.options.keyUse.isDown()) {
            return true;
        }
        if (SuperbWarfareCompat.isSuperbWarfareGunStack(held) && mc.options.keyUse.isDown()) {
            String comps = held.getComponents().toString().toLowerCase(Locale.ROOT);
            if (matchesThermalKeyword(comps)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesThermalKeyword(String raw) {
        if (raw == null || raw.isEmpty()) return false;
        String s = raw.toLowerCase(Locale.ROOT);
        for (String kw : Wave8Config.ECHO_VISOR_THERMAL_KEYWORDS.get()) {
            if (kw != null && !kw.isEmpty() && s.contains(kw.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    // =========================================================================
    // 3D LINE / WIREFRAME PRIMITIVES
    // =========================================================================
    private static float[] colorForCategory(byte cat) {
        return switch (cat) {
            case 0, 6 -> new float[]{1.00F, 0.20F, 0.18F}; // Gunshot / Explosion: Crimson Red
            case 1    -> new float[]{1.00F, 0.56F, 0.14F}; // Sprint / Reload / Action: Vibrant Orange
            case 2    -> new float[]{0.96F, 0.78F, 0.26F}; // Walk: Warm Amber
            case 3    -> new float[]{0.86F, 0.28F, 1.00F}; // Enemy Scanner Pulse (Solid Snake / Heartbeat / Motion): Electric Violet
            case 4    -> new float[]{0.96F, 0.90F, 0.28F}; // Active Gadget: Gold-Yellow
            case 5    -> new float[]{0.58F, 1.00F, 0.28F}; // Active Drone: Lime-Yellow
            default   -> new float[]{0.25F, 0.90F, 1.00F};
        };
    }

    private static boolean isStepSound(String ns, String path) {
        return ns.contains("footstep") || path.endsWith(".step") || path.contains(".step.")
                || path.contains("small_fall") || path.contains("big_fall") || path.contains("swim");
    }

    private static void emitBlackoutCube(
            BufferBuilder bb, Matrix4f mat, float s, float r, float g, float b, float a
    ) {
        // All 6 faces of camera-enclosing cube
        quad(bb, mat, -s, -s,  s,  s, -s,  s,  s,  s,  s, -s,  s,  s, r, g, b, a);
        quad(bb, mat,  s, -s, -s, -s, -s, -s, -s,  s, -s,  s,  s, -s, r, g, b, a);
        quad(bb, mat, -s, -s, -s, -s, -s,  s, -s,  s,  s, -s,  s, -s, r, g, b, a);
        quad(bb, mat,  s, -s,  s,  s, -s, -s,  s,  s, -s,  s,  s,  s, r, g, b, a);
        quad(bb, mat, -s,  s,  s,  s,  s,  s,  s,  s, -s, -s,  s, -s, r, g, b, a);
        quad(bb, mat, -s, -s, -s,  s, -s, -s,  s, -s,  s, -s, -s,  s, r, g, b, a);
    }

    private static void quad(
            BufferBuilder bb, Matrix4f mat,
            float x0, float y0, float z0, float x1, float y1, float z1,
            float x2, float y2, float z2, float x3, float y3, float z3,
            float r, float g, float b, float a
    ) {
        bb.addVertex(mat, x0, y0, z0).setColor(r, g, b, a);
        bb.addVertex(mat, x1, y1, z1).setColor(r, g, b, a);
        bb.addVertex(mat, x2, y2, z2).setColor(r, g, b, a);
        bb.addVertex(mat, x3, y3, z3).setColor(r, g, b, a);
    }

    private static void emitHumanoidWireframe(
            BufferBuilder bb, Matrix4f mat,
            double x, double y, double z, float yawDeg, float totalH, boolean crouch,
            float r, float g, float b, float a
    ) {
        float h = Mth.clamp(totalH, 0.9F, 2.2F);
        float legTop = crouch ? h * 0.42F : h * 0.44F;
        float torsoTop = h - 0.44F;
        float headTop = h;

        // Legs box
        emitWireBox(bb, mat, x - 0.24, y, z - 0.18, x + 0.24, y + legTop, z + 0.18, r, g, b, a * 0.85F);
        // Torso & shoulders box
        emitWireBox(bb, mat, x - 0.34, y + legTop, z - 0.20, x + 0.34, y + torsoTop, z + 0.20, r, g, b, a);
        // Head box (slightly brighter for crisp headshot readability!)
        emitWireBox(bb, mat, x - 0.23, y + torsoTop, z - 0.23, x + 0.23, y + headTop, z + 0.23,
                Math.min(1.0F, r + 0.15F), Math.min(1.0F, g + 0.15F), Math.min(1.0F, b + 0.15F), a);

        // Short facing direction tick from head
        double rad = Math.toRadians(yawDeg);
        double fx = -Math.sin(rad) * 0.45;
        double fz =  Math.cos(rad) * 0.45;
        emitLine(bb, mat, x, y + torsoTop + 0.22, z, x + fx, y + torsoTop + 0.22, z + fz, r, g, b, a * 0.9F);
    }

    private static void emitWireBox(
            BufferBuilder bb, Matrix4f mat,
            double x0, double y0, double z0, double x1, double y1, double z1,
            float r, float g, float b, float a
    ) {
        // Bottom rectangle
        emitLine(bb, mat, x0, y0, z0, x1, y0, z0, r, g, b, a);
        emitLine(bb, mat, x1, y0, z0, x1, y0, z1, r, g, b, a);
        emitLine(bb, mat, x1, y0, z1, x0, y0, z1, r, g, b, a);
        emitLine(bb, mat, x0, y0, z1, x0, y0, z0, r, g, b, a);
        // Top rectangle
        emitLine(bb, mat, x0, y1, z0, x1, y1, z0, r, g, b, a);
        emitLine(bb, mat, x1, y1, z0, x1, y1, z1, r, g, b, a);
        emitLine(bb, mat, x1, y1, z1, x0, y1, z1, r, g, b, a);
        emitLine(bb, mat, x0, y1, z1, x0, y1, z0, r, g, b, a);
        // 4 vertical edges
        emitLine(bb, mat, x0, y0, z0, x0, y1, z0, r, g, b, a);
        emitLine(bb, mat, x1, y0, z0, x1, y1, z0, r, g, b, a);
        emitLine(bb, mat, x1, y0, z1, x1, y1, z1, r, g, b, a);
        emitLine(bb, mat, x0, y0, z1, x0, y1, z1, r, g, b, a);
    }

    private static void emitHorizontalRing(
            BufferBuilder bb, Matrix4f mat,
            double cx, double cy, double cz, float radius, int segs,
            float r, float g, float b, float a
    ) {
        for (int i = 0; i < segs; i++) {
            double a0 = (Math.PI * 2.0 * i) / segs;
            double a1 = (Math.PI * 2.0 * (i + 1)) / segs;
            emitLine(bb, mat,
                    cx + Math.cos(a0) * radius, cy, cz + Math.sin(a0) * radius,
                    cx + Math.cos(a1) * radius, cy, cz + Math.sin(a1) * radius,
                    r, g, b, a);
        }
    }

    private static void emitDiamond(
            BufferBuilder bb, Matrix4f mat,
            double cx, double cy, double cz, float s,
            float r, float g, float b, float a
    ) {
        emitLine(bb, mat, cx, cy + s, cz, cx + s, cy, cz, r, g, b, a);
        emitLine(bb, mat, cx, cy + s, cz, cx - s, cy, cz, r, g, b, a);
        emitLine(bb, mat, cx, cy + s, cz, cx, cy, cz + s, r, g, b, a);
        emitLine(bb, mat, cx, cy + s, cz, cx, cy, cz - s, r, g, b, a);
        emitLine(bb, mat, cx, cy - s, cz, cx + s, cy, cz, r, g, b, a);
        emitLine(bb, mat, cx, cy - s, cz, cx - s, cy, cz, r, g, b, a);
        emitLine(bb, mat, cx, cy - s, cz, cx, cy, cz + s, r, g, b, a);
        emitLine(bb, mat, cx, cy - s, cz, cx, cy, cz - s, r, g, b, a);
    }

    private static void emitLine(
            BufferBuilder bb, Matrix4f mat,
            double x1, double y1, double z1,
            double x2, double y2, double z2,
            float r, float g, float b, float a
    ) {
        float dx = (float) (x2 - x1), dy = (float) (y2 - y1), dz = (float) (z2 - z1);
        float len = Mth.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-4F) return;
        float nx = dx / len, ny = dy / len, nz = dz / len;
        bb.addVertex(mat, (float) x1, (float) y1, (float) z1).setColor(r, g, b, a).setNormal(nx, ny, nz);
        bb.addVertex(mat, (float) x2, (float) y2, (float) z2).setColor(r, g, b, a).setNormal(nx, ny, nz);
    }
}
