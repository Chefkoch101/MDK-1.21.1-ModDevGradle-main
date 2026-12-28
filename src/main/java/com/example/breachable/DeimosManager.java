package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server authority for Deimos (ATK Operator — DeathMARK Tracker):
 * - Opens DeathMARK selection menu listing living enemies (requiring roster identification during matches by default)
 * - Launches a flying 3D DeathMARK probe onto the target with a 3s lock-on warning
 * - Live continuous 3D tracking for Deimos ONLY (not shared with teammates)
 * - Periodic pulsing counter-ping of Deimos's position for the hunted Defender (true R6 1v1 duel!)
 * - Mute Jammer freezes/jams the signal while the target stands in jammer range
 * - Optional R6 Secondary-Only mode: switches Deimos to Slot 1 (Secondary) and cancels hunt if he pulls Primary
 */
public final class DeimosManager {
    private static final class ActiveHunt {
        final UUID hunterUuid;
        final UUID targetUuid;
        final String targetName;
        final String targetKit;
        final String hunterName;
        final long deployDoneTick;
        final long endsAtTick;
        final int totalActiveTicks;
        @Nullable UUID droneEntityUuid;
        boolean lockedAnnounced = false;
        boolean enforcedSecondaryOnce = false;
        long nextVictimPingTick = 0L;
        double victimPingX;
        double victimPingY;
        double victimPingZ;
        boolean hasVictimPing = false;

        ActiveHunt(
                UUID hunterUuid, UUID targetUuid,
                String targetName, String targetKit, String hunterName,
                long deployDoneTick, long endsAtTick, int totalActiveTicks
        ) {
            this.hunterUuid = hunterUuid;
            this.targetUuid = targetUuid;
            this.targetName = targetName;
            this.targetKit = targetKit;
            this.hunterName = hunterName;
            this.deployDoneTick = deployDoneTick;
            this.endsAtTick = endsAtTick;
            this.totalActiveTicks = totalActiveTicks;
        }
    }

    private static final Map<UUID, ActiveHunt> ACTIVE_HUNTS = new HashMap<>(); // hunterUuid -> hunt
    private static final Map<UUID, Long> COOLDOWN_UNTIL = new HashMap<>();

    private DeimosManager() {}

    public static boolean isHunterActive(UUID hunterUuid) {
        return ACTIVE_HUNTS.containsKey(hunterUuid);
    }

    public static boolean isHuntMatching(UUID hunterUuid, UUID targetUuid) {
        ActiveHunt h = ACTIVE_HUNTS.get(hunterUuid);
        return h != null && h.targetUuid.equals(targetUuid);
    }

    @Nullable
    public static LivingEntity resolveLivingTarget(ServerLevel level, UUID targetUuid) {
        ServerPlayer sp = level.getServer().getPlayerList().getPlayer(targetUuid);
        if (sp != null) return sp;
        Entity e = level.getEntity(targetUuid);
        return (e instanceof LivingEntity le) ? le : null;
    }

    public static void clearAll(@Nullable ServerLevel level) {
        if (level != null) {
            List<Entity> toDiscard = new ArrayList<>();
            for (Entity e : level.getAllEntities()) {
                if (e instanceof DeathmarkDroneEntity) toDiscard.add(e);
            }
            for (Entity e : toDiscard) e.discard();

            MinecraftServer srv = level.getServer();
            if (srv != null) {
                DeimosSyncPayload off = DeimosSyncPayload.inactive();
                for (ServerPlayer sp : srv.getPlayerList().getPlayers()) {
                    PacketDistributor.sendToPlayer(sp, off);
                }
            }
        }
        ACTIVE_HUNTS.clear();
        COOLDOWN_UNTIL.clear();
    }

    public static void openMenu(ServerLevel level, ServerPlayer hunter) {
        if (!Wave8Config.DEIMOS_ENABLED.get()) {
            hunter.displayClientMessage(Component.translatable("msg.breachable.deimos_disabled"), true);
            return;
        }
        if (Wave8Config.DEIMOS_BLOCKED_BY_MUTE.get() && MuteManager.isBlockJammed(level, hunter.blockPosition())) {
            hunter.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
            hunter.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.7f, 0.55f);
            return;
        }

