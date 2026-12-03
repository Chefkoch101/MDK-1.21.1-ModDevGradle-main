package com.example.breachable;

import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Dedicated-server-safe client cache of active on-wall R6 Reinforcement & Barricade deployments. */
public final class DeployLockClientState {
    public static final class ActiveEntry {
        public final UUID deployerUuid;
        public final byte mode;
        public final Direction frontFace;
        public final int minX, minY, minZ;
        public final int maxX, maxY, maxZ;
        public final int totalTicks;
        public final long syncStartMs;
        public final int syncElapsedTicks;

        ActiveEntry(DeployLockPayload p) {
            this.deployerUuid = p.deployerUuid();
            this.mode = p.mode();
            this.frontFace = p.frontFace();
            this.minX = p.minX();
            this.minY = p.minY();
            this.minZ = p.minZ();
            this.maxX = p.maxX();
            this.maxY = p.maxY();
            this.maxZ = p.maxZ();
            this.totalTicks = Math.max(1, p.totalTicks());
            this.syncStartMs = System.currentTimeMillis();
            this.syncElapsedTicks = p.elapsedTicks();
        }

        public float getProgress() {
            float elapsed = this.syncElapsedTicks + ((System.currentTimeMillis() - this.syncStartMs) / 50.0F);
            return Mth.clamp(elapsed / (float) this.totalTicks, 0.0F, 1.0F);
        }

        public boolean isExpired() {
            long maxMs = (this.totalTicks * 50L) + 1200L;
            return (System.currentTimeMillis() - this.syncStartMs) > maxMs;
        }
    }

    private static final Map<UUID, ActiveEntry> ACTIVE = new ConcurrentHashMap<>();

    private DeployLockClientState() {}

    public static void update(DeployLockPayload p) {
        if (!p.active() || p.mode() == DeployLockPayload.MODE_NONE) {
            ACTIVE.remove(p.deployerUuid());
        } else {
            ACTIVE.put(p.deployerUuid(), new ActiveEntry(p));
        }
    }

    public static void clear() {
        ACTIVE.clear();
    }

    @Nullable
    public static ActiveEntry get(UUID playerUuid) {
        if (playerUuid == null) return null;
        ActiveEntry e = ACTIVE.get(playerUuid);
        if (e != null && e.isExpired()) {
            ACTIVE.remove(playerUuid);
            return null;
        }
        return e;
    }

    public static Collection<ActiveEntry> getAll() {
        ACTIVE.values().removeIf(ActiveEntry::isExpired);
        return ACTIVE.values();
    }
}
