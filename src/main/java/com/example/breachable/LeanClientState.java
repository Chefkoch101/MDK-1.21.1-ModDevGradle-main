package com.example.breachable;

import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Dedicated-server-safe client cache of all players' tactical lean targets & smoothed animation fractions. */
public final class LeanClientState {
    private static final Map<UUID, Integer> TARGETS = new ConcurrentHashMap<>();
    private static final Map<UUID, Float> SMOOTHED = new ConcurrentHashMap<>();

    private LeanClientState() {}

    public static void applySync(LeanSyncPayload payload) {
        if (payload.clearFirst()) {
            TARGETS.clear();
            SMOOTHED.clear();
        }
        for (LeanSyncPayload.Entry e : payload.entries()) {
            int clamped = Mth.clamp(e.targetLean(), -1, 1);
            if (clamped == 0) {
                TARGETS.remove(e.playerId());
            } else {
                TARGETS.put(e.playerId(), clamped);
            }
        }
    }

    public static void setLocalImmediate(UUID playerId, int targetLean) {
        int clamped = Mth.clamp(targetLean, -1, 1);
        if (clamped == 0) {
            TARGETS.remove(playerId);
        } else {
            TARGETS.put(playerId, clamped);
        }
    }

    public static int getTarget(UUID playerId) {
        return TARGETS.getOrDefault(playerId, 0);
    }

    public static float getSmoothed(UUID playerId) {
        return SMOOTHED.getOrDefault(playerId, 0.0f);
    }

    /** Advances smooth interpolation for all tracked players using frame delta-time. */
    public static void stepSmoothing(float dtSec, float speed) {
        float alpha = 1.0f - (float) Math.exp(-Math.max(1.0f, speed) * dtSec);
        for (Map.Entry<UUID, Integer> e : TARGETS.entrySet()) {
            UUID id = e.getKey();
            float cur = SMOOTHED.getOrDefault(id, 0.0f);
            float next = Mth.lerp(alpha, cur, e.getValue());
            if (Math.abs(next - e.getValue()) < 0.002f) next = e.getValue();
            SMOOTHED.put(id, next);
        }

        // Safely decay players returning to center using put/remove (thread-safe on ConcurrentHashMap)
        List<UUID> toRemove = null;
        for (Map.Entry<UUID, Float> entry : SMOOTHED.entrySet()) {
            UUID id = entry.getKey();
            if (TARGETS.containsKey(id)) continue;
            float next = Mth.lerp(alpha, entry.getValue(), 0.0f);
            if (Math.abs(next) < 0.003f) {
                if (toRemove == null) toRemove = new ArrayList<>();
                toRemove.add(id);
            } else {
                SMOOTHED.put(id, next);
            }
        }
        if (toRemove != null) {
            for (UUID id : toRemove) {
                if (!TARGETS.containsKey(id)) {
                    SMOOTHED.remove(id);
                }
            }
        }
    }

    public static void clear() {
        TARGETS.clear();
        SMOOTHED.clear();
    }
}
