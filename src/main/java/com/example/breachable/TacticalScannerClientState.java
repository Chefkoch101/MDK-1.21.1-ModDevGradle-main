package com.example.breachable;

import java.util.List;

/** Client-side tactical scanner cache (kept free of client imports for dedicated-server safety). */
public final class TacticalScannerClientState {
    private static volatile boolean active = false;
    private static volatile boolean jammed = false;
    private static volatile boolean empDisabled = false;
    private static volatile boolean depleted = false;
    private static volatile float batteryFrac = 1.0f;
    private static volatile List<TacticalScanPayload.TargetInfo> targets = List.of();
    private static volatile long lastUpdateMs = 0L;

    private TacticalScannerClientState() {}

    public static void update(TacticalScanPayload p) {
        active = p.active();
        jammed = p.jammed();
        empDisabled = p.empDisabled();
        depleted = p.depleted();
        batteryFrac = p.batteryFrac();
        targets = p.targets();
        lastUpdateMs = System.currentTimeMillis();
    }

    public static void clear() {
        active = false;
        jammed = false;
        empDisabled = false;
        depleted = false;
        batteryFrac = 1.0f;
        targets = List.of();
        lastUpdateMs = 0L;
    }

    public static boolean isFresh() {
        return active && (System.currentTimeMillis() - lastUpdateMs) < 3500L;
    }

    public static boolean isJammed() { return jammed; }
    public static boolean isEmpDisabled() { return empDisabled; }
    public static boolean isDepleted() { return depleted; }
    public static float getBatteryFrac() { return batteryFrac; }
    public static List<TacticalScanPayload.TargetInfo> getTargets() { return targets; }
}
