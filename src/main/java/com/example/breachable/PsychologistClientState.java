package com.example.breachable;

import org.jetbrains.annotations.Nullable;

/** Dedicated-server-safe client cache for Psychologist Tablet UI & active stealth trips. */
public final class PsychologistClientState {
    @Nullable
    private static volatile PsychologistTabletPayload pendingTablet = null;

    @Nullable
    private static volatile PsychologistTripPayload pendingTrip = null;

    private PsychologistClientState() {}

    public static void queueOpenTablet(PsychologistTabletPayload payload) {
        pendingTablet = payload;
    }

    @Nullable
    public static PsychologistTabletPayload consumePendingTablet() {
        PsychologistTabletPayload p = pendingTablet;
        if (p != null) pendingTablet = null;
        return p;
    }

    public static void queueTrip(PsychologistTripPayload payload) {
        pendingTrip = payload;
    }

    @Nullable
    public static PsychologistTripPayload consumePendingTrip() {
        PsychologistTripPayload p = pendingTrip;
        if (p != null) pendingTrip = null;
        return p;
    }

    public static void clear() {
        pendingTablet = null;
        pendingTrip = null;
    }
}
