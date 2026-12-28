package com.example.breachable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Dedicated-server-safe client cache for active footprint trails, visor state, and Jackal scan ping markers. */
public final class FootprintClientState {
    public record ActiveMarker(
            double x,
            double y,
            double z,
            String targetName,
            String kitName,
            long createdMs,
            long expiresMs,
            boolean fromTeammate
    ) {}

    private static volatile boolean active = false;
    private static volatile boolean jammed = false;
    private static volatile boolean empDisabled = false;
    private static volatile boolean damageStatic = false;
    private static volatile List<FootprintSyncPayload.Print> prints = List.of();
    private static volatile long lastUpdateMs = 0L;
    private static final CopyOnWriteArrayList<ActiveMarker> MARKERS = new CopyOnWriteArrayList<>();

    private FootprintClientState() {}

    public static void update(FootprintSyncPayload payload) {
        active = payload.active();
        jammed = payload.jammed();
        empDisabled = payload.empDisabled();
        damageStatic = payload.damageStatic();
        prints = payload.prints();
        lastUpdateMs = System.currentTimeMillis();
    }

    public static void addMarker(FootprintMarkerPayload payload) {
        long now = System.currentTimeMillis();
        long durMs = Math.max(1500L, payload.durationTicks() * 50L);
        // Replace any older marker for the same target name so pings stay clean
        MARKERS.removeIf(m -> m.targetName().equals(payload.targetName()));
        MARKERS.add(new ActiveMarker(
                payload.x(), payload.y(), payload.z(),
                payload.targetName(), payload.kitName(),
                now, now + durMs, payload.fromTeammate()
        ));
    }

    public static List<ActiveMarker> getActiveMarkers() {
        long now = System.currentTimeMillis();
        MARKERS.removeIf(m -> now >= m.expiresMs());
        return new ArrayList<>(MARKERS);
    }

    public static void clear() {
        active = false;
        jammed = false;
        empDisabled = false;
        damageStatic = false;
        prints = List.of();
        lastUpdateMs = 0L;
        MARKERS.clear();
    }

    public static boolean isFresh() {
        return active && (System.currentTimeMillis() - lastUpdateMs) < 3500L;
    }

    public static boolean isJammed() { return jammed; }
    public static boolean isEmpDisabled() { return empDisabled; }
    public static boolean isDamageStatic() { return damageStatic; }
    public static List<FootprintSyncPayload.Print> getPrints() { return prints; }
}
