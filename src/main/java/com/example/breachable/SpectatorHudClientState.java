package com.example.breachable;

import org.jetbrains.annotations.Nullable;

/** Dedicated-server-safe client cache for the Spectator Inventory/Weapon/Ammo HUD. */
public final class SpectatorHudClientState {
    @Nullable
    private static volatile SpectatorHudSyncPayload latest = null;
    private static volatile long lastUpdateMs = 0L;

    private SpectatorHudClientState() {}

    public static void update(SpectatorHudSyncPayload payload) {
        if (payload == null || !payload.active()) {
            latest = null;
            lastUpdateMs = 0L;
            return;
        }
        latest = payload;
        lastUpdateMs = System.currentTimeMillis();
    }

    public static void clear() {
        latest = null;
        lastUpdateMs = 0L;
    }

    @Nullable
    public static SpectatorHudSyncPayload getActive() {
        SpectatorHudSyncPayload p = latest;
        if (p == null || !p.active()) return null;
        if (System.currentTimeMillis() - lastUpdateMs > 3000L) return null;
        return p;
    }
}
