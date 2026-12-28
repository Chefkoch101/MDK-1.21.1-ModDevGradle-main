package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.server.ServerScoreboard;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Manages Team Leader squads, kit assignments, banner tactical orders, and match cleanup.
 */
public final class SquadManager {
    private static final DustParticleOptions ORDER_HOLD_PARTICLE =
            new DustParticleOptions(new Vector3f(0.20f, 0.85f, 1.0f), 1.25f);
    private static final DustParticleOptions ORDER_ASSAULT_PARTICLE =
            new DustParticleOptions(new Vector3f(1.0f, 0.55f, 0.12f), 1.35f);

    public static final class SquadConfig {
        public int count;
        public final List<String> slotKits = new ArrayList<>();

        public SquadConfig(int defaultCount) {
            this.count = defaultCount;
        }
    }

    private static final Map<UUID, SquadConfig> PLAYER_CONFIGS = new HashMap<>();
    private static final Map<UUID, Long> LAST_SPAWN_TICK = new HashMap<>();

    private SquadManager() {}

    public static SquadConfig getOrCreateConfig(UUID playerId) {
        int defaultCount = BreachConfig.SQUAD_DEFAULT_COUNT.get();
        int maxCount = BreachConfig.SQUAD_MAX_COUNT.get();
        SquadConfig cfg = PLAYER_CONFIGS.computeIfAbsent(playerId, k -> new SquadConfig(defaultCount));
        cfg.count = Mth.clamp(cfg.count, 1, maxCount);
        while (cfg.slotKits.size() < maxCount) cfg.slotKits.add("");
        return cfg;
    }

