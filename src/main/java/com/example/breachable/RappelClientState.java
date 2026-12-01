package com.example.breachable;

import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Client-side rappel state cache (kept free of client imports for dedicated-server safety). */
public final class RappelClientState {
    public record RopeInfo(
            int playerEntityId,
            double anchorX,
            double anchorY,
            double anchorZ,
            int wallNormal3D,
            double minY,
            double maxY,
            long updatedMs
    ) {}

    private static final Map<Integer, RopeInfo> ROPES = new ConcurrentHashMap<>();

    private RappelClientState() {}

    public static void update(RappelSyncPayload payload) {
        if (!payload.active()) {
            ROPES.remove(payload.playerEntityId());
            return;
        }
        ROPES.put(payload.playerEntityId(), new RopeInfo(
                payload.playerEntityId(),
                payload.anchorX(),
                payload.anchorY(),
                payload.anchorZ(),
                payload.wallNormal3D(),
                payload.minY(),
                payload.maxY(),
                System.currentTimeMillis()
        ));
    }

    @Nullable
    public static RopeInfo getFor(int entityId) {
        RopeInfo info = ROPES.get(entityId);
        if (info == null) return null;
        if (System.currentTimeMillis() - info.updatedMs() > 6000L) {
            ROPES.remove(entityId);
            return null;
        }
        return info;
    }

    public static Collection<RopeInfo> getAll() {
        long now = System.currentTimeMillis();
        ROPES.values().removeIf(r -> now - r.updatedMs() > 6000L);
        return ROPES.values();
    }

    public static void clear() {
        ROPES.clear();
    }
}
