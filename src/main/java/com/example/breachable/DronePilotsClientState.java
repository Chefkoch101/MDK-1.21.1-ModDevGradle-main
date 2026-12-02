package com.example.breachable;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Dedicated-server-safe client cache of players currently piloting drones or cameras. */
public final class DronePilotsClientState {
    private static volatile Set<UUID> activePilots = Collections.emptySet();

    private DronePilotsClientState() {}

    public static void update(DronePilotsPayload payload) {
        if (payload.pilotUuids().isEmpty()) {
            activePilots = Collections.emptySet();
        } else {
            activePilots = Collections.unmodifiableSet(new HashSet<>(payload.pilotUuids()));
        }
    }

    public static void clear() {
        activePilots = Collections.emptySet();
    }

    public static boolean isPiloting(UUID playerUuid) {
        return playerUuid != null && activePilots.contains(playerUuid);
    }
}
