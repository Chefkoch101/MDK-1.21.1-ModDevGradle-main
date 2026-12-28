package com.example.breachable;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Syncs live inventory (hotbar + offhand), held weapon, ammo count, and HP of any spectated player/bot
 * to observing spectators (both during Breachable match spectate-lock and standard spectator mode).
 */
public final class SpectatorHudManager {
    private static final Set<UUID> ACTIVE_VIEWERS = new HashSet<>();

    private SpectatorHudManager() {}

    public static void clearAll() {
        ACTIVE_VIEWERS.clear();
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        ACTIVE_VIEWERS.remove(event.getEntity().getUUID());
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.SPECTATOR_HUD_ENABLED.get()) {
            if (!ACTIVE_VIEWERS.isEmpty()) {
                for (UUID id : ACTIVE_VIEWERS) {
                    ServerPlayer sp = event.getServer().getPlayerList().getPlayer(id);
                    if (sp != null) PacketDistributor.sendToPlayer(sp, SpectatorHudSyncPayload.inactive());
                }
                ACTIVE_VIEWERS.clear();
            }
            return;
        }

        int interval = Math.max(1, Wave8Config.SPECTATOR_HUD_SYNC_INTERVAL_TICKS.get());
        if (event.getServer().getTickCount() % interval != 0) return;

        Set<UUID> thisTick = new HashSet<>();

        for (ServerPlayer viewer : event.getServer().getPlayerList().getPlayers()) {
            if (!viewer.isSpectator()) continue;
            Entity cam = viewer.getCamera();
            if (cam == null || cam == viewer || !(cam instanceof LivingEntity target) || !target.isAlive()) {
                continue;
            }

            thisTick.add(viewer.getUUID());
            SpectatorHudSyncPayload payload = buildPayload(viewer, target);
            PacketDistributor.sendToPlayer(viewer, payload);
        }

        for (UUID prev : ACTIVE_VIEWERS) {
            if (!thisTick.contains(prev)) {
                ServerPlayer sp = event.getServer().getPlayerList().getPlayer(prev);
                if (sp != null) {
                    PacketDistributor.sendToPlayer(sp, SpectatorHudSyncPayload.inactive());
                }
            }
        }
        ACTIVE_VIEWERS.clear();
        ACTIVE_VIEWERS.addAll(thisTick);
    }

    private static SpectatorHudSyncPayload buildPayload(ServerPlayer viewer, LivingEntity target) {
        String name;
        String teamSide = "";
        int selectedSlot = 0;
        List<ItemStack> hotbar = new ArrayList<>(9);
        ItemStack offhand = target.getOffhandItem().copy();

        if (target instanceof ServerPlayer tp) {
            name = tp.getGameProfile().getName();
            teamSide = MatchManager.getPlayerTeam(tp.getUUID());
            if ("N/A".equals(teamSide)) teamSide = "";
            selectedSlot = Math.max(0, Math.min(8, tp.getInventory().selected));
            for (int i = 0; i < 9; i++) {
                hotbar.add(tp.getInventory().items.get(i).copy());
            }
        } else if (target instanceof SquadMinionEntity bot) {
            name = bot.getBotCallsign();
            teamSide = bot.getMatchSide();
            hotbar.add(bot.getMainHandItem().copy());
            for (int i = 1; i < 9; i++) hotbar.add(ItemStack.EMPTY);
        } else {
            name = target.getDisplayName().getString();
            hotbar.add(target.getMainHandItem().copy());
            for (int i = 1; i < 9; i++) hotbar.add(ItemStack.EMPTY);
        }

        String kitName = MatchManager.getActiveRoundKit(target.getUUID());
        int[] allyInfo = MatchManager.getSpectateAllyIndexInfo(viewer.serverLevel(), viewer, target.getUUID());

        MedSystemCompat.LimbSnapshot med = MedSystemCompat.readLimbs(target);
        float hp = med.hasMedSystem() ? med.totalHp() : target.getHealth();
        float maxHp = Math.max(1.0f, med.hasMedSystem() ? med.totalMaxHp() : target.getMaxHealth());

        TacticalScannerManager.WeaponReadout gun = TacticalScannerManager.readWeaponAndAmmo(target);

        return new SpectatorHudSyncPayload(
                true,
                name,
                kitName,
                teamSide,
                allyInfo[0],
                allyInfo[1],
                hp,
                maxHp,
                selectedSlot,
                hotbar,
                offhand,
                gun.hasGun(),
                gun.name(),
                gun.loaded(),
                gun.maxMag(),
                gun.reserve()
        );
    }
}
