package com.example.breachable;

import java.util.UUID;

public final class SiphonWhipClientState {
    private static volatile SiphonWhipSyncPayload latest = SiphonWhipSyncPayload.empty();
    private static volatile long lastUpdateMs = 0L;

    private SiphonWhipClientState() {}

    public static void update(SiphonWhipSyncPayload payload) {
        latest = payload != null ? payload : SiphonWhipSyncPayload.empty();
        lastUpdateMs = System.currentTimeMillis();
    }

    public static void clear() {
        latest = SiphonWhipSyncPayload.empty();
        lastUpdateMs = 0L;
    }

    public static SiphonWhipSyncPayload getLatest() {
        if (System.currentTimeMillis() - lastUpdateMs > 1800L) {
            return SiphonWhipSyncPayload.empty();
        }
        return latest;
    }

    public static boolean isPlayerTethering(UUID playerUuid) {
        SiphonWhipSyncPayload p = getLatest();
        for (SiphonWhipSyncPayload.TetherArc arc : p.tethers()) {
            if (arc.casterUuid().equals(playerUuid)) return true;
        }
        return false;
    }
}
