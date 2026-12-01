package com.example.breachable;

/** Client-side drone session cache (kept free of client imports for dedicated-server safety). */
public final class DroneClientState {
    private static volatile boolean piloting = false;
    private static volatile int droneEntityId = -1;
    private static volatile boolean jammed = false;
    private static volatile float jumpReadyFrac = 1.0f;
    private static volatile float scanReadyFrac = 1.0f;
    private static volatile int droneIndex = 1;
    private static volatile int totalDrones = 1;
    private static volatile long lastUpdateMs = 0L;

    private DroneClientState() {}

    public static void update(DroneSessionPayload payload) {
        piloting = payload.piloting();
        droneEntityId = payload.droneEntityId();
        jammed = payload.jammed();
        jumpReadyFrac = payload.jumpReadyFrac();
        scanReadyFrac = payload.scanReadyFrac();
        droneIndex = payload.droneIndex();
        totalDrones = payload.totalDrones();
        lastUpdateMs = System.currentTimeMillis();
    }

    public static void clear() {
        piloting = false;
        droneEntityId = -1;
        jammed = false;
        jumpReadyFrac = 1.0f;
        scanReadyFrac = 1.0f;
        droneIndex = 1;
        totalDrones = 1;
        lastUpdateMs = 0L;
    }

    public static boolean isPiloting() {
        return piloting && droneEntityId >= 0 && (System.currentTimeMillis() - lastUpdateMs) < 5000L;
    }

    public static int getDroneEntityId() { return droneEntityId; }
    public static boolean isJammed() { return jammed; }
    public static float getJumpReadyFrac() { return jumpReadyFrac; }
    public static float getScanReadyFrac() { return scanReadyFrac; }
    public static int getDroneIndex() { return droneIndex; }
    public static int getTotalDrones() { return totalDrones; }
}
