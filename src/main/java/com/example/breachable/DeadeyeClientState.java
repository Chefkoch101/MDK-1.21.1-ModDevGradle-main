package com.example.breachable;

public final class DeadeyeClientState {
    private static volatile DeadeyeSyncPayload latest = DeadeyeSyncPayload.empty();
    private static volatile long lastUpdateMs = 0L;

    private DeadeyeClientState() {}

    public static void update(DeadeyeSyncPayload payload) {
        latest = payload != null ? payload : DeadeyeSyncPayload.empty();
        lastUpdateMs = System.currentTimeMillis();
    }

    public static void clear() {
        latest = DeadeyeSyncPayload.empty();
        lastUpdateMs = 0L;
    }

    public static DeadeyeSyncPayload getLatest() {
        if (System.currentTimeMillis() - lastUpdateMs > 1600L) {
            return DeadeyeSyncPayload.empty();
        }
        return latest;
    }
}
