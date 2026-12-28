package com.example.breachable;

import org.jetbrains.annotations.Nullable;

/** Dedicated-server-safe client cache for active Bomb Site 3D objective pins. */
public final class BombSiteClientState {
    @Nullable private static volatile BombSiteSyncPayload latest = null;

    private BombSiteClientState() {}

    public static void update(BombSiteSyncPayload payload) {
        if (!payload.active() || (payload.sites().isEmpty() && !payload.hasPlanted())) {
            latest = null;
        } else {
            latest = payload;
        }
    }

    @Nullable
    public static BombSiteSyncPayload getActive() {
        BombSiteSyncPayload p = latest;
        return (p != null && p.active()) ? p : null;
    }

    public static void clear() {
        latest = null;
    }
}
