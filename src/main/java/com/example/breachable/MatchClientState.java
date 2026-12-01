package com.example.breachable;

import org.jetbrains.annotations.Nullable;

/** Client-side match GUI state cache (kept free of client imports for dedicated-server safety). */
public final class MatchClientState {
    @Nullable
    private static volatile MatchSyncPayload latest = null;
    private static volatile boolean pendingOpen = false;
    private static volatile long revision = 0L;
    private static volatile long lastUpdateMs = 0L;

    private MatchClientState() {}

    public static void update(MatchSyncPayload payload) {
        latest = payload;
        revision++;
        lastUpdateMs = System.currentTimeMillis();
        if (payload.openGui()) {
            pendingOpen = true;
        }
    }

    @Nullable
    public static MatchSyncPayload getLatest() {
        return latest;
    }

    public static long getRevision() {
        return revision;
    }

    public static long getLastUpdateMs() {
        return lastUpdateMs;
    }

    public static boolean consumePendingOpen() {
        if (pendingOpen) {
            pendingOpen = false;
            return true;
        }
        return false;
    }

    public static void clear() {
        latest = null;
        pendingOpen = false;
        lastUpdateMs = 0L;
    }
}
