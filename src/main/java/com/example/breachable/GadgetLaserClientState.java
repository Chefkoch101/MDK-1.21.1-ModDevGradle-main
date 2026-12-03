package com.example.breachable;

import java.util.List;

public final class GadgetLaserClientState {
    private static volatile List<GadgetLaserSyncPayload.SuryaEntry> suryaGates = List.of();
    private static volatile List<GadgetLaserSyncPayload.BeamEntry> denariBeams = List.of();
    private static volatile List<GadgetLaserSyncPayload.TetherEntry> siphonTethers = List.of();
    private static volatile List<GadgetLaserSyncPayload.SelmaEntry> selmaBreachers = List.of();

    private GadgetLaserClientState() {}

    public static void update(GadgetLaserSyncPayload payload) {
        suryaGates = payload.suryaGates();
        denariBeams = payload.denariBeams();
        siphonTethers = payload.siphonTethers();
        selmaBreachers = payload.selmaBreachers();
    }

    public static void clear() {
        suryaGates = List.of();
        denariBeams = List.of();
        siphonTethers = List.of();
        selmaBreachers = List.of();
    }

    public static List<GadgetLaserSyncPayload.SuryaEntry> getSuryaGates() { return suryaGates; }
    public static List<GadgetLaserSyncPayload.BeamEntry> getDenariBeams() { return denariBeams; }
    public static List<GadgetLaserSyncPayload.TetherEntry> getSiphonTethers() { return siphonTethers; }
    public static List<GadgetLaserSyncPayload.SelmaEntry> getSelmaBreachers() { return selmaBreachers; }
}
