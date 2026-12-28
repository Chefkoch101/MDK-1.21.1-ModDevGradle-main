package com.example.breachable;

import org.jetbrains.annotations.Nullable;

public final class GrandmasterClientState {
    private static GrandmasterSyncPayload current = GrandmasterSyncPayload.empty();
    private static long receivedAtMs = 0L;

    private GrandmasterClientState() {}

    public static void update(GrandmasterSyncPayload payload) {
        current = payload != null ? payload : GrandmasterSyncPayload.empty();
        receivedAtMs = System.currentTimeMillis();
    }

    public static void clear() {
        current = GrandmasterSyncPayload.empty();
        receivedAtMs = 0L;
    }

    @Nullable
    public static GrandmasterSyncPayload getFresh() {
        if (System.currentTimeMillis() - receivedAtMs > 1800L) {
            return null;
        }
        if (current.bannerMode() == 0 && current.pins().isEmpty()) {
            return null;
        }
        return current;
    }
}
