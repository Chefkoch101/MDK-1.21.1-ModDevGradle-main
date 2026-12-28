package com.example.breachable;

import net.minecraft.core.BlockPos;

public final class BadCompositionClientState {
    private static volatile BadCompositionSyncPayload latest = BadCompositionSyncPayload.empty();
    private static volatile long lastUpdateMs = 0L;

    private BadCompositionClientState() {}

    public static void update(BadCompositionSyncPayload payload) {
        latest = payload != null ? payload : BadCompositionSyncPayload.empty();
        lastUpdateMs = System.currentTimeMillis();
    }

    public static void clear() {
        latest = BadCompositionSyncPayload.empty();
        lastUpdateMs = 0L;
    }

    public static BadCompositionSyncPayload getLatest() {
        if (System.currentTimeMillis() - lastUpdateMs > 2500L) {
            return BadCompositionSyncPayload.empty();
        }
        return latest;
    }

    /** Returns true if the local client is allowed to see a selection outline on this score block. */
    public static boolean isBlockVisibleToLocal(BlockPos pos) {
        BadCompositionSyncPayload p = getLatest();
        for (BadCompositionSyncPayload.VisibleScore s : p.visibleScores()) {
            if (s.x() == pos.getX() && s.y() == pos.getY() && s.z() == pos.getZ()) {
                return true;
            }
        }
        return false;
    }
}
