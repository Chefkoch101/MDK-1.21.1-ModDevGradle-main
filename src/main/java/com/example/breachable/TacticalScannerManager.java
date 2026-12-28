package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.core.particles.DustParticleOptions;
import org.joml.Vector3f;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server engine for the Tactical Target Scanner (uses cached reflection to avoid per-tick overhead).
 * Handles battery drain/recharge, Mute/EMP disruption, strict LOS + FOV checks,
 * and optional Medical System limb HP + TaCZ ammo readouts.
 */
public final class TacticalScannerManager {
    private static final Map<UUID, Float> BATTERY = new HashMap<>(); // 0..100
    private static final Set<UUID> LOCKED_RECHARGING = new HashSet<>();
    private static final Map<UUID, Long> EMP_DISABLED_UNTIL = new HashMap<>();
    private static final Set<UUID> ACTIVE_RECEIVERS = new HashSet<>();
    private static final Map<UUID, Long> HEAL_MSG_COOLDOWN = new HashMap<>();
    private static final DustParticleOptions WARM_HEAL_PARTICLE =
            new DustParticleOptions(new Vector3f(0.35f, 0.96f, 0.68f), 0.72f);

    public record WeaponReadout(boolean hasGun, String name, int loaded, int maxMag, int reserve) {
        public static final WeaponReadout NONE = new WeaponReadout(false, "", 0, 0, 0);
    }

    private record ItemReflectCache(
            @Nullable Method mGetCurrentAmmoCount,
            @Nullable Method mGetGunId,
            @Nullable Method mHasBulletInBarrel,
            @Nullable Method mGetAmmoId,
            @Nullable Method mGetAmmoCount
    ) {
        boolean isGun() { return mGetCurrentAmmoCount != null && mGetGunId != null; }
        boolean isAmmoOrBox() { return mGetAmmoId != null && mGetGunId == null; }
    }

    private record GunStaticMeta(int maxMag, @Nullable ResourceLocation ammoId) {
        static final GunStaticMeta EMPTY = new GunStaticMeta(0, null);
    }

    private static final Map<Class<?>, ItemReflectCache> ITEM_REFLECT_CACHE = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, GunStaticMeta> GUN_META_CACHE = new ConcurrentHashMap<>();

    private static volatile boolean taczApiChecked = false;
    @Nullable
    private static Method mGetCommonGunIndex = null;

    private TacticalScannerManager() {}

    public static boolean isPlayerScanning(UUID playerId) {
        return ACTIVE_RECEIVERS.contains(playerId);
    }

    public static void clearStates() {
        BATTERY.clear();
        LOCKED_RECHARGING.clear();
        EMP_DISABLED_UNTIL.clear();
        ACTIVE_RECEIVERS.clear();
        HEAL_MSG_COOLDOWN.clear();
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        double radiusSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        int hitCount = 0;

        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            if (player.position().distanceToSqr(center) > radiusSq) continue;

            boolean hasScanner = player.getMainHandItem().getItem() instanceof TacticalScannerItem
                    || player.getOffhandItem().getItem() instanceof TacticalScannerItem;
            if (!hasScanner) continue;

            EMP_DISABLED_UNTIL.put(player.getUUID(), until);
            hitCount++;
            player.displayClientMessage(
                    Component.translatable("msg.breachable.scanner_emp_disabled", disableTicks / 20),
                    true
            );
            float bat = BATTERY.getOrDefault(player.getUUID(), 100.0f) / 100.0f;
            PacketDistributor.sendToPlayer(player, new TacticalScanPayload(true, false, true, false, bat, List.of()));
        }
        return hitCount;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        long gameTime = event.getServer().getTickCount();
        int interval = BreachConfig.SCANNER_UPDATE_INTERVAL_TICKS.get();
        if (gameTime % interval != 0) return;

        float dtSec = interval / 20.0f;
        float drainPerSec = BreachConfig.SCANNER_DRAIN_PER_SECOND.get().floatValue();
        float rechargePerSec = BreachConfig.SCANNER_RECHARGE_PER_SECOND.get().floatValue();
        double range = BreachConfig.SCANNER_RANGE.get();
        double rangeSq = range * range;
        double minDot = Math.cos(Math.toRadians(BreachConfig.SCANNER_FOV_HALF_ANGLE.get()));
        boolean detectMobs = BreachConfig.SCANNER_DETECT_MOBS.get();
        boolean detectSameTeam = BreachConfig.SCANNER_DETECT_SAME_TEAM.get();
        boolean jammedByMute = BreachConfig.SCANNER_JAMMED_BY_MUTE.get();

