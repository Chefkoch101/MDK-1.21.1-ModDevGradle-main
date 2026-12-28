package com.example.breachable;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public final class ArmorPackClientState {
    private static volatile ArmorPackSyncPayload latest = ArmorPackSyncPayload.empty();
    private static volatile Set<UUID> platedSet = Set.of();
    private static volatile long lastUpdateMs = 0L;

    private ArmorPackClientState() {}

    public static void update(ArmorPackSyncPayload payload) {
        if (payload == null) {
            clear();
            return;
        }
        latest = payload;
        platedSet = new HashSet<>(payload.platedPlayers());
        lastUpdateMs = System.currentTimeMillis();
    }

    public static void clear() {
        latest = ArmorPackSyncPayload.empty();
        platedSet = Set.of();
        lastUpdateMs = 0L;
    }

    public static ArmorPackSyncPayload getLatest() {
        if (System.currentTimeMillis() - lastUpdateMs > 15000L && latest.equipping()) {
            return new ArmorPackSyncPayload(latest.hasPlate(), latest.plateHp(), latest.plateMaxHp(), false, 0.0F, latest.platedPlayers());
        }
        return latest;
    }

    public static boolean hasActivePlate(UUID playerUuid) {
        return platedSet.contains(playerUuid);
    }
}