    public static List<SquadMinionEntity> getActiveSquad(ServerLevel level, UUID leaderId) {
        List<SquadMinionEntity> out = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof SquadMinionEntity bot && bot.isAlive() && leaderId.equals(bot.getLeaderUuid())) {
                out.add(bot);
            }
        }
        return out;
    }

    public static void openConfigScreen(ServerLevel level, ServerPlayer player) {
        ArenaData data = ArenaData.get(level);
        SquadConfig cfg = getOrCreateConfig(player.getUUID());
        int maxCount = BreachConfig.SQUAD_MAX_COUNT.get();

        List<String> kitNames = new ArrayList<>();
        List<String> kitTeams = new ArrayList<>();
        String mySide = MatchManager.getPlayerTeam(player.getUUID());
        for (ArenaData.KitDefinition kit : data.getKits().values()) {
            if (MatchManager.isMatchRunning() && (mySide.equals("ATK") || mySide.equals("DEF")) && !kit.allowedFor(mySide)) {
                continue;
            }
            kitNames.add(kit.name);
            kitTeams.add(kit.team);
        }

        List<SquadMinionEntity> alive = getActiveSquad(level, player.getUUID());
        String curOrder = alive.isEmpty() ? "STANDBY" : alive.get(0).getOrderMode();

        PacketDistributor.sendToPlayer(player, new SquadConfigPayload(
                maxCount,
                cfg.count,
                curOrder,
                alive.size(),
                new ArrayList<>(cfg.slotKits.subList(0, Math.min(maxCount, cfg.slotKits.size()))),
                kitNames,
                kitTeams
        ));
    }

    public static void handleConfigAction(ServerPlayer player, SquadConfigActionPayload payload) {
        ServerLevel level = player.serverLevel();
        SquadConfig cfg = getOrCreateConfig(player.getUUID());
        int maxCount = BreachConfig.SQUAD_MAX_COUNT.get();

        cfg.count = Mth.clamp(payload.squadCount(), 1, maxCount);
        cfg.slotKits.clear();
        for (int i = 0; i < maxCount; i++) {
            cfg.slotKits.add(i < payload.slotKits().size() ? payload.slotKits().get(i).trim() : "");
        }

        switch (payload.action()) {
            case "SAVE" -> {
                player.displayClientMessage(Component.translatable("msg.breachable.squad_saved", cfg.count), true);
                player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.7f, 1.3f);
            }
            case "DEPLOY" -> spawnSquad(level, player);
            case "REGROUP" -> {
                List<SquadMinionEntity> alive = getActiveSquad(level, player.getUUID());
                if (alive.isEmpty()) {
                    spawnSquad(level, player);
                } else {
                    for (SquadMinionEntity bot : alive) {
                        bot.setOrder("FOLLOW", player.position());
                    }
                    player.displayClientMessage(Component.translatable("msg.breachable.squad_order_follow", alive.size()), true);
                    player.playNotifySound(SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 0.8f, 1.35f);
                }
            }
            case "DISMISS" -> {
                int removed = clearForLeader(level, player.getUUID());
                player.displayClientMessage(Component.translatable("msg.breachable.squad_dismissed", removed), true);
                player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.7f, 0.8f);
            }
            default -> {}
        }
    }

    public static void onBannerUse(ServerLevel level, ServerPlayer player) {
        List<SquadMinionEntity> alive = getActiveSquad(level, player.getUUID());
        if (alive.isEmpty()) {
            spawnSquad(level, player);
            return;
        }

        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Vec3 end = eye.add(look.scale(32.0));
        BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));

        String currentOrder = alive.get(0).getOrderMode();
        if (hit.getType() == HitResult.Type.BLOCK && hit.getLocation().distanceTo(eye) >= 3.0) {
            Vec3 targetPos = hit.getLocation().add(Vec3.atLowerCornerOf(hit.getDirection().getNormal()).scale(0.65));
            String nextOrder = "HOLD".equals(currentOrder) ? "ASSAULT" : "HOLD";
            for (SquadMinionEntity bot : alive) {
                bot.setOrder(nextOrder, targetPos);
            }

            DustParticleOptions p = "ASSAULT".equals(nextOrder) ? ORDER_ASSAULT_PARTICLE : ORDER_HOLD_PARTICLE;
            for (int i = 0; i < 16; i++) {
                double ang = (i * Math.PI * 2.0) / 16.0;
                level.sendParticles(p, targetPos.x + Math.cos(ang) * 0.9, targetPos.y + 0.25, targetPos.z + Math.sin(ang) * 0.9, 1, 0, 0.06, 0, 0);
            }
            player.playNotifySound(
                    SoundEvents.NOTE_BLOCK_PLING.value(),
                    SoundSource.PLAYERS,
                    0.85f,
                    "ASSAULT".equals(nextOrder) ? 1.55f : 1.15f
            );
            String msgKey = "ASSAULT".equals(nextOrder)
                    ? "msg.breachable.squad_order_assault"
                    : "msg.breachable.squad_order_hold";
            player.displayClientMessage(Component.translatable(msgKey, alive.size()), true);
        } else {
            String nextOrder = "FOLLOW".equals(currentOrder) ? "ASSAULT" : "FOLLOW";
            Vec3 orderPos = "ASSAULT".equals(nextOrder)
                    ? player.position().add(look.x * 16.0, 0.0, look.z * 16.0)
                    : player.position();
            for (SquadMinionEntity bot : alive) {
                bot.setOrder(nextOrder, orderPos);
            }
            player.playNotifySound(
                    SoundEvents.NOTE_BLOCK_CHIME.value(),
                    SoundSource.PLAYERS,
                    0.85f,
                    "ASSAULT".equals(nextOrder) ? 1.45f : 1.05f
            );
            String msgKey = "ASSAULT".equals(nextOrder)
                    ? "msg.breachable.squad_order_assault"
                    : "msg.breachable.squad_order_follow";
            player.displayClientMessage(Component.translatable(msgKey, alive.size()), true);
        }
    }

    public static void spawnSquad(ServerLevel level, ServerPlayer leader) {
        long now = level.getServer().getTickCount();
        long cooldown = BreachConfig.SQUAD_DEPLOY_COOLDOWN_TICKS.get();
        Long last = LAST_SPAWN_TICK.get(leader.getUUID());
        if (last != null && (now - last) < cooldown && !leader.getAbilities().instabuild) {
            long remSec = Math.max(1L, (cooldown - (now - last)) / 20L);
            leader.displayClientMessage(Component.translatable("msg.breachable.squad_cooldown", remSec), true);
            leader.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.6f, 0.6f);
            return;
        }

        clearForLeader(level, leader.getUUID());

        SquadConfig cfg = getOrCreateConfig(leader.getUUID());
        ArenaData data = ArenaData.get(level);
        String leaderSide = MatchManager.getPlayerTeam(leader.getUUID());
        String scoreboardTeam = leader.getTeam() != null ? leader.getTeam().getName() : "";

        int spawned = 0;
        double baseYawRad = leader.getYRot() * Mth.DEG_TO_RAD;
        double fwdX = -Math.sin(baseYawRad);
        double fwdZ = Math.cos(baseYawRad);
        double rightX = -fwdZ;
        double rightZ = fwdX;

        for (int i = 0; i < cfg.count; i++) {
            SquadMinionEntity bot = Breachable.SQUAD_MINION_ENTITY.get().create(level);
            if (bot == null) continue;

            double sideOff = (i == 0 ? -1.4 : (i == 1 ? 1.4 : (i % 2 == 0 ? -2.2 : 2.2)));
            double backOff = (i < 2 ? -1.3 : -2.5);
            Vec3 candidate = findSafeSpawnSpot(
                    level,
                    leader.getX() + rightX * sideOff + fwdX * backOff,
                    leader.getY(),
                    leader.getZ() + rightZ * sideOff + fwdZ * backOff,
                    leader.position()
            );

            bot.moveTo(candidate.x, candidate.y, candidate.z, leader.getYRot(), 0.0f);
            bot.configureForLeader(leader, i, leaderSide, scoreboardTeam);

            String requestedKit = i < cfg.slotKits.size() ? cfg.slotKits.get(i) : "";
            ArenaData.KitDefinition resolvedKit = resolveKitForMinion(data, requestedKit, leaderSide, i);
            if (resolvedKit != null) {
                bot.applyKitDefinition(resolvedKit, level);
            } else {
                bot.applyFallbackLoadout();
            }

            if (!scoreboardTeam.isEmpty()) {
                ServerScoreboard sb = level.getServer().getScoreboard();
                PlayerTeam pt = sb.getPlayerTeam(scoreboardTeam);
                if (pt != null) {
                    sb.addPlayerToTeam(bot.getScoreboardName(), pt);
                }
            }

            level.addFreshEntity(bot);
            spawned++;
        }

        LAST_SPAWN_TICK.put(leader.getUUID(), now);
        level.playSound(null, leader.blockPosition(), SoundEvents.RAID_HORN.value(), SoundSource.PLAYERS, 0.55f, 1.35f);
        leader.displayClientMessage(Component.translatable("msg.breachable.squad_deployed", spawned), true);
    }

    @Nullable
    private static ArenaData.KitDefinition resolveKitForMinion(
            ArenaData data,
            String requestedKit,
            String leaderSide,
            int slotIdx
    ) {
        if (requestedKit != null && !requestedKit.isEmpty()) {
            ArenaData.KitDefinition exact = data.getKits().get(requestedKit);
            if (exact != null) {
                if (!MatchManager.isMatchRunning()
                        || (!leaderSide.equals("ATK") && !leaderSide.equals("DEF"))
                        || exact.allowedFor(leaderSide)) {
                    return exact;
                }
            }
        }

        List<ArenaData.KitDefinition> candidates = new ArrayList<>();
        for (ArenaData.KitDefinition k : data.getKits().values()) {
            if (!leaderSide.equals("ATK") && !leaderSide.equals("DEF")) {
                candidates.add(k);
            } else if (k.allowedFor(leaderSide)) {
                candidates.add(k);
            }
        }
        if (candidates.isEmpty()) return null;
        return candidates.get(slotIdx % candidates.size());
    }

    private static Vec3 findSafeSpawnSpot(ServerLevel level, double x, double y, double z, Vec3 fallback) {
        for (int dy : new int[]{0, 1, -1, 2}) {
            BlockPos feet = BlockPos.containing(x, y + dy, z);
            BlockPos head = feet.above();
            BlockPos below = feet.below();
            if (level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                    && level.getBlockState(head).getCollisionShape(level, head).isEmpty()
                    && !level.getBlockState(below).getCollisionShape(level, below).isEmpty()) {
                return new Vec3(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
            }
        }
        return fallback;
    }

    public static int clearForLeader(ServerLevel level, UUID leaderId) {
        List<SquadMinionEntity> toRemove = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof SquadMinionEntity bot && leaderId.equals(bot.getLeaderUuid())) {
                toRemove.add(bot);
            }
        }
        for (SquadMinionEntity bot : toRemove) {
            bot.discard();
        }
        return toRemove.size();
    }

    public static void clearAll(ServerLevel level) {
        List<SquadMinionEntity> toRemove = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof SquadMinionEntity bot) {
                toRemove.add(bot);
            }
        }
        for (SquadMinionEntity bot : toRemove) {
            bot.discard();
        }
        LAST_SPAWN_TICK.clear();
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        clearForLeader(player.serverLevel(), player.getUUID());
    }
}
