package com.example.breachable;

/** Dedicated-server-safe client cache for player Sanity and pending custom TaCZ fumble clips. */
public final class SanityClientState {
    public static final int FUMBLE_NONE = 0;
    public static final int FUMBLE_MISSED_MAGWELL = 1;
    public static final int FUMBLE_DROPPED_MAG = 2;

    private static volatile boolean enabled = true;
    private static volatile float sanity = 1.0f;

    private static volatile int pendingFumbleType = FUMBLE_NONE;
    private static volatile boolean pendingPreviewCommand = false;
    private static volatile long pendingQueuedMs = 0L;
    private static volatile int lastFumbleId = -1;

    private SanityClientState() {}

    public static void update(SanitySyncPayload payload) {
        enabled = payload.enabled();
        sanity = Math.max(0.0f, Math.min(1.0f, payload.sanity()));
        if (payload.triggerFumbleType() > FUMBLE_NONE && payload.fumbleId() != lastFumbleId) {
            lastFumbleId = payload.fumbleId();
            pendingFumbleType = payload.triggerFumbleType();
            pendingPreviewCommand = payload.previewCommand();
            pendingQueuedMs = System.currentTimeMillis();
        }
    }

    public static boolean isEnabled() {
        return enabled && Wave8Config.SANITY_ENABLED.get();
    }

    public static float getSanity() {
        return isEnabled() ? sanity : 1.0f;
    }

    public static int getPendingFumbleType() {
        if (pendingFumbleType == FUMBLE_NONE) return FUMBLE_NONE;
        if (System.currentTimeMillis() - pendingQueuedMs > 1200L) {
            pendingFumbleType = FUMBLE_NONE;
            pendingPreviewCommand = false;
            return FUMBLE_NONE;
        }
        return pendingFumbleType;
    }

    public static boolean isPendingPreviewCommand() {
        return pendingPreviewCommand;
    }

    public static void clearPendingFumble() {
        pendingFumbleType = FUMBLE_NONE;
        pendingPreviewCommand = false;
    }

    public static void clear() {
        enabled = true;
        sanity = 1.0f;
        pendingFumbleType = FUMBLE_NONE;
        pendingPreviewCommand = false;
        pendingQueuedMs = 0L;
        lastFumbleId = -1;
    }
}
