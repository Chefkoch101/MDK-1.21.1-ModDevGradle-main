package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.scores.Team;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server logic for The Psychologist (DEF):
 * - Opens the NeuraLink Tablet listing living enemy targets (names only, zero positional info)
 * - Dual-mode shared cooldown:
 *     1. Single-target hack: short cooldown (default 20s), strong stealth sanity drop & 10s peripheral phantom trip
 *     2. Team-wide breach: long cooldown (default 55s), stealth sanity drop & 8s trip on ALL living enemies
 * - Zero hitmarkers and zero "NeuraLink hacked" alerts on the victim so targets genuinely second-guess reality.
 */
public final class PsychologistManager {
    private static final Map<UUID, Long> COOLDOWN_UNTIL_TICK = new HashMap<>();

    private PsychologistManager() {}

    public static void clearAll() {
        COOLDOWN_UNTIL_TICK.clear();
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        COOLDOWN_UNTIL_TICK.remove(event.getEntity().getUUID());
    }

    public static void openTablet(ServerLevel level, ServerPlayer psych) {
        if (!Wave8Config.PSYCH_ENABLED.get()) {
            psych.displayClientMessage(Component.translatable("msg.breachable.psych_disabled"), true);
            return;
        }
        if (Wave8Config.PSYCH_BLOCKED_BY_MUTE.get() && MuteManager.isBlockJammed(level, psych.blockPosition())) {
            psych.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
            level.playSound(null, psych.blockPosition(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.7f, 0.55f);
            return;
        }

        long now = level.getGameTime();
        long until = COOLDOWN_UNTIL_TICK.getOrDefault(psych.getUUID(), 0L);
        int remTicks = (int) Math.max(0L, until - now);

        List<PsychologistTabletPayload.TargetEntry> targets = collectLivingEnemies(level, psych);
        level.playSound(null, psych.blockPosition(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.PLAYERS, 0.45f, 1.65f);

        PacketDistributor.sendToPlayer(psych, new PsychologistTabletPayload(
                remTicks,
                Wave8Config.PSYCH_SINGLE_COOLDOWN_SEC.get(),
                Wave8Config.PSYCH_TEAM_COOLDOWN_SEC.get(),
                targets
        ));
    }

    public static void handleAction(ServerPlayer psych, PsychologistActionPayload payload) {
        if (!(psych.level() instanceof ServerLevel level)) return;
        if (!Wave8Config.PSYCH_ENABLED.get()) return;
        if (!psych.isAlive() || psych.isSpectator()) return;
        if (!hasTabletInInventory(psych)) return;

        if (Wave8Config.PSYCH_BLOCKED_BY_MUTE.get() && MuteManager.isBlockJammed(level, psych.blockPosition())) {
            psych.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
            return;
        }

        long now = level.getGameTime();
        long until = COOLDOWN_UNTIL_TICK.getOrDefault(psych.getUUID(), 0L);
        if (now < until) {
            int remSec = (int) Math.ceil((until - now) / 20.0);
            psych.displayClientMessage(Component.translatable("msg.breachable.psych_cooldown", remSec), true);
            return;
        }

        List<ServerPlayer> enemies = collectLivingEnemyPlayers(level, psych);
        if (enemies.isEmpty()) {
            psych.displayClientMessage(Component.translatable("msg.breachable.psych_no_targets"), true);
            return;
        }

        if (payload.teamWide()) {
            int cdTicks = Math.max(20, Wave8Config.PSYCH_TEAM_COOLDOWN_SEC.get() * 20);
            COOLDOWN_UNTIL_TICK.put(psych.getUUID(), now + cdTicks);

            float drop = Wave8Config.PSYCH_TEAM_SANITY_DROP.get().floatValue();
            int tripTicks = Math.max(40, Wave8Config.PSYCH_TEAM_TRIP_SEC.get() * 20);

            for (ServerPlayer victim : enemies) {
                if (Wave8Config.PSYCH_BLOCKED_BY_MUTE.get() && MuteManager.isBlockJammed(level, victim.blockPosition())) {
                    continue;
                }
                applyStealthTrip(psych, victim, drop, tripTicks, true);
            }

            psych.playNotifySound(SoundEvents.RESPAWN_ANCHOR_DEPLETE.value(), SoundSource.PLAYERS, 0.55f, 1.55f);
            psych.displayClientMessage(Component.translatable("msg.breachable.psych_team_sent", Wave8Config.PSYCH_TEAM_COOLDOWN_SEC.get()), true);
        } else {
            ServerPlayer chosen = null;
            for (ServerPlayer cand : enemies) {
                if (cand.getUUID().equals(payload.targetUuid())) {
                    chosen = cand;
                    break;
                }
            }
            if (chosen == null) {
                psych.displayClientMessage(Component.translatable("msg.breachable.psych_target_invalid"), true);
                return;
            }

            int cdTicks = Math.max(20, Wave8Config.PSYCH_SINGLE_COOLDOWN_SEC.get() * 20);
            COOLDOWN_UNTIL_TICK.put(psych.getUUID(), now + cdTicks);

            float drop = Wave8Config.PSYCH_SINGLE_SANITY_DROP.get().floatValue();
            int tripTicks = Math.max(40, Wave8Config.PSYCH_SINGLE_TRIP_SEC.get() * 20);

            if (!Wave8Config.PSYCH_BLOCKED_BY_MUTE.get() || !MuteManager.isBlockJammed(level, chosen.blockPosition())) {
                applyStealthTrip(psych, chosen, drop, tripTicks, false);
            }

            psych.playNotifySound(SoundEvents.TRIPWIRE_CLICK_OFF, SoundSource.PLAYERS, 0.65f, 1.85f);
            psych.displayClientMessage(Component.translatable("msg.breachable.psych_single_sent", chosen.getGameProfile().getName(), Wave8Config.PSYCH_SINGLE_COOLDOWN_SEC.get()), true);
        }
    }

    /** Used by /breach sanity trip [player] for instant solo testing. */
    public static void triggerTestTrip(ServerPlayer source, ServerPlayer victim) {
        int tripTicks = Math.max(60, Wave8Config.PSYCH_SINGLE_TRIP_SEC.get() * 20);
        applyStealthTrip(source, victim, 0.0f, tripTicks, false);
    }

    private static void applyStealthTrip(ServerPlayer psych, ServerPlayer victim, float sanityDrop, int tripTicks, boolean teamWide) {
        if (sanityDrop > 0.0001f) {
            SanityManager.addSanitySilent(victim, -sanityDrop);
        }

        ItemStack mainWeapon = pickMainWeapon(psych);
        PacketDistributor.sendToPlayer(victim, new PsychologistTripPayload(
                psych.getUUID(),
                tripTicks,
                teamWide,
                mainWeapon,
                psych.getItemBySlot(EquipmentSlot.HEAD).copy(),
                psych.getItemBySlot(EquipmentSlot.CHEST).copy(),
                psych.getItemBySlot(EquipmentSlot.LEGS).copy(),
                psych.getItemBySlot(EquipmentSlot.FEET).copy()
        ));
    }

    /** Picks the Psychologist's actual primary weapon (prioritizing TaCZ guns) so the mirage reveals their real kit. */
    private static ItemStack pickMainWeapon(ServerPlayer owner) {
        // Pass 1: Look specifically for a TaCZ gun in the hotbar
        for (int i = 0; i < 9; i++) {
            ItemStack st = owner.getInventory().items.get(i);
            if (!st.isEmpty() && isTaczGun(st)) {
                return st.copy();
            }
        }
        // Pass 2: Any non-gadget item in hotbar
        for (int i = 0; i < 9; i++) {
            ItemStack st = owner.getInventory().items.get(i);
            if (!st.isEmpty()
                    && !(st.getItem() instanceof NeuraLinkTabletItem)
                    && !(st.getItem() instanceof SanityStationItem)
                    && !(st.getItem() instanceof MatchTabletItem)) {
                return st.copy();
            }
        }
        return ItemStack.EMPTY;
    }

    private static boolean isTaczGun(ItemStack stack) {
        String id = stack.getItem().builtInRegistryHolder().key().location().toString();
        return id.startsWith("tacz:") && id.contains("gun");
    }

    private static boolean hasTabletInInventory(ServerPlayer player) {
        if (player.getMainHandItem().getItem() instanceof NeuraLinkTabletItem
                || player.getOffhandItem().getItem() instanceof NeuraLinkTabletItem) {
            return true;
        }
        for (ItemStack st : player.getInventory().items) {
            if (st.getItem() instanceof NeuraLinkTabletItem) return true;
        }
        return false;
    }

    private static List<PsychologistTabletPayload.TargetEntry> collectLivingEnemies(ServerLevel level, ServerPlayer psych) {
        List<PsychologistTabletPayload.TargetEntry> out = new ArrayList<>();
        for (ServerPlayer enemy : collectLivingEnemyPlayers(level, psych)) {
            out.add(new PsychologistTabletPayload.TargetEntry(enemy.getUUID(), enemy.getGameProfile().getName()));
        }
        return out;
    }

    private static List<ServerPlayer> collectLivingEnemyPlayers(ServerLevel level, ServerPlayer psych) {
        List<ServerPlayer> out = new ArrayList<>();
        boolean inMatch = MatchManager.isMatchRunning();
        String psychSide = MatchManager.getPlayerTeam(psych.getUUID());
        Team psychScoreTeam = psych.getTeam();

        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (sp.getUUID().equals(psych.getUUID())) continue;
            if (!sp.isAlive() || sp.isSpectator()) continue;

            if (inMatch && (psychSide.equals("ATK") || psychSide.equals("DEF"))) {
                String otherSide = MatchManager.getPlayerTeam(sp.getUUID());
                if (!otherSide.equals("ATK") && !otherSide.equals("DEF")) continue;
                if (otherSide.equals(psychSide)) continue;
                if (!MatchManager.isPlayerAliveInRound(sp.getUUID())) continue;
                out.add(sp);
            } else {
                if (psychScoreTeam != null && sp.getTeam() == psychScoreTeam) continue;
                out.add(sp);
            }
        }
        return out;
    }
}
