package com.example.breachable;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.scores.Team;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server logic for the Signal Hacker (Dokkaebi-style).
 * Forces enemy devices to ring audibly through walls until silenced (crouch + hold still)
 * or blocked by a Mute jammer; ignoring the call triggers a small battery overload blast.
 */
public final class SignalHackerManager {
    private static final class ActiveCall {
        @Nullable final UUID hackerUuid;
        int ticksRemaining;
        int silenceTicks = 0;
        double lastX;
        double lastZ;

        ActiveCall(@Nullable UUID hackerUuid, int ticksRemaining, double x, double z) {
            this.hackerUuid = hackerUuid;
            this.ticksRemaining = ticksRemaining;
            this.lastX = x;
            this.lastZ = z;
        }
    }

    private static final Map<UUID, ActiveCall> ACTIVE_CALLS = new HashMap<>();
    private static final Map<UUID, ActiveCall> ACTIVE_BOT_CALLS = new HashMap<>();

    private SignalHackerManager() {}

    public static void clearAll() {
        ACTIVE_CALLS.clear();
        ACTIVE_BOT_CALLS.clear();
    }

    public static boolean isRinging(UUID playerUuid) {
        return ACTIVE_CALLS.containsKey(playerUuid);
    }

    public static boolean triggerHack(ServerLevel level, ServerPlayer hacker) {
        int ringTicks = Math.max(40, BreachConfig.SIGNAL_HACKER_RING_TICKS.get());
        boolean blockedByMute = BreachConfig.SIGNAL_HACKER_BLOCKED_BY_MUTE.get();
        Team hackerTeam = hacker.getTeam();

        int called = 0;
        int muted = 0;

        for (ServerPlayer target : level.players()) {
            if (target == hacker || !target.isAlive() || target.isSpectator()) continue;
            if (hackerTeam != null && hackerTeam.equals(target.getTeam())) continue;

            if (blockedByMute && MuteManager.isBlockJammed(level, target.blockPosition())) {
                muted++;
                target.displayClientMessage(Component.translatable("msg.breachable.call_blocked_mute"), true);
                continue;
            }

            ACTIVE_CALLS.put(target.getUUID(), new ActiveCall(hacker.getUUID(), ringTicks, target.getX(), target.getZ()));
            called++;
            level.playSound(null, target.blockPosition(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 1.1f, 1.85f);
            target.displayClientMessage(Component.translatable("msg.breachable.call_incoming", String.format("%.1f", ringTicks / 20.0f)), true);
        }

        // Also ring enemy Match Bots / Squad Minions so Dokkaebi works seamlessly in Solo Bot matches!
        String hackerMatchSide = MatchManager.getPlayerTeam(hacker.getUUID());
        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof SquadMinionEntity bot) || !bot.isAlive()) continue;
            if (hacker.getUUID().equals(bot.getLeaderUuid())) continue;
            if (hackerTeam != null && hackerTeam.equals(bot.getTeam())) continue;
            if ((hackerMatchSide.equals("ATK") || hackerMatchSide.equals("DEF")) && hackerMatchSide.equals(bot.getMatchSide())) {
                continue;
            }
            if (blockedByMute && MuteManager.isBlockJammed(level, bot.blockPosition())) {
                muted++;
                continue;
            }
            ACTIVE_BOT_CALLS.put(bot.getUUID(), new ActiveCall(hacker.getUUID(), ringTicks, bot.getX(), bot.getZ()));
            called++;
            level.playSound(null, bot.blockPosition(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 1.15f, 1.85f);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, bot.getX(), bot.getY() + 1.1, bot.getZ(), 6, 0.22, 0.25, 0.22, 0.05);
        }

        if (called > 0) {
            hacker.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.85f, 1.45f);
            hacker.displayClientMessage(Component.translatable("msg.breachable.hack_sent", called), true);
            return true;
        }

        if (muted > 0) {
            hacker.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.7f, 0.6f);
            hacker.displayClientMessage(Component.translatable("msg.breachable.hack_all_jammed"), true);
            return false;
        }

        hacker.displayClientMessage(Component.translatable("msg.breachable.hack_no_targets"), true);
        return false;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (ACTIVE_CALLS.isEmpty() && ACTIVE_BOT_CALLS.isEmpty()) return;

        long gameTime = event.getServer().getTickCount();
        int silenceNeeded = Math.max(10, BreachConfig.SIGNAL_HACKER_SILENCE_TICKS.get());
        boolean blockedByMute = BreachConfig.SIGNAL_HACKER_BLOCKED_BY_MUTE.get();

        List<Map.Entry<ServerPlayer, UUID>> toOverload = null;
        Iterator<Map.Entry<UUID, ActiveCall>> it = ACTIVE_CALLS.entrySet().iterator();

        while (it.hasNext()) {
            Map.Entry<UUID, ActiveCall> entry = it.next();
            UUID targetId = entry.getKey();
            ActiveCall call = entry.getValue();

            ServerPlayer target = event.getServer().getPlayerList().getPlayer(targetId);
            if (target == null || !target.isAlive() || target.isSpectator()) {
                it.remove();
                continue;
            }

            ServerLevel level = target.serverLevel();

            // Stepping into a Mute jammer silences the call immediately
            if (blockedByMute && MuteManager.isBlockJammed(level, target.blockPosition())) {
                target.displayClientMessage(Component.translatable("msg.breachable.call_blocked_mute"), true);
                level.playSound(null, target.blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.55f, 1.5f);
                it.remove();
                continue;
            }

            // Advance silence progress while the target crouches still
            double dx = target.getX() - call.lastX;
            double dz = target.getZ() - call.lastZ;
            call.lastX = target.getX();
            call.lastZ = target.getZ();
            boolean standingStill = (dx * dx + dz * dz) < 0.0064;

            if (target.isShiftKeyDown() && standingStill) {
                call.silenceTicks++;
                if (call.silenceTicks % 5 == 0) {
                    level.playSound(null, target.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.55f, 1.2f + (call.silenceTicks / (float) silenceNeeded) * 0.6f);
                }
                target.displayClientMessage(buildSilenceBar(call.silenceTicks, silenceNeeded), true);

                if (call.silenceTicks >= silenceNeeded) {
                    target.playNotifySound(SoundEvents.TRIPWIRE_CLICK_OFF, SoundSource.PLAYERS, 0.8f, 1.4f);
                    target.displayClientMessage(Component.translatable("msg.breachable.call_rejected"), true);
                    it.remove();
                    continue;
                }
            } else {
                call.silenceTicks = Math.max(0, call.silenceTicks - 2);
            }

            // Emit loud ringing audible to attackers through walls
            int tickMod = (int) (gameTime % 16L);
            if (tickMod == 0) {
                level.playSound(null, target.blockPosition(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 1.15f, 1.85f);
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, target.getX(), target.getY() + 1.0, target.getZ(), 4, 0.22, 0.25, 0.22, 0.04);
            } else if (tickMod == 3) {
                level.playSound(null, target.blockPosition(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 1.15f, 1.45f);
            }

            if (call.silenceTicks == 0 && gameTime % 5 == 0) {
                target.displayClientMessage(
                        Component.translatable("msg.breachable.call_incoming", String.format("%.1f", call.ticksRemaining / 20.0f)),
                        true
                );
            }

            // Timer expired without silencing: trigger small battery overload blast
            call.ticksRemaining--;
            if (call.ticksRemaining <= 0) {
                if (toOverload == null) toOverload = new ArrayList<>();
                toOverload.add(Map.entry(target, call.hackerUuid));
                it.remove();
            }
        }

        if (toOverload != null) {
            for (Map.Entry<ServerPlayer, UUID> item : toOverload) {
                triggerOverloadExplosion(item.getKey(), item.getValue());
            }
        }

        // Tick ringing enemy bots (audible buzzing + sparks through walls; battery overload if ring expires)
        if (!ACTIVE_BOT_CALLS.isEmpty()) {
            Iterator<Map.Entry<UUID, ActiveCall>> bit = ACTIVE_BOT_CALLS.entrySet().iterator();
            while (bit.hasNext()) {
                Map.Entry<UUID, ActiveCall> entry = bit.next();
                UUID botId = entry.getKey();
                ActiveCall call = entry.getValue();

                SquadMinionEntity bot = null;
                ServerLevel botLevel = null;
                for (ServerLevel sl : event.getServer().getAllLevels()) {
                    Entity e = sl.getEntity(botId);
                    if (e instanceof SquadMinionEntity found && found.isAlive()) {
                        bot = found;
                        botLevel = sl;
                        break;
                    }
                }
                if (bot == null || botLevel == null) {
                    bit.remove();
                    continue;
                }
                if (blockedByMute && MuteManager.isBlockJammed(botLevel, bot.blockPosition())) {
                    botLevel.playSound(null, bot.blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.5f, 1.5f);
                    bit.remove();
                    continue;
                }
                int tickMod = (int) (gameTime % 16L);
                if (tickMod == 0) {
                    botLevel.playSound(null, bot.blockPosition(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 1.15f, 1.85f);
                    botLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, bot.getX(), bot.getY() + 1.0, bot.getZ(), 4, 0.22, 0.25, 0.22, 0.04);
                } else if (tickMod == 3) {
                    botLevel.playSound(null, bot.blockPosition(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 1.15f, 1.45f);
                }
                call.ticksRemaining--;
                if (call.ticksRemaining <= 0) {
                    ServerPlayer hacker = call.hackerUuid != null ? event.getServer().getPlayerList().getPlayer(call.hackerUuid) : null;
                    Vec3 p = bot.position().add(0, 1.0, 0);
                    botLevel.sendParticles(ParticleTypes.EXPLOSION, p.x, p.y, p.z, 2, 0.15, 0.15, 0.15, 0.0);
                    botLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.x, p.y, p.z, 18, 0.3, 0.3, 0.3, 0.2);
                    botLevel.playSound(null, bot.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.9f, 1.65f);
                    float dmg = BreachConfig.SIGNAL_HACKER_OVERLOAD_DAMAGE.get().floatValue();
                    if (dmg > 0.0f) {
                        bot.hurt(botLevel.damageSources().explosion(hacker, hacker), dmg);
                    }
                    bit.remove();
                }
            }
        }
    }

    private static void triggerOverloadExplosion(ServerPlayer target, @Nullable UUID hackerUuid) {
        if (!target.isAlive() || target.isSpectator()) return;
        ServerLevel level = target.serverLevel();
        ServerPlayer hacker = hackerUuid != null ? level.getServer().getPlayerList().getPlayer(hackerUuid) : null;

        Vec3 p = target.position().add(0, 1.0, 0);
        level.sendParticles(ParticleTypes.EXPLOSION, p.x, p.y, p.z, 2, 0.15, 0.15, 0.15, 0.0);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.x, p.y, p.z, 22, 0.35, 0.35, 0.35, 0.22);
        level.sendParticles(ParticleTypes.SMOKE, p.x, p.y, p.z, 12, 0.25, 0.25, 0.25, 0.06);
        level.playSound(null, target.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.95f, 1.65f);
        level.playSound(null, target.blockPosition(), SoundEvents.ITEM_BREAK, SoundSource.PLAYERS, 0.85f, 0.9f);

        float damage = BreachConfig.SIGNAL_HACKER_OVERLOAD_DAMAGE.get().floatValue();
        if (damage > 0.0f) {
            target.hurt(level.damageSources().explosion(hacker, hacker), damage);
        }
        target.displayClientMessage(Component.translatable("msg.breachable.call_overload"), true);
    }

    public static void onPlayerDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            ACTIVE_CALLS.remove(sp.getUUID());
        } else if (event.getEntity() instanceof SquadMinionEntity bot) {
            ACTIVE_BOT_CALLS.remove(bot.getUUID());
        }
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            ACTIVE_CALLS.remove(sp.getUUID());
        }
    }

    public static Component buildHackBar(int current, int total) {
        return buildBar(Component.translatable("bar.breachable.hacking"), current, total, "§b");
    }

    private static Component buildSilenceBar(int current, int total) {
        return buildBar(Component.translatable("bar.breachable.silencing"), current, total, "§a");
    }

    private static Component buildBar(Component title, int current, int total, String col) {
        int bars = 12;
        int filled = Mth.clamp((int) Math.round((current / (double) Math.max(1, total)) * bars), 0, bars);
        int pct = Mth.clamp((int) Math.round((current / (double) Math.max(1, total)) * 100.0), 0, 100);
        StringBuilder sb = new StringBuilder(" ").append(col);
        for (int i = 0; i < bars; i++) {
            if (i == filled) sb.append("§8");
            sb.append("█");
        }
        sb.append(" §f").append(pct).append("%");
        return title.copy().append(Component.literal(sb.toString()));
    }
}
