package com.example.breachable;

import org.jetbrains.annotations.Nullable;

/** Client-side round/match summary cache (kept free of client imports for dedicated-server safety). */
public final class MatchSummaryClientState {
    @Nullable
    private static volatile MatchSummaryPayload latest = null;
    private static volatile long receivedAtMs = 0L;

    private MatchSummaryClientState() {}

    public static void update(MatchSummaryPayload payload) {
        if (!payload.active()) {
            latest = null;
            receivedAtMs = 0L;
            return;
        }
        latest = payload;
        receivedAtMs = System.currentTimeMillis();
    }

    public static void clear() {
        latest = null;
        receivedAtMs = 0L;
    }

    @Nullable
    public static MatchSummaryPayload getActive() {
        MatchSummaryPayload p = latest;
        if (p == null || !p.active()) return null;
        long elapsed = System.currentTimeMillis() - receivedAtMs;
        int dur = Math.max(2000, p.displayDurationMs());
        if (elapsed > dur) {
            latest = null;
            return null;
        }
        return p;
    }
}
