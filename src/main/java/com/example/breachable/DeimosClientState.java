package com.example.breachable;

import org.jetbrains.annotations.Nullable;

/** Dedicated-server-safe client cache for Deimos DeathMARK menu & live tracking HUD. */
public final class DeimosClientState {
    @Nullable private static volatile DeimosMenuPayload pendingMenu = null;
    @Nullable private static volatile DeimosSyncPayload latestSync = null;
    private static volatile long lastSyncMs = 0L;

    private DeimosClientState() {}

    public static void queueOpenMenu(DeimosMenuPayload payload) {
        pendingMenu = payload;
    }

    @Nullable
    public static DeimosMenuPayload consumePendingMenu() {
        DeimosMenuPayload p = pendingMenu;
        pendingMenu = null;
        return p;
    }

    public static void updateSync(DeimosSyncPayload payload) {
        if (!payload.active()) {
            latestSync = null;
            lastSyncMs = 0L;
        } else {
            latestSync = payload;
            lastSyncMs = System.currentTimeMillis();
        }
    }

    @Nullable
    public static DeimosSyncPayload getActiveSync() {
        DeimosSyncPayload s = latestSync;
        if (s == null || !s.active()) return null;
        if ((System.currentTimeMillis() - lastSyncMs) > 2500L) {
            latestSync = null;
            return null;
        }
        return s;
    }

    public static void clear() {
        pendingMenu = null;
        latestSync = null;
        lastSyncMs = 0L;
    }
}
