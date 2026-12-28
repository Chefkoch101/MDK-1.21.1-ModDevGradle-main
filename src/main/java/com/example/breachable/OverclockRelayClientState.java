package com.example.breachable;

import java.util.List;

public final class OverclockRelayClientState {
    private static volatile List<OverclockRelaySyncPayload.EnergyBeam> beams = List.of();
    private static volatile long lastUpdateMs = 0L;

    private OverclockRelayClientState() {}

    public static void update(OverclockRelaySyncPayload payload) {
        beams = payload != null ? payload.beams() : List.of();
        lastUpdateMs = System.currentTimeMillis();
    }

    public static void clear() {
        beams = List.of();
        lastUpdateMs = 0L;
    }

    public static List<OverclockRelaySyncPayload.EnergyBeam> getBeams() {
        if (System.currentTimeMillis() - lastUpdateMs > 3000L) {
            return List.of();
        }
        return beams;
    }
}
