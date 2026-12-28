package com.example.breachable;

import org.jetbrains.annotations.Nullable;

/** Dedicated-server-safe client cache for active Seismic Motion Scanner overlays & 3D markers. */
public final class MotionScannerClientState {
    @Nullable private static volatile MotionScannerSyncPayload latest = null;
    private static volatile long lastUpdateMs = 0L;

    private MotionScannerClientState() {}

    public static void update(MotionScannerSyncPayload payload) {
        if (!payload.active()) {
            latest = null;
            lastUpdateMs = 0L;
        } else {
            latest = payload;
            lastUpdateMs = System.currentTimeMillis();
        }
    }

    @Nullable
    public static MotionScannerSyncPayload getFresh() {
        MotionScannerSyncPayload p = latest;
        if (p == null || !p.active()) return null;
        if ((System.currentTimeMillis() - lastUpdateMs) > 2500L) {
            latest = null;
            return null;
        }
        return p;
    }

    public static void clear() {
        latest = null;
        lastUpdateMs = 0L;
    }
}
