package com.example.breachable;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

public final class GadgetLaserClientState {
    private static volatile List<GadgetLaserSyncPayload.SuryaEntry> suryaGates = List.of();
    private static volatile List<GadgetLaserSyncPayload.BeamEntry> denariBeams = List.of();
    private static volatile List<GadgetLaserSyncPayload.TetherEntry> siphonTethers = List.of();
    private static volatile List<GadgetLaserSyncPayload.SelmaEntry> selmaBreachers = List.of();
    private static volatile List<GadgetLaserSyncPayload.PocketRiftEntry> pocketRifts = List.of();

    private GadgetLaserClientState() {}

    public static void update(GadgetLaserSyncPayload payload) {
        suryaGates = payload.suryaGates();
        denariBeams = payload.denariBeams();
        siphonTethers = payload.siphonTethers();
        selmaBreachers = payload.selmaBreachers();
        pocketRifts = payload.pocketRifts();
    }

    public static void clear() {
        suryaGates = List.of();
        denariBeams = List.of();
        siphonTethers = List.of();
        selmaBreachers = List.of();
        pocketRifts = List.of();
    }

    public static List<GadgetLaserSyncPayload.SuryaEntry> getSuryaGates() { return suryaGates; }
    public static List<GadgetLaserSyncPayload.BeamEntry> getDenariBeams() { return denariBeams; }
    public static List<GadgetLaserSyncPayload.TetherEntry> getSiphonTethers() { return siphonTethers; }
    public static List<GadgetLaserSyncPayload.SelmaEntry> getSelmaBreachers() { return selmaBreachers; }
    public static List<GadgetLaserSyncPayload.PocketRiftEntry> getPocketRifts() { return pocketRifts; }

    @Nullable
    public static UUID getPocketPartner(UUID playerUuid) {
        if (playerUuid == null) return null;
        for (GadgetLaserSyncPayload.PocketRiftEntry r : pocketRifts) {
            if (r.hunterUuid().equals(playerUuid)) return r.captiveUuid();
            if (r.captiveUuid().equals(playerUuid)) return r.hunterUuid();
        }
        return null;
    }

    public static boolean isInPocketDimension(UUID playerUuid) {
        return getPocketPartner(playerUuid) != null;
    }

    public static boolean isPocketHunter(UUID playerUuid) {
        if (playerUuid == null) return false;
        for (GadgetLaserSyncPayload.PocketRiftEntry r : pocketRifts) {
            if (r.hunterUuid().equals(playerUuid)) return true;
        }
        return false;
    }

    public static boolean isPocketCaptive(UUID playerUuid) {
        if (playerUuid == null) return false;
        for (GadgetLaserSyncPayload.PocketRiftEntry r : pocketRifts) {
            if (r.captiveUuid().equals(playerUuid)) return true;
        }
        return false;
    }

    /**
     * Player visibility rules for the in-map Pocket Dimension:
     * - Inside a Pocket Dimension: you ONLY see yourself and your paired opponent; all other players are hidden.
     * - Outside in the live map: players currently inside a Pocket Dimension are completely hidden.
     * - Spectators can always see everyone.
     */
    public static boolean shouldHidePlayerFromLocal(@Nullable Player localPlayer, @Nullable Player renderedPlayer) {
        if (localPlayer == null || renderedPlayer == null) return false;
        if (localPlayer.isSpectator()) return false;

        UUID localId = localPlayer.getUUID();
        UUID otherId = renderedPlayer.getUUID();
        if (localId.equals(otherId)) return false;

        UUID partner = getPocketPartner(localId);
        if (partner != null) {
            return !otherId.equals(partner);
        }
        return isInPocketDimension(otherId);
    }

    /** Hides non-player living entities (bots, holo decoys, twin shells, mobs) while inside the Pocket Dimension. */
    public static boolean shouldHideLivingFromLocal(@Nullable Player localPlayer, @Nullable LivingEntity entity) {
        if (localPlayer == null || entity == null) return false;
        if (localPlayer.isSpectator()) return false;
        if (entity instanceof Player) return false;
        return isInPocketDimension(localPlayer.getUUID());
    }
}
