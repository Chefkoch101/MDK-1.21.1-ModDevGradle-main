package com.example.breachable;

import java.util.List;

/** Client-side heartbeat ping cache (kept free of client imports for dedicated-server safety). */
public final class PulseClientState {
    private static volatile boolean active = false;
    private static volatile boolean jammed = false;
    private static volatile boolean empDisabled = false;
    private static volatile boolean sharedFromTeammate = false;
    private static volatile List<PulsePingPayload.Ping> pings = List.of();
    private static volatile long lastUpdateMs = 0L;

    private PulseClientState() {}

    public static void update(PulsePingPayload payload) {
        active = payload.active();
        jammed = payload.jammed();
        empDisabled = payload.empDisabled();
        sharedFromTeammate = payload.sharedFromTeammate();
        pings = payload.pings();
        lastUpdateMs = System.currentTimeMillis();
    }

    public static void clear() {
        active = false;
        jammed = false;
        empDisabled = false;
        sharedFromTeammate = false;
        pings = List.of();
        lastUpdateMs = 0L;
    }

    public static boolean isFresh() {
        return active && (System.currentTimeMillis() - lastUpdateMs) < 1500L;
    }

    public static boolean isJammed() { return jammed; }
    public static boolean isEmpDisabled() { return empDisabled; }
    public static boolean isSharedFromTeammate() { return sharedFromTeammate; }
    public static List<PulsePingPayload.Ping> getPings() { return pings; }
    public static long getAgeMs() { return Math.max(0L, System.currentTimeMillis() - lastUpdateMs); }
}