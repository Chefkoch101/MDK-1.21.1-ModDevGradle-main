package com.example.breachable;

import org.jetbrains.annotations.Nullable;

/** Dedicated-server-safe client cache for the Tactical Floor Radar display & local floorplan grid. */
public final class TacticalRadarClientState {
    @Nullable private static volatile TacticalRadarPayload latest = null;
    private static volatile long lastUpdateMs = 0L;
    private static volatile int cachedGridSize = 0;
    private static volatile int cachedCenterX = 0;
    private static volatile int cachedCenterZ = 0;
    private static volatile byte[] cachedGrid = new byte[0];
    private static volatile int lastAlertLevel = 0;

    private TacticalRadarClientState() {}

    public static void update(TacticalRadarPayload payload) {
        if (!payload.active()) {
            latest = null;
            lastUpdateMs = 0L;
            lastAlertLevel = 0;
            return;
        }
        if (payload.floorGrid().length > 0 && payload.gridSize() > 0) {
            cachedGridSize = payload.gridSize();
            cachedCenterX = payload.gridCenterX();
            cachedCenterZ = payload.gridCenterZ();
            cachedGrid = payload.floorGrid();
        }
        latest = payload;
        lastUpdateMs = System.currentTimeMillis();
    }

    public static void clear() {
        latest = null;
        lastUpdateMs = 0L;
        cachedGridSize = 0;
        cachedGrid = new byte[0];
        lastAlertLevel = 0;
    }

    @Nullable
    public static TacticalRadarPayload getFresh() {
        TacticalRadarPayload p = latest;
        if (p == null || !p.active()) return null;
        if ((System.currentTimeMillis() - lastUpdateMs) > 2500L) {
            latest = null;
            return null;
        }
        return p;
    }

    public static int getCachedGridSize() { return cachedGridSize; }
    public static int getCachedCenterX() { return cachedCenterX; }
    public static int getCachedCenterZ() { return cachedCenterZ; }
    public static byte[] getCachedGrid() { return cachedGrid; }

    public static int consumeAlertTransition(int currentAlert) {
        int prev = lastAlertLevel;
        lastAlertLevel = currentAlert;
        return currentAlert > prev ? currentAlert : 0;
    }
}