        Set<UUID> receiversThisTick = new HashSet<>();

        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            UUID uuid = player.getUUID();
            boolean holdingActive = isActivelyScanning(player);
            float bat = BATTERY.getOrDefault(uuid, 100.0f);

            if (!holdingActive) {
                if (bat < 100.0f) {
                    bat = Math.min(100.0f, bat + rechargePerSec * dtSec);
                    BATTERY.put(uuid, bat);
                    if (bat >= 18.0f) {
                        LOCKED_RECHARGING.remove(uuid);
                    }
                }
                continue;
            }

            receiversThisTick.add(uuid);
            ServerLevel level = player.serverLevel();

            // Check EMP disable timer
            Long empUntil = EMP_DISABLED_UNTIL.get(uuid);
            if (empUntil != null) {
                if (gameTime < empUntil) {
                    PacketDistributor.sendToPlayer(player, new TacticalScanPayload(true, false, true, false, bat / 100.0f, List.of()));
                    continue;
                } else {
                    EMP_DISABLED_UNTIL.remove(uuid);
                }
            }

            // Lock scanner at 0% battery until it recharges to at least 18%
            if (LOCKED_RECHARGING.contains(uuid)) {
                bat = Math.min(100.0f, bat + rechargePerSec * dtSec * 0.5f);
                BATTERY.put(uuid, bat);
                if (bat >= 18.0f) {
                    LOCKED_RECHARGING.remove(uuid);
                } else {
                    PacketDistributor.sendToPlayer(player, new TacticalScanPayload(true, false, false, true, bat / 100.0f, List.of()));
                    continue;
                }
            }

