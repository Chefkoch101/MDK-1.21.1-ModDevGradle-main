package com.example.breachable;

/** Client-side state holder without client imports (safe to reference from common network handlers). */
public final class SilentStepClientState {
    private static volatile boolean visible = false;
    private static volatile boolean active = false;
    private static volatile boolean empDisabled = false;
    private static volatile float chargeFrac = 1.0f;

    private SilentStepClientState() {}

    public static void update(SilentStepPayload payload) {
        visible = payload.visible();
        active = payload.active();
        empDisabled = payload.empDisabled();
        chargeFrac = payload.chargeFrac();
    }

    public static void clear() {
        visible = false;
        active = false;
        empDisabled = false;
        chargeFrac = 1.0f;
    }

    public static boolean isVisible() { return visible; }
    public static boolean isActive() { return active; }
    public static boolean isEmpDisabled() { return empDisabled; }
    public static float getChargeFrac() { return chargeFrac; }
}
