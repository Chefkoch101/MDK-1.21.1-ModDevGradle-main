package com.example.breachable;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class BreachNetwork {
    private BreachNetwork() {}

    public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(
                PulsePingPayload.TYPE,
                PulsePingPayload.STREAM_CODEC,
                BreachNetwork::handlePulsePing
        );
        registrar.playToClient(
                DroneSessionPayload.TYPE,
                DroneSessionPayload.STREAM_CODEC,
                BreachNetwork::handleDroneSession
        );
        registrar.playToClient(
                DronePilotsPayload.TYPE,
                DronePilotsPayload.STREAM_CODEC,
                BreachNetwork::handleDronePilots
        );
        registrar.playToServer(
                DroneControlPayload.TYPE,
                DroneControlPayload.STREAM_CODEC,
                BreachNetwork::handleDroneControl
        );
        registrar.playToClient(
                MatchSyncPayload.TYPE,
                MatchSyncPayload.STREAM_CODEC,
                BreachNetwork::handleMatchSync
        );
        registrar.playToServer(
                MatchActionPayload.TYPE,
                MatchActionPayload.STREAM_CODEC,
                BreachNetwork::handleMatchAction
        );
        registrar.playToClient(
                RappelSyncPayload.TYPE,
                RappelSyncPayload.STREAM_CODEC,
                BreachNetwork::handleRappelSync
        );
        registrar.playToServer(
                RappelInputPayload.TYPE,
                RappelInputPayload.STREAM_CODEC,
                BreachNetwork::handleRappelInput
        );
        registrar.playToClient(
                TacticalScanPayload.TYPE,
                TacticalScanPayload.STREAM_CODEC,
                BreachNetwork::handleTacticalScan
        );
        registrar.playToClient(
                MatchSummaryPayload.TYPE,
                MatchSummaryPayload.STREAM_CODEC,
                BreachNetwork::handleMatchSummary
        );
        registrar.playToClient(
                SilentStepPayload.TYPE,
                SilentStepPayload.STREAM_CODEC,
                BreachNetwork::handleSilentStep
        );
        registrar.playToClient(
                ArenaMapPayload.TYPE,
                ArenaMapPayload.STREAM_CODEC,
                BreachNetwork::handleArenaMap
        );
        registrar.playToClient(
                FootprintSyncPayload.TYPE,
                FootprintSyncPayload.STREAM_CODEC,
                BreachNetwork::handleFootprintSync
        );
        registrar.playToClient(
                MatchRosterPayload.TYPE,
                MatchRosterPayload.STREAM_CODEC,
                BreachNetwork::handleMatchRoster
        );
        registrar.playToServer(
                KitEditorActionPayload.TYPE,
                KitEditorActionPayload.STREAM_CODEC,
                BreachNetwork::handleKitEditorAction
        );
        registrar.playToClient(
                SquadConfigPayload.TYPE,
                SquadConfigPayload.STREAM_CODEC,
                BreachNetwork::handleSquadConfig
        );
        registrar.playToServer(
                SquadConfigActionPayload.TYPE,
                SquadConfigActionPayload.STREAM_CODEC,
                BreachNetwork::handleSquadConfigAction
        );
        registrar.playToClient(
                MiraSyncPayload.TYPE,
                MiraSyncPayload.STREAM_CODEC,
                BreachNetwork::handleMiraSync
        );
        registrar.playToClient(
                DeployLockPayload.TYPE,
                DeployLockPayload.STREAM_CODEC,
                BreachNetwork::handleDeployLock
        );
        registrar.playToClient(
                GadgetLaserSyncPayload.TYPE,
                GadgetLaserSyncPayload.STREAM_CODEC,
                BreachNetwork::handleGadgetLasers
        );
    }

    private static void handlePulsePing(PulsePingPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> PulseClientState.update(payload));
    }

    private static void handleDroneSession(DroneSessionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> DroneClientState.update(payload));
    }

    private static void handleDronePilots(DronePilotsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> DronePilotsClientState.update(payload));
    }

    private static void handleDroneControl(DroneControlPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                DroneManager.handleControlInput(serverPlayer, payload);
            }
        });
    }

    private static void handleMatchSync(MatchSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> MatchClientState.update(payload));
    }

    private static void handleMatchAction(MatchActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                MatchManager.handleClientAction(serverPlayer, payload);
            }
        });
    }

    private static void handleRappelSync(RappelSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> RappelClientState.update(payload));
    }

    private static void handleRappelInput(RappelInputPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                RappelManager.handleInput(serverPlayer, payload);
            }
        });
    }

    private static void handleTacticalScan(TacticalScanPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> TacticalScannerClientState.update(payload));
    }

    private static void handleMatchSummary(MatchSummaryPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> MatchSummaryClientState.update(payload));
    }

    private static void handleSilentStep(SilentStepPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> SilentStepClientState.update(payload));
    }

    private static void handleArenaMap(ArenaMapPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ArenaMapClientState.update(payload));
    }

    private static void handleFootprintSync(FootprintSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> FootprintClientState.update(payload));
    }

    private static void handleMatchRoster(MatchRosterPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> MatchRosterClientState.update(payload));
    }

    private static void handleKitEditorAction(KitEditorActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                MatchManager.handleKitEditorAction(serverPlayer, payload);
            }
        });
    }

    private static void handleSquadConfig(SquadConfigPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> SquadClientState.queueOpen(payload));
    }

    private static void handleSquadConfigAction(SquadConfigActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                SquadManager.handleConfigAction(serverPlayer, payload);
            }
        });
    }

    private static void handleMiraSync(MiraSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> MiraClientState.update(payload));
    }

    private static void handleDeployLock(DeployLockPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> DeployLockClientState.update(payload));
    }

    private static void handleGadgetLasers(GadgetLaserSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> GadgetLaserClientState.update(payload));
    }
}
