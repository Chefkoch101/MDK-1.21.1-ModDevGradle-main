package com.example.breachable;

import org.jetbrains.annotations.Nullable;

/** Dedicated-server-safe client cache for opening the Team Leader squad config GUI. */
public final class SquadClientState {
    @Nullable
    private static volatile SquadConfigPayload pendingPayload = null;

    private SquadClientState() {}

    public static void queueOpen(SquadConfigPayload payload) {
        pendingPayload = payload;
    }

    @Nullable
    public static SquadConfigPayload consumePendingOpen() {
        SquadConfigPayload p = pendingPayload;
        if (p != null) {
            pendingPayload = null;
        }
        return p;
    }

    public static void clear() {
        pendingPayload = null;
    }
}
