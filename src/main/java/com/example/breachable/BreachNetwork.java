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
        registrar.playToServer(
                FootprintScanActionPayload.TYPE,
                FootprintScanActionPayload.STREAM_CODEC,
                BreachNetwork::handleFootprintScanAction
        );
        registrar.playToClient(
                FootprintMarkerPayload.TYPE,
                FootprintMarkerPayload.STREAM_CODEC,
                BreachNetwork::handleFootprintMarker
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
        registrar.playToClient(
                KillfeedPayload.TYPE,
                KillfeedPayload.STREAM_CODEC,
                BreachNetwork::handleKillfeed
        );
        registrar.playToClient(
                CareerStatsPayload.TYPE,
                CareerStatsPayload.STREAM_CODEC,
                BreachNetwork::handleCareerStats
        );
        registrar.playToClient(
                SanitySyncPayload.TYPE,
                SanitySyncPayload.STREAM_CODEC,
                BreachNetwork::handleSanitySync
        );
        registrar.playToClient(
                PsychologistTabletPayload.TYPE,
                PsychologistTabletPayload.STREAM_CODEC,
                BreachNetwork::handlePsychologistTablet
        );
        registrar.playToServer(
                PsychologistActionPayload.TYPE,
                PsychologistActionPayload.STREAM_CODEC,
                BreachNetwork::handlePsychologistAction
        );
        registrar.playToClient(
                PsychologistTripPayload.TYPE,
                PsychologistTripPayload.STREAM_CODEC,
                BreachNetwork::handlePsychologistTrip
        );
        registrar.playToServer(
                BreachSniperActionPayload.TYPE,
                BreachSniperActionPayload.STREAM_CODEC,
                BreachNetwork::handleBreachSniperAction
        );
        registrar.playToClient(
                BreachSniperStatePayload.TYPE,
                BreachSniperStatePayload.STREAM_CODEC,
                BreachNetwork::handleBreachSniperState
        );
        registrar.playToClient(
                SpectatorHudSyncPayload.TYPE,
                SpectatorHudSyncPayload.STREAM_CODEC,
                BreachNetwork::handleSpectatorHudSync
        );
        registrar.playToServer(
                LeanActionPayload.TYPE,
                LeanActionPayload.STREAM_CODEC,
                BreachNetwork::handleLeanAction
        );
        registrar.playToClient(
                LeanSyncPayload.TYPE,
                LeanSyncPayload.STREAM_CODEC,
                BreachNetwork::handleLeanSync
        );
        registrar.playToServer(
                WeaponModActionPayload.TYPE,
                WeaponModActionPayload.STREAM_CODEC,
                BreachNetwork::handleWeaponModAction
        );
        registrar.playToClient(
                WeaponModSyncPayload.TYPE,
                WeaponModSyncPayload.STREAM_CODEC,
                BreachNetwork::handleWeaponModSync
        );
        registrar.playToClient(
                TacticalInvSyncPayload.TYPE,
                TacticalInvSyncPayload.STREAM_CODEC,
                BreachNetwork::handleTacticalInvSync
        );
        registrar.playToServer(
                TacticalInvSelectPayload.TYPE,
                TacticalInvSelectPayload.STREAM_CODEC,
                BreachNetwork::handleTacticalInvSelect
        );
        registrar.playToClient(
                DeimosMenuPayload.TYPE,
                DeimosMenuPayload.STREAM_CODEC,
                BreachNetwork::handleDeimosMenu
        );
        registrar.playToServer(
                DeimosActionPayload.TYPE,
                DeimosActionPayload.STREAM_CODEC,
                BreachNetwork::handleDeimosAction
        );
        registrar.playToClient(
                DeimosSyncPayload.TYPE,
                DeimosSyncPayload.STREAM_CODEC,
                BreachNetwork::handleDeimosSync
        );
        registrar.playToClient(
                TacticalRadarPayload.TYPE,
                TacticalRadarPayload.STREAM_CODEC,
                BreachNetwork::handleTacticalRadar
        );
        registrar.playToClient(
                MotionScannerSyncPayload.TYPE,
                MotionScannerSyncPayload.STREAM_CODEC,
                BreachNetwork::handleMotionScannerSync
        );
        registrar.playToClient(
                BombSiteSyncPayload.TYPE,
                BombSiteSyncPayload.STREAM_CODEC,
                BreachNetwork::handleBombSiteSync
        );
        registrar.playToClient(
                GrandmasterSyncPayload.TYPE,
                GrandmasterSyncPayload.STREAM_CODEC,
                BreachNetwork::handleGrandmasterSync
        );
        registrar.playToClient(
                EchoVisorSyncPayload.TYPE,
                EchoVisorSyncPayload.STREAM_CODEC,
                BreachNetwork::handleEchoVisorSync
        );
        registrar.playToServer(
                EchoPingActionPayload.TYPE,
                EchoPingActionPayload.STREAM_CODEC,
                BreachNetwork::handleEchoPingAction
        );
        registrar.playToClient(
                RegicideSyncPayload.TYPE,
                RegicideSyncPayload.STREAM_CODEC,
                BreachNetwork::handleRegicideSync
        );
        registrar.playToClient(
                ArmorPackSyncPayload.TYPE,
                ArmorPackSyncPayload.STREAM_CODEC,
                BreachNetwork::handleArmorPackSync
        );
        registrar.playToClient(
                SiphonWhipSyncPayload.TYPE,
                SiphonWhipSyncPayload.STREAM_CODEC,
                BreachNetwork::handleSiphonWhipSync
        );
        registrar.playToClient(
                OverclockRelaySyncPayload.TYPE,
                OverclockRelaySyncPayload.STREAM_CODEC,
                BreachNetwork::handleOverclockRelaySync
        );
        registrar.playToClient(
                DeadeyeSyncPayload.TYPE,
                DeadeyeSyncPayload.STREAM_CODEC,
                BreachNetwork::handleDeadeyeSync
        );
        registrar.playToClient(
                BadCompositionSyncPayload.TYPE,
                BadCompositionSyncPayload.STREAM_CODEC,
                BreachNetwork::handleBadCompositionSync
        );
        registrar.playToClient(
                WendigoSyncPayload.TYPE,
                WendigoSyncPayload.STREAM_CODEC,
                BreachNetwork::handleWendigoSync
        );
        registrar.playToClient(
                BadDoctorSyncPayload.TYPE,
                BadDoctorSyncPayload.STREAM_CODEC,
                BreachNetwork::handleBadDoctorSync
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

    private static void handleFootprintScanAction(FootprintScanActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                FootprintManager.handleScanAction(serverPlayer, payload);
            }
        });
    }

    private static void handleFootprintMarker(FootprintMarkerPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> FootprintClientState.addMarker(payload));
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

    private static void handleKillfeed(KillfeedPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> KillfeedHudOverlay.handlePayload(payload));
    }

    private static void handleCareerStats(CareerStatsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> CareerStatsClientState.update(payload));
    }

    private static void handleSanitySync(SanitySyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> SanityClientState.update(payload));
    }

    private static void handlePsychologistTablet(PsychologistTabletPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> PsychologistClientState.queueOpenTablet(payload));
    }

    private static void handlePsychologistAction(PsychologistActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                PsychologistManager.handleAction(serverPlayer, payload);
            }
        });
    }

    private static void handlePsychologistTrip(PsychologistTripPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> PsychologistClientState.queueTrip(payload));
    }

    private static void handleBreachSniperAction(BreachSniperActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                BreachSniperManager.handleAction(serverPlayer, payload);
            }
        });
    }

    private static void handleBreachSniperState(BreachSniperStatePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> BreachSniperClientController.handleStatePayload(payload));
    }

    private static void handleSpectatorHudSync(SpectatorHudSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> SpectatorHudClientState.update(payload));
    }

    private static void handleLeanAction(LeanActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                LeanManager.handleLeanAction(serverPlayer, payload);
            }
        });
    }

    private static void handleLeanSync(LeanSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> LeanClientState.applySync(payload));
    }

    private static void handleWeaponModAction(WeaponModActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                WeaponModManager.handleAction(serverPlayer, payload);
            }
        });
    }

    private static void handleWeaponModSync(WeaponModSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> WeaponModClientState.update(payload));
    }

    private static void handleTacticalInvSync(TacticalInvSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> TacticalInvClientState.update(payload));
    }

    private static void handleTacticalInvSelect(TacticalInvSelectPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                TacticalInventoryManager.handleSelectVirtualSlot(serverPlayer, payload.virtualIndex());
            }
        });
    }

    private static void handleDeimosMenu(DeimosMenuPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> DeimosClientState.queueOpenMenu(payload));
    }

    private static void handleDeimosAction(DeimosActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                DeimosManager.handleAction(serverPlayer, payload);
            }
        });
    }

    private static void handleDeimosSync(DeimosSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> DeimosClientState.updateSync(payload));
    }

    private static void handleTacticalRadar(TacticalRadarPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> TacticalRadarClientState.update(payload));
    }

    private static void handleMotionScannerSync(MotionScannerSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> MotionScannerClientState.update(payload));
    }

    private static void handleBombSiteSync(BombSiteSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> BombSiteClientState.update(payload));
    }

    private static void handleGrandmasterSync(GrandmasterSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> GrandmasterClientState.update(payload));
    }

    private static void handleEchoVisorSync(EchoVisorSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> EchoVisorClientState.update(payload));
    }

    private static void handleEchoPingAction(EchoPingActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                EchoVisorManager.handleEchoPingRequest(serverPlayer, payload.trigger());
            }
        });
    }

    private static void handleRegicideSync(RegicideSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> RegicideClientState.update(payload));
    }

    private static void handleArmorPackSync(ArmorPackSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ArmorPackClientState.update(payload));
    }

    private static void handleSiphonWhipSync(SiphonWhipSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> SiphonWhipClientState.update(payload));
    }

    private static void handleOverclockRelaySync(OverclockRelaySyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> OverclockRelayClientState.update(payload));
    }

    private static void handleDeadeyeSync(DeadeyeSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> DeadeyeClientState.update(payload));
    }

    private static void handleBadCompositionSync(BadCompositionSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> BadCompositionClientState.update(payload));
    }

    private static void handleWendigoSync(WendigoSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> WendigoClientState.update(payload));
    }

    private static void handleBadDoctorSync(BadDoctorSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> BadDoctorClientState.update(payload));
    }
}