            // Drain battery (infinite in Creative)
            if (!player.getAbilities().instabuild) {
                bat = Math.max(0.0f, bat - drainPerSec * dtSec);
                BATTERY.put(uuid, bat);
                if (bat <= 0.01f) {
                    LOCKED_RECHARGING.add(uuid);
                    player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.5f, 0.6f);
                    PacketDistributor.sendToPlayer(player, new TacticalScanPayload(true, false, false, true, 0.0f, List.of()));
                    continue;
                }
            }

            // Check Mute jammer range
            if (jammedByMute && MuteManager.isBlockJammed(level, player.blockPosition())) {
                if (Wave8Config.SCANNER_HEAL_WHILE_JAMMED.get()) {
                    applyTeamHeal(level, player, dtSec, gameTime);
                }
                PacketDistributor.sendToPlayer(player, new TacticalScanPayload(true, true, false, false, bat / 100.0f, List.of()));
                if (gameTime % (interval * 2L) == 0) {
                    player.playNotifySound(SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.35f, 0.52f);
                }
                continue;
            }

            // Tactical Scanner Rework: gently heal nearby injured teammates while scanning
            applyTeamHeal(level, player, dtSec, gameTime);

            // Strict FOV + line-of-sight scan (no wallhack)
            Vec3 eye = player.getEyePosition();
            Vec3 look = player.getLookAngle().normalize();
            AABB box = new AABB(eye, eye).inflate(range);
            Team myTeam = player.getTeam();

            List<TacticalScanPayload.TargetInfo> found = new ArrayList<>();

            for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, box)) {
                if (target == player || !target.isAlive() || target.isSpectator()) continue;

                // Scanning a parked enemy Skopos shell with the Tactical Scanner also identifies its operator
                if (target instanceof TwinShellEntity shell) {
                    UUID shellOwner = shell.getOwnerUuid();
                    if (shellOwner != null && !shellOwner.equals(uuid)
                            && (myTeam == null || shell.getTeamName().isEmpty() || !myTeam.getName().equals(shell.getTeamName()))) {
                        Vec3 sChest = shell.position().add(0, shell.getBbHeight() * 0.62, 0);
                        double sDistSq = eye.distanceToSqr(sChest);
                        if (sDistSq <= rangeSq && sDistSq >= 0.16) {
                            Vec3 toS = sChest.subtract(eye).scale(1.0 / Math.sqrt(sDistSq));
                            if (toS.dot(look) >= minDot && hasLineOfSight(level, player, eye, sChest)) {
                                MatchManager.onEnemyScanned(level, player, shellOwner);
                            }
                        }
                    }
                    continue;
                }
                if (target instanceof ReconDroneEntity) continue;

                boolean isPlayer = target instanceof Player;
                boolean isBot = target instanceof SquadMinionEntity;
                if (!isPlayer && !isBot && !detectMobs) continue;

                boolean isMate = (isPlayer || isBot) && myTeam != null && myTeam.equals(target.getTeam());
                if (!isMate && isBot) {
                    SquadMinionEntity bot = (SquadMinionEntity) target;
                    String mySide = MatchManager.getPlayerTeam(player.getUUID());
                    if (player.getUUID().equals(bot.getLeaderUuid())
                            || ((mySide.equals("ATK") || mySide.equals("DEF")) && mySide.equals(bot.getMatchSide()))) {
                        isMate = true;
                    }
                }
                if (isMate && !detectSameTeam) continue;

                Vec3 chestPos = target.position().add(0, target.getBbHeight() * 0.62, 0);
                Vec3 headPos = target.getEyePosition();
                double distSq = eye.distanceToSqr(chestPos);
                if (distSq > rangeSq || distSq < 0.16) continue;

                double dist = Math.sqrt(distSq);
                Vec3 toChest = chestPos.subtract(eye).scale(1.0 / dist);
                Vec3 toHead = headPos.subtract(eye).normalize();
                if (toChest.dot(look) < minDot && toHead.dot(look) < minDot) continue;

                // Strict LOS check: either head or chest must be directly visible
                if (!hasLineOfSight(level, player, eye, headPos) && !hasLineOfSight(level, player, eye, chestPos)) {
                    continue;
                }

                if (target instanceof ServerPlayer scannedPlayer && !isMate) {
                    MatchManager.onEnemyScanned(level, player, scannedPlayer.getUUID());
                } else if (target instanceof SquadMinionEntity scannedBot && scannedBot.isMatchBot() && !isMate) {
                    MatchManager.onEnemyScanned(level, player, scannedBot.getUUID());
                }

                MedSystemCompat.LimbSnapshot med = MedSystemCompat.readLimbs(target);
                WeaponReadout gun = readWeaponAndAmmo(target);

                String displayName = isPlayer
                        ? ((Player) target).getGameProfile().getName()
                        : (isBot ? ((SquadMinionEntity) target).getBotCallsign() : target.getDisplayName().getString());

                found.add(new TacticalScanPayload.TargetInfo(
                        target.getId(),
                        chestPos.x,
                        target.getY() + target.getBbHeight() * 0.82,
                        chestPos.z,
                        (float) dist,
                        displayName,
                        isPlayer || isBot,
                        isMate,
                        med.hasMedSystem() ? med.totalHp() : target.getHealth(),
                        med.hasMedSystem() ? med.totalMaxHp() : target.getMaxHealth(),
                        med.hasMedSystem(),
                        med.bleeding(),
                        med.unconscious(),
                        med.limbHp(),
                        med.limbMax(),
                        gun.hasGun(),
                        gun.name(),
                        gun.loaded(),
                        gun.maxMag(),
                        gun.reserve()
                ));
            }

            PacketDistributor.sendToPlayer(player, new TacticalScanPayload(true, false, false, false, bat / 100.0f, found));
        }

        // Clear HUD for players who stopped scanning
        for (UUID prev : ACTIVE_RECEIVERS) {
            if (!receiversThisTick.contains(prev)) {
                ServerPlayer p = event.getServer().getPlayerList().getPlayer(prev);
                if (p != null) {
                    float bat = BATTERY.getOrDefault(prev, 100.0f) / 100.0f;
                    PacketDistributor.sendToPlayer(p, new TacticalScanPayload(false, false, false, false, bat, List.of()));
                }
            }
        }
        ACTIVE_RECEIVERS.clear();
        ACTIVE_RECEIVERS.addAll(receiversThisTick);
    }

    private static boolean isActivelyScanning(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator()) return false;
        return player.isUsingItem() && player.getUseItem().getItem() instanceof TacticalScannerItem;
    }

    private static boolean hasLineOfSight(ServerLevel level, ServerPlayer viewer, Vec3 from, Vec3 to) {
        double dist = from.distanceTo(to);
        BlockHitResult clip = level.clip(new ClipContext(
                from,
                to,
                ClipContext.Block.VISUAL,
                ClipContext.Fluid.NONE,
                viewer
        ));
        if (clip.getType() == HitResult.Type.MISS) return true;
        return clip.getLocation().distanceTo(from) + 0.35 >= dist;
    }

    private static ItemReflectCache getItemCache(Item item) {
        return ITEM_REFLECT_CACHE.computeIfAbsent(item.getClass(), cls -> new ItemReflectCache(
                findMethod(cls, "getCurrentAmmoCount", ItemStack.class),
                findMethod(cls, "getGunId", ItemStack.class),
                findMethod(cls, "hasBulletInBarrel", ItemStack.class),
                findMethod(cls, "getAmmoId", ItemStack.class),
                findMethod(cls, "getAmmoCount", ItemStack.class)
        ));
    }

    @Nullable
    private static Method findMethod(Class<?> cls, String name, Class<?>... params) {
        try {
            return cls.getMethod(name, params);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private static void applyTeamHeal(ServerLevel level, ServerPlayer scanner, float dtSec, long gameTime) {
        if (!Wave8Config.SCANNER_HEAL_ENABLED.get()) return;
        float healPerSec = Wave8Config.SCANNER_HEAL_PER_SECOND.get().floatValue();
        if (healPerSec <= 0.0001f) return;

        double radius = Wave8Config.SCANNER_HEAL_RADIUS.get();
        double radiusSq = radius * radius;
        // Bad Doctor Counter: Heal-Scan instantly cures all diseases on the scanner & nearby teammates!
        BadDoctorManager.cureTeammatesInRadius(level, scanner, radius, "msg.breachable.bad_doctor.cured_scanner");
        float healAmt = healPerSec * dtSec;
        boolean showParticles = Wave8Config.SCANNER_HEAL_PARTICLES.get();
        boolean showMsg = Wave8Config.SCANNER_HEAL_MSG_ENABLED.get();
        long msgCdTicks = Math.max(20L, Wave8Config.SCANNER_HEAL_MSG_COOLDOWN_SEC.get() * 20L);

        Team scannerTeam = scanner.getTeam();
        String scannerSide = MatchManager.getPlayerTeam(scanner.getUUID());
        Vec3 center = scanner.position();

        for (ServerPlayer ally : level.players()) {
            if (ally == scanner || !ally.isAlive() || ally.isSpectator()) continue;
            if (ally.position().distanceToSqr(center) > radiusSq) continue;
            if (!isFriendlyTeammate(scanner, scannerTeam, scannerSide, ally)) continue;

            boolean healed = false;
            if (MedSystemCompat.isLoaded()) {
                healed = MedSystemCompat.healPlayerAmount(ally, healAmt);
            }
            if (ally.getHealth() < ally.getMaxHealth()) {
                ally.heal(healAmt);
                healed = true;
            }
            if (!healed) continue;

            if (showParticles) {
                level.sendParticles(WARM_HEAL_PARTICLE, ally.getX(), ally.getY() + 1.05, ally.getZ(), 2, 0.25, 0.35, 0.25, 0.01);
            }
            if (showMsg) {
                long nextAllowed = HEAL_MSG_COOLDOWN.getOrDefault(ally.getUUID(), 0L);
                if (gameTime >= nextAllowed) {
                    HEAL_MSG_COOLDOWN.put(ally.getUUID(), gameTime + msgCdTicks);
                    ally.displayClientMessage(Component.translatable("msg.breachable.scanner_heal_currents"), true);
                }
            }
        }
    }

    private static boolean isFriendlyTeammate(ServerPlayer scanner, @Nullable Team scannerTeam, String scannerSide, ServerPlayer other) {
        if ((scannerSide.equals("ATK") || scannerSide.equals("DEF")) && scannerSide.equals(MatchManager.getPlayerTeam(other.getUUID()))) {
            return true;
        }
        return scannerTeam != null && scannerTeam.equals(other.getTeam());
    }

    /** Reads the held TaCZ weapon or Breach Sniper, loaded mag count, and reserve ammo. */
    public static WeaponReadout readWeaponAndAmmo(LivingEntity target) {
        ItemStack held = target.getMainHandItem();
        if (!held.isEmpty() && held.getItem() instanceof BreachSniperItem) {
            String wName = held.getHoverName().getString();
            if (wName.length() > 32) wName = wName.substring(0, 32);
            return new WeaponReadout(
                    true,
                    wName,
                    BreachSniperItem.getLoadedAmmo(held),
                    BreachSniperManager.getMaxMag(),
                    BreachSniperManager.countReserveShells(target)
            );
        }
        WeaponReadout res = tryReadTaczGun(target, held);
        if (res.hasGun()) return res;
        if (!held.isEmpty()) {
            String name = held.getHoverName().getString();
            if (name.length() > 32) name = name.substring(0, 32);
            return new WeaponReadout(false, name, 0, 0, 0);
        }
        return WeaponReadout.NONE;
    }

    private static WeaponReadout tryReadTaczGun(LivingEntity target, ItemStack stack) {
        if (stack.isEmpty()) return WeaponReadout.NONE;
        Item item = stack.getItem();
        ItemReflectCache cache = getItemCache(item);
        if (!cache.isGun()) return WeaponReadout.NONE;

        try {
            Object ammoObj = cache.mGetCurrentAmmoCount().invoke(item, stack);
            Object gunIdObj = cache.mGetGunId().invoke(item, stack);
            if (!(ammoObj instanceof Integer currentAmmo) || !(gunIdObj instanceof ResourceLocation gunId)) {
                return WeaponReadout.NONE;
            }

            int loaded = currentAmmo;
            if (cache.mHasBulletInBarrel() != null) {
                Object ch = cache.mHasBulletInBarrel().invoke(item, stack);
                if (Boolean.TRUE.equals(ch)) loaded += 1;
            }

            GunStaticMeta meta = getGunMeta(gunId);
            int reserve = 0;
            if (target instanceof Player p && meta.ammoId() != null) {
                reserve = countBackupAmmo(p, meta.ammoId(), stack);
            }

            String wName = stack.getHoverName().getString();
            if (wName.length() > 32) wName = wName.substring(0, 32);
            return new WeaponReadout(true, wName, loaded, meta.maxMag(), reserve);
        } catch (Throwable ignored) {
            return WeaponReadout.NONE;
        }
    }

    private static int countBackupAmmo(Player player, ResourceLocation neededAmmoId, ItemStack gunStack) {
        int total = 0;
        for (ItemStack st : player.getInventory().items) {
            if (st.isEmpty() || st == gunStack) continue;
            total += getMatchingAmmoFromStack(st, neededAmmoId);
        }
        ItemStack off = player.getOffhandItem();
        if (!off.isEmpty() && off != gunStack) {
            total += getMatchingAmmoFromStack(off, neededAmmoId);
        }
        return total;
    }

    private static int getMatchingAmmoFromStack(ItemStack stack, ResourceLocation neededAmmoId) {
        Item item = stack.getItem();
        ItemReflectCache cache = getItemCache(item);
        if (!cache.isAmmoOrBox()) return 0;

        try {
            Object idObj = cache.mGetAmmoId().invoke(item, stack);
            if (!(idObj instanceof ResourceLocation stackAmmoId) || !stackAmmoId.equals(neededAmmoId)) {
                return 0;
            }
            if (cache.mGetAmmoCount() != null) {
                Object cnt = cache.mGetAmmoCount().invoke(item, stack);
                if (cnt instanceof Integer boxCount) {
                    return Math.max(0, boxCount);
                }
            }
            return stack.getCount();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static GunStaticMeta getGunMeta(ResourceLocation gunId) {
        return GUN_META_CACHE.computeIfAbsent(gunId, id -> {
            if (!taczApiChecked) {
                taczApiChecked = true;
                try {
                    Class<?> api = Class.forName("com.tacz.guns.api.TimelessAPI");
                    mGetCommonGunIndex = api.getMethod("getCommonGunIndex", ResourceLocation.class);
                } catch (Throwable ignored) {
                    mGetCommonGunIndex = null;
                }
            }
            if (mGetCommonGunIndex == null) return GunStaticMeta.EMPTY;
            try {
                Object res = mGetCommonGunIndex.invoke(null, id);
                if (!(res instanceof Optional<?> opt) || opt.isEmpty()) return GunStaticMeta.EMPTY;
                Object index = opt.get();
                Object gunData = index.getClass().getMethod("getGunData").invoke(index);
                if (gunData == null) return GunStaticMeta.EMPTY;
                int maxMag = 0;
                ResourceLocation ammoId = null;
                Object am = gunData.getClass().getMethod("getAmmoAmount").invoke(gunData);
                if (am instanceof Integer i) maxMag = i;
                Object aid = gunData.getClass().getMethod("getAmmoId").invoke(gunData);
                if (aid instanceof ResourceLocation rl) ammoId = rl;
                return new GunStaticMeta(maxMag, ammoId);
            } catch (Throwable ignored) {
                return GunStaticMeta.EMPTY;
            }
        });
    }
}
