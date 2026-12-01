package com.example.breachable;

import org.jetbrains.annotations.Nullable;

/** Dedicated-server-safe client cache for the latest top-down tactical arena map snapshot. */
public final class ArenaMapClientState {
    @Nullable
    private static volatile ArenaMapPayload latest = null;
    private static volatile long revision = 0L;

    private ArenaMapClientState() {}

    public static void update(ArenaMapPayload payload) {
        latest = payload;
        revision++;
    }

    @Nullable
    public static ArenaMapPayload getLatest() {
        return latest;
    }

    public static long getRevision() {
        return revision;
    }

    public static void clear() {
        latest = null;
        revision++;
    }
}
