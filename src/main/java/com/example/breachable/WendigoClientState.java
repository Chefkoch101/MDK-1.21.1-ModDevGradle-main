package com.example.breachable;

public final class WendigoClientState {
    private static volatile WendigoSyncPayload latest = WendigoSyncPayload.empty();
    private static volatile long lastUpdateMs = 0L;

    private WendigoClientState() {}

    public static void update(WendigoSyncPayload payload) {
        latest = payload != null ? payload : WendigoSyncPayload.empty();
        lastUpdateMs = System.currentTimeMillis();
    }

    public static void clear() {
        latest = WendigoSyncPayload.empty();
        lastUpdateMs = 0L;
    }

    public static WendigoSyncPayload getLatest() {
        if (System.currentTimeMillis() - lastUpdateMs > 1800L) {
            return WendigoSyncPayload.empty();
        }
        return latest;
    }
}
