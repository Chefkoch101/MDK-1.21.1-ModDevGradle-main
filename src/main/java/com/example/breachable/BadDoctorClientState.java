package com.example.breachable;

import net.minecraft.util.Mth;

/** Client-side state for "The Bad Doctor" — guarantees sensitivity multiplier ALWAYS resets to 1.0F safely! */
public final class BadDoctorClientState {
    private static volatile BadDoctorSyncPayload latest = BadDoctorSyncPayload.empty();
    private static volatile long lastUpdateMs = 0L;

    private BadDoctorClientState() {}

    public static void update(BadDoctorSyncPayload payload) {
        latest = payload != null ? payload : BadDoctorSyncPayload.empty();
        lastUpdateMs = System.currentTimeMillis();
    }

    public static void clear() {
        latest = BadDoctorSyncPayload.empty();
        lastUpdateMs = 0L;
    }

    public static BadDoctorSyncPayload getLatest() {
        if (System.currentTimeMillis() - lastUpdateMs > 2500L) {
            return BadDoctorSyncPayload.empty();
        }
        return latest;
    }

    public static byte getDiseaseId() {
        return getLatest().diseaseId();
    }

    public static float getSensitivityMultiplier() {
        BadDoctorSyncPayload p = getLatest();
        if (p.diseaseId() != BadDoctorManager.DISEASE_SENSITIVITY) {
            return 1.0F;
        }
        return Mth.clamp(p.sensitivityMult(), 0.55F, 1.50F);
    }
}