        long now = level.getServer().getTickCount();
        long until = COOLDOWN_UNTIL.getOrDefault(hunter.getUUID(), 0L);
        int remTicks = (int) Math.max(0L, until - now);
        int charges = countTrackerCharges(hunter);
        boolean requireId = Wave8Config.DEIMOS_REQUIRE_IDENTIFIED.get() && MatchManager.isMatchRunning();

        List<DeimosMenuPayload.TargetEntry> entries = collectTargetEntries(level, hunter, requireId);
        hunter.playNotifySound(SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.PLAYERS, 0.45f, 1.55f);
        PacketDistributor.sendToPlayer(hunter, new DeimosMenuPayload(remTicks, charges, requireId, entries));
    }

    public static void handleAction(ServerPlayer hunter, DeimosActionPayload payload) {
        if (!(hunter.level() instanceof ServerLevel level)) return;
        if (!Wave8Config.DEIMOS_ENABLED.get()) return;

        if (payload.cancel()) {
            cancelHuntByHunter(hunter);
            return;
        }

        if (!hunter.isAlive() || hunter.isSpectator()) return;
        if (ACTIVE_HUNTS.containsKey(hunter.getUUID())) {
            hunter.displayClientMessage(Component.translatable("msg.breachable.deimos_already_active"), true);
            return;
        }

        if (Wave8Config.DEIMOS_BLOCKED_BY_MUTE.get() && MuteManager.isBlockJammed(level, hunter.blockPosition())) {
            hunter.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
            return;
        }

        long now = level.getServer().getTickCount();
        long until = COOLDOWN_UNTIL.getOrDefault(hunter.getUUID(), 0L);
        if (now < until) {
            int sec = (int) Math.ceil((until - now) / 20.0);
            hunter.displayClientMessage(Component.translatable("msg.breachable.deimos_cooldown", sec), true);
            return;
        }

        if (!hunter.getAbilities().instabuild && countTrackerCharges(hunter) <= 0) {
            hunter.displayClientMessage(Component.translatable("msg.breachable.deimos_no_charges"), true);
            return;
        }

        LivingEntity target = resolveLivingTarget(level, payload.targetUuid());
        if (target == null || !target.isAlive() || target.isSpectator() || target.getUUID().equals(hunter.getUUID())) {
            hunter.displayClientMessage(Component.translatable("msg.breachable.deimos_target_invalid"), true);
            return;
        }

        boolean requireId = Wave8Config.DEIMOS_REQUIRE_IDENTIFIED.get() && MatchManager.isMatchRunning();
        if (requireId && !MatchManager.isTargetRevealedToPlayer(hunter.getUUID(), target.getUUID())) {
            hunter.displayClientMessage(Component.translatable("msg.breachable.deimos_must_identify"), true);
            hunter.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.7f, 0.55f);
            return;
        }

        // Consume 1 tracker charge
        if (!hunter.getAbilities().instabuild) {
            consumeOneTrackerCharge(hunter);
        }

        int deployTicks = Math.max(10, Wave8Config.DEIMOS_DEPLOY_DELAY_TICKS.get());
        int durTicks = Math.max(40, Wave8Config.DEIMOS_DURATION_SECONDS.get() * 20);
        long deployDone = now + deployTicks;
        long endsAt = deployDone + durTicks;

        String targetName = MatchManager.getCombatantName(level, target.getUUID());
        if ("Enemy".equals(targetName)) targetName = target.getName().getString();
        String targetKit = MatchManager.getActiveRoundKit(target.getUUID());
        if (targetKit == null || targetKit.isEmpty()) targetKit = targetName;

        ActiveHunt hunt = new ActiveHunt(
                hunter.getUUID(),
                target.getUUID(),
                targetName,
                targetKit,
                hunter.getGameProfile().getName(),
                deployDone,
                endsAt,
                durTicks
        );
        hunt.nextVictimPingTick = deployDone;

        // Spawn flying 3D DeathMARK micro-drone above the target
        DeathmarkDroneEntity drone = Breachable.DEATHMARK_DRONE_ENTITY.get().create(level);
        if (drone != null) {
            drone.setPos(target.getX(), target.getY() + target.getBbHeight() + 1.0, target.getZ());
            drone.initHunt(hunter.getUUID(), target.getUUID());
            level.addFreshEntity(drone);
            hunt.droneEntityUuid = drone.getUUID();
        }

        ACTIVE_HUNTS.put(hunter.getUUID(), hunt);

        // Switch Deimos to Secondary weapon (slot 1) if Secondary-Only mode is enabled and he has one
        if (Wave8Config.DEIMOS_SECONDARY_ONLY.get() && !hunter.getInventory().items.get(1).isEmpty()) {
            hunter.getInventory().selected = 1;
            hunter.inventoryMenu.broadcastFullState();
            hunt.enforcedSecondaryOnce = true;
        }

        hunter.playNotifySound(SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.75f, 1.5f);
        hunter.displayClientMessage(Component.translatable("msg.breachable.deimos_deploying", targetKit, targetName), true);

        if (target instanceof ServerPlayer spTarget) {
            spTarget.playNotifySound(SoundEvents.ELDER_GUARDIAN_CURSE, SoundSource.PLAYERS, 0.45f, 1.6f);
            spTarget.displayClientMessage(Component.translatable("msg.breachable.deimos_hunted_incoming"), true);
        }
    }

    public static void cancelHuntByHunter(ServerPlayer hunter) {
        ActiveHunt removed = ACTIVE_HUNTS.remove(hunter.getUUID());
        if (removed == null) return;
        endHuntCleanup(hunter.serverLevel(), removed, true);
        hunter.displayClientMessage(Component.translatable("msg.breachable.deimos_cancelled"), true);
        hunter.playNotifySound(SoundEvents.TRIPWIRE_CLICK_OFF, SoundSource.PLAYERS, 0.55f, 0.9f);
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (ACTIVE_HUNTS.isEmpty()) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();
        boolean secondaryOnly = Wave8Config.DEIMOS_SECONDARY_ONLY.get();
        boolean muteBlocks = Wave8Config.DEIMOS_BLOCKED_BY_MUTE.get();
        int pingInterval = Math.max(10, Wave8Config.DEIMOS_VICTIM_PING_INTERVAL_TICKS.get());

        Iterator<Map.Entry<UUID, ActiveHunt>> it = ACTIVE_HUNTS.entrySet().iterator();
        while (it.hasNext()) {
            ActiveHunt hunt = it.next().getValue();
            ServerPlayer hunter = server.getPlayerList().getPlayer(hunt.hunterUuid);
            if (hunter == null || !hunter.isAlive() || hunter.isSpectator()) {
                it.remove();
                if (hunter != null) endHuntCleanup(hunter.serverLevel(), hunt, false);
                continue;
            }
            ServerLevel level = hunter.serverLevel();
            LivingEntity target = resolveLivingTarget(level, hunt.targetUuid);
            if (target == null || !target.isAlive() || target.isSpectator() || now >= hunt.endsAtTick) {
                it.remove();
                endHuntCleanup(level, hunt, false);
                continue;
            }

            // R6 Secondary-Only rule: if Deimos switches back to Primary (slot 0) after hunt started, cancel hunt!
            if (secondaryOnly && hunt.enforcedSecondaryOnce && hunter.getInventory().selected == 0
                    && !hunter.getInventory().items.get(0).isEmpty() && now > hunt.deployDoneTick - 35) {
                it.remove();
                endHuntCleanup(level, hunt, true);
                hunter.displayClientMessage(Component.translatable("msg.breachable.deimos_cancelled_primary"), true);
                hunter.playNotifySound(SoundEvents.TRIPWIRE_CLICK_OFF, SoundSource.PLAYERS, 0.55f, 0.85f);
                continue;
            }

            boolean deploying = now < hunt.deployDoneTick;
            boolean jammed = muteBlocks && (MuteManager.isBlockJammed(level, target.blockPosition())
                    || MuteManager.isBlockJammed(level, hunter.blockPosition()));

            // Update 3D flying DeathMARK drone status
            if (hunt.droneEntityUuid != null) {
                Entity de = level.getEntity(hunt.droneEntityUuid);
                if (de instanceof DeathmarkDroneEntity dmDrone) {
                    dmDrone.setStatus(!deploying, jammed);
                }
            }

            // Lock-on completion sound & alert
            if (!deploying && !hunt.lockedAnnounced) {
                hunt.lockedAnnounced = true;
                hunter.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.85f, 1.8f);
                if (target instanceof ServerPlayer spTarget) {
                    spTarget.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.9f, 0.55f);
                    spTarget.displayClientMessage(Component.translatable("msg.breachable.deimos_hunted_active"), true);
                }
            }

            // Periodic counter-ping of Deimos's position for the hunted Defender
            if (!deploying && !jammed && now >= hunt.nextVictimPingTick) {
                hunt.nextVictimPingTick = now + pingInterval;
                Vec3 hPos = hunter.position().add(0.0, hunter.getBbHeight() * 0.65, 0.0);
                hunt.victimPingX = hPos.x;
                hunt.victimPingY = hPos.y;
                hunt.victimPingZ = hPos.z;
                hunt.hasVictimPing = true;
                if (target instanceof ServerPlayer spTarget) {
                    spTarget.playNotifySound(SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.45f, 1.35f);
                }
            }

            // Sync every 2 ticks for butter-smooth live 3D tracking
            if (now % 2 == 0) {
                int remTicks = (int) Math.max(0L, deploying ? (hunt.deployDoneTick - now) : (hunt.endsAtTick - now));
                int totTicks = deploying ? Math.max(1, Wave8Config.DEIMOS_DEPLOY_DELAY_TICKS.get()) : hunt.totalActiveTicks;
                Vec3 tPos = target.position().add(0.0, target.getBbHeight() * 0.65, 0.0);

                // Send LIVE marker to Deimos ONLY
                PacketDistributor.sendToPlayer(hunter, new DeimosSyncPayload(
                        true, true, deploying, jammed,
                        !deploying && !jammed,
                        tPos.x, tPos.y, tPos.z,
                        hunt.targetName, hunt.targetKit,
                        remTicks, totTicks
                ));

                // Send counter-ping marker of Deimos to the hunted Defender
                if (target instanceof ServerPlayer spTarget) {
                    PacketDistributor.sendToPlayer(spTarget, new DeimosSyncPayload(
                            true, false, deploying, jammed,
                            !deploying && !jammed && hunt.hasVictimPing,
                            hunt.victimPingX, hunt.victimPingY, hunt.victimPingZ,
                            hunt.hunterName, "DEIMOS",
                            remTicks, totTicks
                    ));
                }
            }
        }
    }

    private static void endHuntCleanup(ServerLevel level, ActiveHunt hunt, boolean cancelled) {
        long now = level.getServer().getTickCount();
        int cdTicks = Math.max(20, Wave8Config.DEIMOS_COOLDOWN_SECONDS.get() * 20);
        COOLDOWN_UNTIL.put(hunt.hunterUuid, now + (cancelled ? cdTicks / 2 : cdTicks));

        if (hunt.droneEntityUuid != null) {
            Entity de = level.getEntity(hunt.droneEntityUuid);
            if (de != null) de.discard();
        }
        DeimosSyncPayload off = DeimosSyncPayload.inactive();
        ServerPlayer hunter = level.getServer().getPlayerList().getPlayer(hunt.hunterUuid);
        if (hunter != null) PacketDistributor.sendToPlayer(hunter, off);
        ServerPlayer victim = level.getServer().getPlayerList().getPlayer(hunt.targetUuid);
        if (victim != null) PacketDistributor.sendToPlayer(victim, off);
    }

    public static void onLivingDeath(LivingDeathEvent event) {
        UUID deadId = event.getEntity().getUUID();
        if (event.getEntity().level() instanceof ServerLevel sl) {
            ActiveHunt asHunter = ACTIVE_HUNTS.remove(deadId);
            if (asHunter != null) endHuntCleanup(sl, asHunter, false);

            Iterator<Map.Entry<UUID, ActiveHunt>> it = ACTIVE_HUNTS.entrySet().iterator();
            while (it.hasNext()) {
                ActiveHunt h = it.next().getValue();
                if (h.targetUuid.equals(deadId)) {
                    it.remove();
                    endHuntCleanup(sl, h, false);
                }
            }
        }
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        COOLDOWN_UNTIL.remove(id);
        if (event.getEntity() instanceof ServerPlayer sp) {
            ActiveHunt h = ACTIVE_HUNTS.remove(id);
            if (h != null) endHuntCleanup(sp.serverLevel(), h, false);
        }
    }

    private static int countTrackerCharges(ServerPlayer player) {
        int total = 0;
        for (ItemStack st : player.getInventory().items) {
            if (st.getItem() instanceof DeathmarkTrackerItem) total += st.getCount();
        }
        for (ItemStack st : player.getInventory().offhand) {
            if (st.getItem() instanceof DeathmarkTrackerItem) total += st.getCount();
        }
        return total;
    }

    private static void consumeOneTrackerCharge(ServerPlayer player) {
        ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof DeathmarkTrackerItem && !main.isEmpty()) {
            main.shrink(1);
            return;
        }
        for (ItemStack st : player.getInventory().items) {
            if (st.getItem() instanceof DeathmarkTrackerItem && !st.isEmpty()) {
                st.shrink(1);
                return;
            }
        }
    }

    private static List<DeimosMenuPayload.TargetEntry> collectTargetEntries(
            ServerLevel level,
            ServerPlayer hunter,
            boolean requireIdentified
    ) {
        List<DeimosMenuPayload.TargetEntry> out = new ArrayList<>();
        boolean inMatch = MatchManager.isMatchRunning();
        String hunterSide = MatchManager.getPlayerTeam(hunter.getUUID());
        Team hunterScoreTeam = hunter.getTeam();

        // Living enemy players
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (sp.getUUID().equals(hunter.getUUID())) continue;
            if (!sp.isAlive() || sp.isSpectator()) continue;

            if (inMatch && (hunterSide.equals("ATK") || hunterSide.equals("DEF"))) {
                String otherSide = MatchManager.getPlayerTeam(sp.getUUID());
                if (!otherSide.equals("ATK") && !otherSide.equals("DEF")) continue;
                if (otherSide.equals(hunterSide)) continue;
                if (!MatchManager.isPlayerAliveInRound(sp.getUUID())) continue;
            } else if (hunterScoreTeam != null && hunterScoreTeam.equals(sp.getTeam())) {
                continue;
            }

            boolean identified = !requireIdentified || MatchManager.isTargetRevealedToPlayer(hunter.getUUID(), sp.getUUID());
            String kit = MatchManager.getActiveRoundKit(sp.getUUID());
            if (kit == null || kit.isEmpty()) kit = sp.getGameProfile().getName();
            out.add(new DeimosMenuPayload.TargetEntry(
                    sp.getUUID(),
                    identified ? sp.getGameProfile().getName() : "???",
                    identified ? kit : "???",
                    identified
            ));
        }

        // Living enemy match bots
        if (inMatch && (hunterSide.equals("ATK") || hunterSide.equals("DEF"))) {
            for (Entity e : level.getAllEntities()) {
                if (!(e instanceof SquadMinionEntity bot) || !bot.isMatchBot() || !bot.isAlive()) continue;
                String botSide = MatchManager.getCombatantTeam(bot.getUUID());
                if (!botSide.equals("ATK") && !botSide.equals("DEF")) continue;
                if (botSide.equals(hunterSide)) continue;

                boolean identified = !requireIdentified || MatchManager.isTargetRevealedToPlayer(hunter.getUUID(), bot.getUUID());
                String kit = MatchManager.getActiveRoundKit(bot.getUUID());
                if (kit == null || kit.isEmpty()) kit = "Bot";
                String bName = MatchManager.getCombatantName(level, bot.getUUID());
                out.add(new DeimosMenuPayload.TargetEntry(
                        bot.getUUID(),
                        identified ? bName : "???",
                        identified ? kit : "???",
                        identified
                ));
            }
        }

        return out;
    }
}
