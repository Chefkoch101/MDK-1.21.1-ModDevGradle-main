package com.example.breachable;

import org.jetbrains.annotations.Nullable;

public final class CareerStatsClientState {
    @Nullable
    private static volatile CareerStatsPayload latest = null;
    private static volatile long revision = 0L;

    private CareerStatsClientState() {}

    public static void update(CareerStatsPayload payload) {
        latest = payload;
        revision++;
    }

    public static void clear() {
        latest = null;
        revision++;
    }

    @Nullable
    public static CareerStatsPayload getLatest() {
        return latest;
    }

    public static long getRevision() {
        return revision;
    }
}
