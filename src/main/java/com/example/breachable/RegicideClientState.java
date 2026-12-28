package com.example.breachable;

public final class RegicideClientState {
    private static volatile RegicideSyncPayload latest = RegicideSyncPayload.empty();
    private static volatile long lastUpdateMs = 0L;

    private RegicideClientState() {}

    public static void update(RegicideSyncPayload payload) {
        latest = payload != null ? payload : RegicideSyncPayload.empty();
        lastUpdateMs = System.currentTimeMillis();
    }

    public static void clear() {
        latest = RegicideSyncPayload.empty();
        lastUpdateMs = 0L;
    }

    public static RegicideSyncPayload getLatest() {
        if (System.currentTimeMillis() - lastUpdateMs > 2500L) {
            return RegicideSyncPayload.empty();
        }
        return latest;
    }
}
