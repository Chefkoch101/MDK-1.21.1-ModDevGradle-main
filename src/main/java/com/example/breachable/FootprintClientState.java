package com.example.breachable;

import java.util.List;

/** Dedicated-server-safe client cache for active footprint trails and visor state. */
public final class FootprintClientState {
    private static volatile boolean active = false;
    private static volatile boolean jammed = false;
    private static volatile boolean empDisabled = false;
    private static volatile boolean damageStatic = false;
    private static volatile List<FootprintSyncPayload.Print> prints = List.of();
    private static volatile long lastUpdateMs = 0L;

    private FootprintClientState() {}

    public static void update(FootprintSyncPayload payload) {
        active = payload.active();
        jammed = payload.jammed();
        empDisabled = payload.empDisabled();
        damageStatic = payload.damageStatic();
        prints = payload.prints();
        lastUpdateMs = System.currentTimeMillis();
    }

    public static void clear() {
        active = false;
        jammed = false;
        empDisabled = false;
        damageStatic = false;
        prints = List.of();
        lastUpdateMs = 0L;
    }

    public static boolean isFresh() {
        return active && (System.currentTimeMillis() - lastUpdateMs) < 3500L;
    }

    public static boolean isJammed() { return jammed; }
    public static boolean isEmpDisabled() { return empDisabled; }
    public static boolean isDamageStatic() { return damageStatic; }
    public static List<FootprintSyncPayload.Print> getPrints() { return prints; }
}
