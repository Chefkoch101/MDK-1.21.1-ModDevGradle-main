package com.example.breachable;

import java.util.List;

/** Dedicated-server-safe client cache for the active unlimited R6 Tactical Inventory state. */
public final class TacticalInvClientState {
    private static volatile boolean active = false;
    private static volatile String teamSide = "";
    private static volatile int serverSelectedVirtualIndex = 0;
    private static volatile List<TacticalInvSyncPayload.SlotEntry> slots = List.of();
    private static volatile long revision = 0L;

    private TacticalInvClientState() {}

    public static void update(TacticalInvSyncPayload payload) {
        active = payload.active();
        teamSide = payload.teamSide() != null ? payload.teamSide() : "";
        serverSelectedVirtualIndex = payload.selectedVirtualIndex();
        slots = payload.slots() != null ? payload.slots() : List.of();
        revision++;
    }

    public static boolean isActive() { return active; }
    public static String getTeamSide() { return teamSide; }
    public static int getServerSelectedVirtualIndex() { return serverSelectedVirtualIndex; }
    public static List<TacticalInvSyncPayload.SlotEntry> getSlots() { return slots; }
    public static long getRevision() { return revision; }

    public static void clear() {
        active = false;
        teamSide = "";
        serverSelectedVirtualIndex = 0;
        slots = List.of();
        revision++;
    }
}
