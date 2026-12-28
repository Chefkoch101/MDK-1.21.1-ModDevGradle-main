package com.example.breachable;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Client-side state for the NeuraLink Echo Visor (synced server telemetry + instant local acoustic waves). */
public final class EchoVisorClientState {
    public record LocalAcousticPing(
            double x,
            double y,
            double z,
            byte category, // 0=gunshot, 1=action/sprint, 2=walk, 4=gadget, 6=explosion
            float intensity,
            long createdMs,
            long durationMs
    ) {}

    public record SonarWave(
            double x,
            double y,
            double z,
            float maxRadius,
            float speedBlocksPerSec,
            float r, float g, float b,
            long createdMs,
            long durationMs
    ) {}

    private static EchoVisorSyncPayload synced = EchoVisorSyncPayload.inactive();
    private static long lastSyncMs = 0L;
    private static final List<LocalAcousticPing> LOCAL_PINGS = new ArrayList<>();
    private static final List<SonarWave> SONAR_WAVES = new ArrayList<>();

    private EchoVisorClientState() {}

    public static void update(EchoVisorSyncPayload payload) {
        synced = payload != null ? payload : EchoVisorSyncPayload.inactive();
        lastSyncMs = System.currentTimeMillis();
    }

    public static void clear() {
        synced = EchoVisorSyncPayload.inactive();
        lastSyncMs = 0L;
        LOCAL_PINGS.clear();
        SONAR_WAVES.clear();
    }

    /** True whenever local player is actively blinded by the Echo Visor (helmet worn OR server match-locked!). */
    public static boolean isBlindActive() {
        if (!Wave8Config.ECHO_VISOR_ENABLED.get()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator() || !mc.player.isAlive()) return false;
        if (mc.player.getItemBySlot(EquipmentSlot.HEAD).is(Breachable.ECHO_VISOR_ITEM.get())) {
            return true;
        }
        return synced.active() && (System.currentTimeMillis() - lastSyncMs < 2500L);
    }

    public static EchoVisorSyncPayload getSynced() {
        if (System.currentTimeMillis() - lastSyncMs > 2500L) {
            return EchoVisorSyncPayload.inactive();
        }
        return synced;
    }

    public static void addLocalPing(double x, double y, double z, byte cat, float intensity, long durationMs) {
        long now = System.currentTimeMillis();
        // Deduplicate near-identical overlapping sound triggers within 120ms
        for (int i = LOCAL_PINGS.size() - 1; i >= 0; i--) {
            LocalAcousticPing p = LOCAL_PINGS.get(i);
            if (p.category == cat && (now - p.createdMs) < 120L
                    && Math.abs(p.x - x) < 0.85 && Math.abs(p.y - y) < 0.85 && Math.abs(p.z - z) < 0.85) {
                LOCAL_PINGS.set(i, new LocalAcousticPing(x, y, z, cat, Math.max(p.intensity, intensity), now, durationMs));
                return;
            }
        }
        if (LOCAL_PINGS.size() >= 64) {
            LOCAL_PINGS.remove(0);
        }
        LOCAL_PINGS.add(new LocalAcousticPing(x, y, z, cat, intensity, now, durationMs));
    }

    public static void spawnSonarWave(
            Vec3 origin, float maxRadius, float speed, float r, float g, float b, long durationMs
    ) {
        long now = System.currentTimeMillis();
        if (SONAR_WAVES.size() >= 18) {
            SONAR_WAVES.remove(0);
        }
        SONAR_WAVES.add(new SonarWave(origin.x, origin.y, origin.z, maxRadius, speed, r, g, b, now, durationMs));
    }

    public static List<LocalAcousticPing> getActiveLocalPings(long nowMs) {
        LOCAL_PINGS.removeIf(p -> (nowMs - p.createdMs) >= p.durationMs);
        return LOCAL_PINGS;
    }

    public static List<SonarWave> getActiveWaves(long nowMs) {
        SONAR_WAVES.removeIf(w -> (nowMs - w.createdMs) >= w.durationMs);
        return SONAR_WAVES;
    }
}
