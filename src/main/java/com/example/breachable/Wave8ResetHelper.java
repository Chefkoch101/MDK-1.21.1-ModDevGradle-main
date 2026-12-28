package com.example.breachable;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.List;

/**
 * Ensures /breach reset, /breach clear, and MatchManager round/match resets cleanly remove
 * all Wave 8 & Wave 9 entities, SavedData gadgets, and client visual overlays.
 */
public final class Wave8ResetHelper {
    private Wave8ResetHelper() {}

    public static void resetAll(ServerLevel level) {
        // 1. Remove all Surya Laser Gates (Aruni)
        SuryaGateManager.clearAllGates(level);

        // 2. Discard all Wave 8 & 9 entities (Denari, Siphon, S.E.L.M.A., flying Kinetic Discs)
        List<Entity> toDiscard = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof DenariConnectorEntity
                    || e instanceof SiphonDisruptorEntity
                    || e instanceof SelmaBreacherEntity
                    || e instanceof KineticDiscEntity
                    || e instanceof ElectroClawEntity) {
                toDiscard.add(e);
            }
        }
        for (Entity e : toDiscard) {
            e.discard();
        }

        // 3. Remove all Spring Snap Traps (Frost) & unpin any trapped players
        SnapTrapManager.clearAll(level);
        SanityStationManager.clearAll(level);
        PsychologistManager.clearAll();
        PestManager.clearAll(level);
        DeimosManager.clearAll(level);
        TacticalRadarManager.clearStates();
        MotionScannerManager.clearAll(level);
        ElectroClawManager.clearLevel(level);
        KingManager.clearRoundState(level);
        EchoVisorManager.clearRoundState(level);
        RegicideManager.clearRoundState(level);
        ArmorPackManager.clearAll(level);
        SiphonWhipManager.clearAll(level);
        OverclockRelayManager.clearAll(level);
        DeadeyeManager.clearAll(level);
        BadCompositionManager.clearAll(level);
        WendigoManager.clearAll(level);
        DeadeyeHomingManager.clearAll(level);
        BadDoctorManager.clearAll(level);

        // 4. Remove all Kinetic Stone Barriers (Azami)
        KineticBarrierManager.clearAll(level);

        // 5. End any active Pocket Dimensions & restore hunters' items / strip temporary claws
        PocketDimensionManager.clearLevel(level);

        // 6. Clear Maverick dwell cache
        MaverickTorchManager.clearStates();
        BreachSniperManager.clearStates();
        SpectatorHudManager.clearAll();
        LeanManager.clearAll();
        TacticalInventoryManager.clearAll();

        // 7. Broadcast empty gadget state immediately so clients hide all laser gates/beams/tethers/rifts
        GadgetLaserSyncPayload.broadcastLevel(level);
    }
}
