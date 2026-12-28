package com.example.breachable;

import org.jetbrains.annotations.Nullable;

/** Dedicated-server-safe client cache for WeaponModScreen. */
public final class WeaponModClientState {
    @Nullable
    private static volatile WeaponModSyncPayload latest = null;
    private static volatile boolean pendingOpen = false;
    private static volatile long revision = 0L;

    private WeaponModClientState() {}

    public static void update(WeaponModSyncPayload payload) {
        latest = payload;
        revision++;
        if (payload.openScreen()) {
            pendingOpen = true;
        }
    }

    @Nullable
    public static WeaponModSyncPayload getLatest() {
        return latest;
    }

    public static long getRevision() {
        return revision;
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
    }
}
