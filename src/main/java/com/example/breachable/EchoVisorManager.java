package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import java.lang.reflect.Method;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server engine for the Blind NeuraLink Echo Operator (Wave 27):
 * - Match-Round Lock: wearing or carrying the Echo Visor during PREP/ACTION/PLANTED locks blindness + sonar
 *   for the entire round (cannot unequip to peek!). Outside of matches, toggling the helmet switches instantly.
 * - Tracks ALL acoustic events across the level:
 *     * Gunshots, reloads, doors, explosions, footsteps, sprinting, jumping (respecting SilentStep!)
 *     * Enemy active electronic scanners (TacticalRadar / Solid Snake Radar, Heartbeat Sensor, Target Scanner, Motion Scanner)
 *     * All active gadgets & rolling/flying drones (Electroclaw, Bandit, Mute, Surya, Denari, Siphon, SanityStation, EntryTrap, Thermite, BreachCharge, Selma, Defuser, Drones)
 * - Syncs NeuraLink teammate 3D wireframes + names and handles EMP/Mute jamming & close-explosion Acoustic Overload.
 */
public final class EchoVisorManager {
    private static final class TrackedSound {
        final ResourceKey<Level> dimension;
        double x, y, z;
        float yaw;
        float height;
        boolean crouching;
        final byte category; // 0=gunshot, 1=sprint/action, 2=walk, 3=scanner, 4=gadget, 5=drone, 6=explosion
        final float intensity;
        @Nullable final UUID sourceEntityUuid;
        final String sourceSide;
        final String sourceScoreTeam;
        final long createdTick;
        final int maxTicks;

        TrackedSound(
                ResourceKey<Level> dimension,
                double x, double y, double z,
                float yaw, float height, boolean crouching,
                byte category, float intensity,
                @Nullable UUID sourceEntityUuid, String sourceSide, String sourceScoreTeam,
                long createdTick, int maxTicks
        ) {
            this.dimension = dimension;
            this.x = x; this.y = y; this.z = z;
            this.yaw = yaw; this.height = height; this.crouching = crouching;
            this.category = category;
            this.intensity = intensity;
            this.sourceEntityUuid = sourceEntityUuid;
            this.sourceSide = sourceSide;
            this.sourceScoreTeam = sourceScoreTeam;
            this.createdTick = createdTick;
            this.maxTicks = maxTicks;
        }
    }

    // Players locked into blind Echo mode for the entire current match round
    private static final Set<UUID> ROUND_LOCKED_ECHO = new HashSet<>();
    // Players currently receiving active Echo sync packets (so we send a clean inactive() packet on exit)
    private static final Set<UUID> ACTIVE_RECEIVERS = new HashSet<>();
    // Active Ping cooldowns, EMP jamming, and close-explosion Acoustic Overload
    private static final Map<UUID, Long> PING_COOLDOWN_UNTIL = new HashMap<>();
    private static final Map<UUID, Long> AUTO_PING_COOLDOWN_UNTIL = new HashMap<>();
    private static final Map<UUID, Long> EMP_JAMMED_UNTIL = new HashMap<>();
    private static final Map<UUID, Long> OVERLOAD_UNTIL = new HashMap<>();
    // Movement tracker for server-side step/sprint acoustic detection (works for players & bots even behind walls!)
    private static final Map<UUID, Vec3> LAST_ENTITY_POS = new HashMap<>();
    // Rolling ring buffer of server-captured acoustic events
    private static final List<TrackedSound> SOUND_EVENTS = new ArrayList<>();
    private static boolean taczFireHookRegistered = false;

    private EchoVisorManager() {}

    /**
     * Reflection hook on TaCZ's server-side GunFireEvent so every enemy TaCZ shot
     * immediately emits a crimson 3D gunshot silhouette through walls (Wave 28a).
     */
    public static void registerTaczGunFireHook() {
        if (taczFireHookRegistered) return;
        try {
            Class<?> rawClass = Class.forName("com.tacz.guns.api.event.common.GunFireEvent");
            if (Event.class.isAssignableFrom(rawClass)) {
                addTaczFireListener(rawClass);
                taczFireHookRegistered = true;
            }
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("unchecked")
    private static <T extends Event> void addTaczFireListener(Class<?> rawClass) {
        Class<T> eventClass = (Class<T>) rawClass;
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, eventClass, EchoVisorManager::onTaczGunFire);
    }

    private static void onTaczGunFire(Event event) {
        if (!Wave8Config.ECHO_VISOR_ENABLED.get()) return;
        if (ACTIVE_RECEIVERS.isEmpty() && ROUND_LOCKED_ECHO.isEmpty()) return;
        LivingEntity shooter = extractTaczShooter(event);
        if (shooter == null || !shooter.isAlive()) return;
        if (!(shooter.level() instanceof ServerLevel level)) return;
        long now = level.getServer().getTickCount();
        int dur = Math.max(12, Wave8Config.ECHO_VISOR_GUNSHOT_DURATION_TICKS.get());
        String side = resolveSide(shooter);
        String scTeam = shooter.getTeam() != null ? shooter.getTeam().getName() : "";
        recordSound(new TrackedSound(
                level.dimension(), shooter.getX(), shooter.getY(), shooter.getZ(),
                shooter.getYRot(), shooter.getBbHeight(), shooter.isCrouching(),
                (byte) 0, 1.55F, shooter.getUUID(), side, scTeam, now, dur
        ));
    }

    @Nullable
    private static LivingEntity extractTaczShooter(Event event) {
        for (String name : new String[]{"getShooter", "getEntity", "getLivingEntity"}) {
            try {
                Method m = event.getClass().getMethod(name);
                Object res = m.invoke(event);
                if (res instanceof LivingEntity liv) return liv;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    public static boolean isWearingVisor(LivingEntity entity) {
        return entity.getItemBySlot(EquipmentSlot.HEAD).is(Breachable.ECHO_VISOR_ITEM.get());
    }

    public static boolean isCarryingOrWearingVisor(LivingEntity entity) {
        if (isWearingVisor(entity)) return true;
        if (entity instanceof Player p) {
            if (p.getMainHandItem().is(Breachable.ECHO_VISOR_ITEM.get())
                    || p.getOffhandItem().is(Breachable.ECHO_VISOR_ITEM.get())) {
                return true;
            }
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                if (p.getInventory().getItem(i).is(Breachable.ECHO_VISOR_ITEM.get())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isLiveMatchRound() {
        MatchManager.Phase p = MatchManager.getPhase();
        return p == MatchManager.Phase.PREP || p == MatchManager.Phase.ACTION || p == MatchManager.Phase.PLANTED;
    }

    public static boolean isEchoActiveFor(ServerPlayer player) {
        if (!Wave8Config.ECHO_VISOR_ENABLED.get()) return false;
        if (!player.isAlive() || player.isSpectator()) return false;
        if (isWearingVisor(player)) return true;
        return Wave8Config.ECHO_VISOR_MATCH_ROUND_LOCK.get()
                && isLiveMatchRound()
                && ROUND_LOCKED_ECHO.contains(player.getUUID());
    }

    public static void clearRoundState(@Nullable ServerLevel level) {
        ROUND_LOCKED_ECHO.clear();
        OVERLOAD_UNTIL.clear();
        EMP_JAMMED_UNTIL.clear();
        PING_COOLDOWN_UNTIL.clear();
        AUTO_PING_COOLDOWN_UNTIL.clear();
        SOUND_EVENTS.clear();
        LAST_ENTITY_POS.clear();
        if (level != null) {
            MinecraftServer srv = level.getServer();
            for (UUID id : new ArrayList<>(ACTIVE_RECEIVERS)) {
                ServerPlayer sp = srv.getPlayerList().getPlayer(id);
                if (sp != null) {
                    PacketDistributor.sendToPlayer(sp, EchoVisorSyncPayload.inactive());
                }
            }
        }
        ACTIVE_RECEIVERS.clear();
    }

    public static void clearAll() {
        ROUND_LOCKED_ECHO.clear();
        ACTIVE_RECEIVERS.clear();
        PING_COOLDOWN_UNTIL.clear();
        AUTO_PING_COOLDOWN_UNTIL.clear();
        EMP_JAMMED_UNTIL.clear();
        OVERLOAD_UNTIL.clear();
        SOUND_EVENTS.clear();
        LAST_ENTITY_POS.clear();
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        ROUND_LOCKED_ECHO.remove(id);
        ACTIVE_RECEIVERS.remove(id);
        PING_COOLDOWN_UNTIL.remove(id);
        AUTO_PING_COOLDOWN_UNTIL.remove(id);
        EMP_JAMMED_UNTIL.remove(id);
        OVERLOAD_UNTIL.remove(id);
        LAST_ENTITY_POS.remove(id);
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        if (!Wave8Config.ECHO_VISOR_ENABLED.get()) return 0;
        double rSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        int hit = 0;
        for (ServerPlayer sp : level.players()) {
            if (!isEchoActiveFor(sp)) continue;
            if (sp.position().distanceToSqr(center) <= rSq) {
                EMP_JAMMED_UNTIL.put(sp.getUUID(), Math.max(EMP_JAMMED_UNTIL.getOrDefault(sp.getUUID(), 0L), until));
                hit++;
            }
        }
        return hit;
    }

    /** Called via BanditManager.onExplosion for EVERY explosion in Breachable! */
    public static void onExplosion(ServerLevel level, Vec3 center, float rawRadius) {
        if (!Wave8Config.ECHO_VISOR_ENABLED.get()) return;
        long now = level.getServer().getTickCount();
        int dur = Math.max(20, Wave8Config.ECHO_VISOR_GUNSHOT_DURATION_TICKS.get() + 15);
        recordSound(new TrackedSound(
                level.dimension(), center.x, center.y, center.z,
                0.0F, 1.5F, false, (byte) 6, Math.min(2.2F, Math.max(1.0F, rawRadius * 0.45F)),
                null, "", "", now, dur
        ));

        // Close explosion causes brief Acoustic Overload (the blind operator's flashbang equivalent!)
        double overloadRange = Wave8Config.ECHO_VISOR_EXPLOSION_OVERLOAD_RANGE.get();
        int overloadTicks = Wave8Config.ECHO_VISOR_EXPLOSION_OVERLOAD_TICKS.get();
        if (overloadRange > 0.5 && overloadTicks > 0) {
            double rSq = overloadRange * overloadRange;
            for (ServerPlayer sp : level.players()) {
                if (!isEchoActiveFor(sp)) continue;
                if (sp.position().distanceToSqr(center) <= rSq) {
                    OVERLOAD_UNTIL.put(sp.getUUID(), Math.max(OVERLOAD_UNTIL.getOrDefault(sp.getUUID(), 0L), now + overloadTicks));
                    sp.playNotifySound(SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 0.35F, 1.85F);
                }
            }
        }
    }

    public static void handleEchoPingRequest(ServerPlayer player, boolean manual) {
        if (!isEchoActiveFor(player)) return;
        ServerLevel level = player.serverLevel();
        long now = level.getServer().getTickCount();

        if (isJammedFor(level, player, now)) {
            if (manual) {
                player.displayClientMessage(Component.translatable("msg.breachable.echo_visor.jammed"), true);
            }
            return;
        }

        if (manual) {
            long cdUntil = PING_COOLDOWN_UNTIL.getOrDefault(player.getUUID(), 0L);
            if (now < cdUntil) return;
            int cdTicks = Math.max(20, Wave8Config.ECHO_VISOR_PING_COOLDOWN_TICKS.get());
            PING_COOLDOWN_UNTIL.put(player.getUUID(), now + cdTicks);

            // Audible sonar ping in world so nearby enemies can hear the Echo operator pinging!
            level.playSound(null, player.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.95F, 1.85F);
            level.playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0F, 1.55F);
        } else {
            if (!Wave8Config.ECHO_VISOR_AUTO_PING_ENABLED.get()) {
                return;
            }
            long autoUntil = AUTO_PING_COOLDOWN_UNTIL.getOrDefault(player.getUUID(), 0L);
            if (now < autoUntil) return;
            int intervalTicks = Math.max(10, Wave8Config.ECHO_VISOR_AUTO_PING_INTERVAL_TICKS.get());
            AUTO_PING_COOLDOWN_UNTIL.put(player.getUUID(), now + Math.max(8, intervalTicks - 4));

            if (Wave8Config.ECHO_VISOR_AUTO_PING_AUDIBLE_TO_ENEMIES.get()) {
                level.playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.55F, 1.65F);
            }
        }

        // Wave 28a Buff: BOTH 3s Auto-Ping & [H] Manual Ping mark stationary/crouching enemies in direct Line-of-Sight!
        sweepLineOfSightEnemies(level, player, now, manual);

        // Also register as a brief acoustic event so an enemy Echo operator hears your ping too!
        if (manual || Wave8Config.ECHO_VISOR_AUTO_PING_AUDIBLE_TO_ENEMIES.get()) {
            String side = MatchManager.getPlayerTeam(player.getUUID());
            if (!"ATK".equals(side) && !"DEF".equals(side)) side = "";
            String scTeam = player.getTeam() != null ? player.getTeam().getName() : "";
            recordSound(new TrackedSound(
                    level.dimension(), player.getX(), player.getY(), player.getZ(),
                    player.getYRot(), player.getBbHeight(), player.isCrouching(),
                    (byte) 3, manual ? 1.35F : 0.95F, player.getUUID(), side, scTeam, now, manual ? 35 : 22
            ));
        }
    }

    /**
     * Wave 28a Echo-Visor Buff: Sonar wave reflects off stationary & crouching enemies in direct Line-of-Sight
     * within the Echo-Ping radius so campers in open sightlines cannot stay invisible to active sonar!
     */
    private static void sweepLineOfSightEnemies(ServerLevel level, ServerPlayer viewer, long now, boolean manual) {
        double radius = Math.max(6.0, Wave8Config.ECHO_VISOR_PING_RADIUS.get());
        double rSq = radius * radius;
        Vec3 eye = viewer.getEyePosition();
        String vSide = resolveSide(viewer);
        String vScoreTeam = viewer.getTeam() != null ? viewer.getTeam().getName() : "";
        int dur = manual ? 52 : 38;

        AABB box = new AABB(eye, eye).inflate(radius);
        for (LivingEntity cand : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (cand == viewer || !cand.isAlive() || cand.isSpectator()) continue;
            if (!(cand instanceof ServerPlayer) && !(cand instanceof SquadMinionEntity)) continue;
            if (isFriendlyToViewer(viewer.getUUID(), vSide, vScoreTeam, cand)) continue;
            if (cand.position().distanceToSqr(viewer.position()) > rSq) continue;

            if (hasDirectVisualLos(level, viewer, eye, cand)) {
                String cSide = resolveSide(cand);
                String cTeam = cand.getTeam() != null ? cand.getTeam().getName() : "";
                recordSound(new TrackedSound(
                        level.dimension(), cand.getX(), cand.getY(), cand.getZ(),
                        cand.getYRot(), cand.getBbHeight(), cand.isCrouching(),
                        (byte) 1, manual ? 1.25F : 1.0F, cand.getUUID(), cSide, cTeam, now, dur
                ));
            }
        }
    }

    private static boolean hasDirectVisualLos(ServerLevel level, ServerPlayer viewer, Vec3 eye, LivingEntity target) {
        Vec3[] points = {
                target.getEyePosition(),
                target.position().add(0.0, target.getBbHeight() * 0.55, 0.0)
        };
        for (Vec3 dest : points) {
            BlockHitResult hit = level.clip(new ClipContext(
                    eye, dest, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, viewer
            ));
            if (hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceToSqr(dest) <= 0.42) {
                return true;
            }
        }
        return false;
    }

    /** Captures server-side entity sounds (gunshots, hits, gadget placements, voices, reloads, footsteps). */
    public static void onEntitySound(PlayLevelSoundEvent.AtEntity event) {
        if (!Wave8Config.ECHO_VISOR_ENABLED.get()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (ACTIVE_RECEIVERS.isEmpty() && ROUND_LOCKED_ECHO.isEmpty()) return;

        Entity ent = event.getEntity();
        if (ent == null || !ent.isAlive()) return;
        Holder<SoundEvent> holder = event.getSound();
        if (holder == null) return;
        ResourceLocation loc = holder.value().getLocation();
        String path = loc.getPath().toLowerCase();
        String ns = loc.getNamespace().toLowerCase();

        // Respect SilentStep for movement sounds
        if (ent instanceof LivingEntity liv && SilentStepManager.isActive(liv) && isMovementSound(ns, path)) {
            return;
        }

        byte cat = classifySound(ns, path, event.getOriginalVolume());
        if (cat < 0) return;

        long now = level.getServer().getTickCount();
        int dur = durationForCategory(cat);
        String side = resolveSide(ent);
        String scTeam = ent.getTeam() != null ? ent.getTeam().getName() : "";
        float yaw = ent.getYRot();
        float h = ent.getBbHeight();
        boolean crouch = ent.isCrouching();

        recordSound(new TrackedSound(
                level.dimension(), ent.getX(), ent.getY(), ent.getZ(),
                yaw, h, crouch, cat, Math.max(0.5F, event.getOriginalVolume()),
                ent.getUUID(), side, scTeam, now, dur
        ));
    }

    /** Captures server-side positional sounds (doors, barricades, breach charges, gunshots fired at pos, explosions). */
    public static void onPositionSound(PlayLevelSoundEvent.AtPosition event) {
        if (!Wave8Config.ECHO_VISOR_ENABLED.get()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (ACTIVE_RECEIVERS.isEmpty() && ROUND_LOCKED_ECHO.isEmpty()) return;

        Holder<SoundEvent> holder = event.getSound();
        if (holder == null) return;
        ResourceLocation loc = holder.value().getLocation();
        String path = loc.getPath().toLowerCase();
        String ns = loc.getNamespace().toLowerCase();

        byte cat = classifySound(ns, path, event.getOriginalVolume());
        if (cat < 0) return;

        Vec3 pos = event.getPosition();
        // Attribute to nearest living entity within 2.5 blocks if available (great for TaCZ/SBW shots & steps!)
        LivingEntity nearest = null;
        double bestDistSq = 6.25;
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator()) continue;
            double dSq = sp.position().distanceToSqr(pos);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                nearest = sp;
            }
        }
        if (nearest != null && SilentStepManager.isActive(nearest) && isMovementSound(ns, path)) {
            return;
        }

        long now = level.getServer().getTickCount();
        int dur = durationForCategory(cat);
        UUID srcId = nearest != null ? nearest.getUUID() : null;
        String side = nearest != null ? resolveSide(nearest) : "";
        String scTeam = (nearest != null && nearest.getTeam() != null) ? nearest.getTeam().getName() : "";
        double sx = nearest != null ? nearest.getX() : pos.x;
        double sy = nearest != null ? nearest.getY() : pos.y;
        double sz = nearest != null ? nearest.getZ() : pos.z;

        recordSound(new TrackedSound(
                level.dimension(), sx, sy, sz,
                nearest != null ? nearest.getYRot() : 0.0F,
                nearest != null ? nearest.getBbHeight() : 1.0F,
                nearest != null && nearest.isCrouching(),
                cat, Math.max(0.5F, event.getOriginalVolume()),
                srcId, side, scTeam, now, dur
        ));
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.ECHO_VISOR_ENABLED.get()) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();
        if (now % 3 != 0) return; // Crisp ~6.7 Hz telemetry sync!

        boolean liveMatch = isLiveMatchRound();
        if (!liveMatch && !ROUND_LOCKED_ECHO.isEmpty()) {
            ROUND_LOCKED_ECHO.clear();
        }

        // 1. Identify all active Echo Visor wearers & lock them in during live match rounds
        List<ServerPlayer> activeViewers = new ArrayList<>();
        Set<UUID> currentIds = new HashSet<>();

        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            if (!sp.isAlive() || sp.isSpectator()) continue;
            if (liveMatch && Wave8Config.ECHO_VISOR_MATCH_ROUND_LOCK.get() && isCarryingOrWearingVisor(sp)) {
                String side = MatchManager.getPlayerTeam(sp.getUUID());
                if (("ATK".equals(side) || "DEF".equals(side)) && ROUND_LOCKED_ECHO.add(sp.getUUID())) {
                    sp.displayClientMessage(Component.translatable("msg.breachable.echo_visor.locked"), true);
                }
            }
            if (isEchoActiveFor(sp)) {
                activeViewers.add(sp);
                currentIds.add(sp.getUUID());
            }
        }

        // Send inactive() packet to anyone who just left Echo Visor mode
        for (UUID prev : new ArrayList<>(ACTIVE_RECEIVERS)) {
            if (!currentIds.contains(prev)) {
                ServerPlayer sp = server.getPlayerList().getPlayer(prev);
                if (sp != null) {
                    PacketDistributor.sendToPlayer(sp, EchoVisorSyncPayload.inactive());
                }
                ACTIVE_RECEIVERS.remove(prev);
            }
        }
        ACTIVE_RECEIVERS.addAll(currentIds);

        if (activeViewers.isEmpty()) {
            if (now % 40 == 0) {
                SOUND_EVENTS.removeIf(s -> now - s.createdTick >= s.maxTicks);
            }
            return;
        }

        // 2. Expire old sound events
        SOUND_EVENTS.removeIf(s -> now - s.createdTick >= s.maxTicks);

        // 3. Server-side movement & active-scanner detection across all dimensions that have an Echo viewer
        Set<ServerLevel> activeLevels = new HashSet<>();
        for (ServerPlayer v : activeViewers) {
            activeLevels.add(v.serverLevel());
        }

        int sprintDur = Math.max(10, Wave8Config.ECHO_VISOR_SPRINT_DURATION_TICKS.get());
        int walkDur = Math.max(8, Wave8Config.ECHO_VISOR_WALK_DURATION_TICKS.get());
        int scannerDur = Math.max(12, Wave8Config.ECHO_VISOR_SCANNER_DURATION_TICKS.get());

        for (ServerLevel level : activeLevels) {
            // Players: detect footsteps, sprinting, jumping & active electronic scanners!
            for (ServerPlayer p : level.players()) {
                if (!p.isAlive() || p.isSpectator()) {
                    LAST_ENTITY_POS.remove(p.getUUID());
                    continue;
                }
                String side = resolveSide(p);
                String scTeam = p.getTeam() != null ? p.getTeam().getName() : "";

                // A. Active electronic scanners (Solid Snake Tactical Radar, Heartbeat Sensor, Target Scanner, Seismic Motion Scanner)
                if (isPulsingAnyScanner(p.getUUID())) {
                    recordSound(new TrackedSound(
                            level.dimension(), p.getX(), p.getY(), p.getZ(),
                            p.getYRot(), p.getBbHeight(), p.isCrouching(),
                            (byte) 3, 1.3F, p.getUUID(), side, scTeam, now, scannerDur
                    ));
                }

                // B. Horizontal movement footsteps (respecting SilentStep and stealth crouching!)
                Vec3 cur = p.position();
                Vec3 prev = LAST_ENTITY_POS.put(p.getUUID(), cur);
                if (prev != null && !SilentStepManager.isActive(p)) {
                    double hDistSq = (cur.x - prev.x) * (cur.x - prev.x) + (cur.z - prev.z) * (cur.z - prev.z);
                    double vDelta = Math.abs(cur.y - prev.y);
                    if (p.isSprinting() && hDistSq > 0.08) {
                        recordSound(new TrackedSound(
                                level.dimension(), cur.x, cur.y, cur.z,
                                p.getYRot(), p.getBbHeight(), false,
                                (byte) 1, 1.15F, p.getUUID(), side, scTeam, now, sprintDur
                        ));
                    } else if (!p.isCrouching() && (hDistSq > 0.035 || vDelta > 0.28)) {
                        recordSound(new TrackedSound(
                                level.dimension(), cur.x, cur.y, cur.z,
                                p.getYRot(), p.getBbHeight(), false,
                                (byte) 2, 0.72F, p.getUUID(), side, scTeam, now, walkDur
                        ));
                    }
                }
            }

            // Match/Squad Bots: detect movement footsteps!
            for (Entity ent : level.getAllEntities()) {
                if (ent instanceof SquadMinionEntity bot && bot.isAlive()) {
                    Vec3 cur = bot.position();
                    Vec3 prev = LAST_ENTITY_POS.put(bot.getUUID(), cur);
                    if (prev != null) {
                        double hDistSq = (cur.x - prev.x) * (cur.x - prev.x) + (cur.z - prev.z) * (cur.z - prev.z);
                        if (hDistSq > 0.04) {
                            String side = resolveSide(bot);
                            String scTeam = bot.getTeam() != null ? bot.getTeam().getName() : "";
                            byte cat = hDistSq > 0.14 ? (byte) 1 : (byte) 2;
                            recordSound(new TrackedSound(
                                    level.dimension(), cur.x, cur.y, cur.z,
                                    bot.getYRot(), bot.getBbHeight(), false,
                                    cat, cat == 1 ? 1.0F : 0.7F, bot.getUUID(), side, scTeam, now,
                                    cat == 1 ? sprintDur : walkDur
                            ));
                        }
                    }
                }
            }
        }

        // 4. Build & send personalized telemetry packet to each active Echo Visor player
        double maxHearingRange = Math.max(12.0, Wave8Config.ECHO_VISOR_HEARING_RANGE.get());
        double maxHearingRangeSq = maxHearingRange * maxHearingRange;
        double gadgetRange = Math.max(10.0, Wave8Config.ECHO_VISOR_GADGET_RANGE.get());
        double gadgetRangeSq = gadgetRange * gadgetRange;
        int pingMaxCd = Math.max(20, Wave8Config.ECHO_VISOR_PING_COOLDOWN_TICKS.get());

        for (ServerPlayer viewer : activeViewers) {
            ServerLevel level = viewer.serverLevel();
            boolean jammed = isJammedFor(level, viewer, now);
            int overloadRem = (int) Math.max(0L, OVERLOAD_UNTIL.getOrDefault(viewer.getUUID(), 0L) - now);
            int pingCdRem = (int) Math.max(0L, PING_COOLDOWN_UNTIL.getOrDefault(viewer.getUUID(), 0L) - now);
            boolean matchLocked = Wave8Config.ECHO_VISOR_MATCH_ROUND_LOCK.get()
                    && liveMatch
                    && ROUND_LOCKED_ECHO.contains(viewer.getUUID());

            String vSide = resolveSide(viewer);
            String vScoreTeam = viewer.getTeam() != null ? viewer.getTeam().getName() : "";

            List<EchoVisorSyncPayload.TeammateEntry> teammates = new ArrayList<>();
            List<EchoVisorSyncPayload.SoundEntry> sounds = new ArrayList<>();

            // Teammate NeuraLink Outlines (suppressed briefly if jammed by Mute/EMP!)
            if (!jammed) {
                for (ServerPlayer other : level.players()) {
                    if (other == viewer || !other.isAlive() || other.isSpectator()) continue;
                    if (isFriendlyToViewer(viewer.getUUID(), vSide, vScoreTeam, other)) {
                        teammates.add(new EchoVisorSyncPayload.TeammateEntry(
                                other.getX(), other.getY(), other.getZ(),
                                other.getYRot(), other.getBbHeight(), other.isCrouching(),
                                other.getGameProfile().getName()
                        ));
                    }
                }
                for (Entity ent : level.getAllEntities()) {
                    if (ent instanceof SquadMinionEntity bot && bot.isAlive()) {
                        if (isFriendlyToViewer(viewer.getUUID(), vSide, vScoreTeam, bot)) {
                            teammates.add(new EchoVisorSyncPayload.TeammateEntry(
                                    bot.getX(), bot.getY(), bot.getZ(),
                                    bot.getYRot(), bot.getBbHeight(), false,
                                    bot.getDisplayName().getString()
                            ));
                        }
                    }
                }

                // Captured dynamic sounds (gunshots, steps, sprints, scanners, explosions)
                Vec3 vPos = viewer.position();
                for (TrackedSound s : SOUND_EVENTS) {
                    if (!s.dimension.equals(level.dimension())) continue;
                    if (s.sourceEntityUuid != null && s.sourceEntityUuid.equals(viewer.getUUID())) continue;
                    // Skip teammate movement/scanner pings (they already have crisp Cyan NeuraLink outlines!)
                    if (s.category != 6 && isFriendlySource(viewer.getUUID(), vSide, vScoreTeam, s.sourceEntityUuid, s.sourceSide, s.sourceScoreTeam)) {
                        continue;
                    }
                    double dSq = vPos.distanceToSqr(s.x, s.y, s.z);
                    if (dSq > maxHearingRangeSq) continue;
                    int age = (int) Math.max(0L, now - s.createdTick);
                    if (age >= s.maxTicks) continue;
                    sounds.add(new EchoVisorSyncPayload.SoundEntry(
                            s.x, s.y, s.z, s.yaw, s.height, s.crouching,
                            s.category, s.intensity, age, s.maxTicks
                    ));
                    if (sounds.size() >= 64) break;
                }

                // Live electronic gadgets & active drones humming in range!
                if (Wave8Config.ECHO_VISOR_HEAR_GADGETS.get()) {
                    collectGadgetAndDroneSounds(level, vPos, gadgetRangeSq, now, sounds);
                }
            }

            PacketDistributor.sendToPlayer(viewer, new EchoVisorSyncPayload(
                    true, matchLocked, jammed, overloadRem, pingCdRem, pingMaxCd, teammates, sounds
            ));
        }
    }

    private static void collectGadgetAndDroneSounds(
            ServerLevel level, Vec3 vPos, double rangeSq, long now, List<EchoVisorSyncPayload.SoundEntry> out
    ) {
        int cycle = (int) (now % 20);
        // 1. Placed block gadgets: Bandit Batteries, Mute Jammers, Surya Gates, Sanity Stations, Entry Traps, Thermite, Breach Charges, Defuser
        for (BlockPos bp : BanditData.get(level).getAllBatteries()) {
            if (out.size() >= 90) return;
            if (!BanditManager.isBatteryDisabled(level, bp, now)) {
                addGadgetPing(vPos, rangeSq, bp.getX() + 0.5, bp.getY() + 0.35, bp.getZ() + 0.5, (byte) 4, 0.9F, cycle, 20, out);
            }
        }
        for (BlockPos bp : MuteData.get(level).getAllJammers()) {
            if (out.size() >= 90) return;
            if (!MuteManager.isJammerDisabled(level, bp, now)) {
                addGadgetPing(vPos, rangeSq, bp.getX() + 0.5, bp.getY() + 0.35, bp.getZ() + 0.5, (byte) 4, 1.0F, cycle, 20, out);
            }
        }
        for (SuryaGateData.GateEntry g : SuryaGateData.get(level).getAll()) {
            if (out.size() >= 90) return;
            BlockPos pp = g.projectorPos();
            addGadgetPing(vPos, rangeSq, pp.getX() + 0.5, pp.getY() + 0.5, pp.getZ() + 0.5, (byte) 4, 0.85F, cycle, 20, out);
        }
        for (SanityStationData.StationEntry st : SanityStationData.get(level).getAll()) {
            if (out.size() >= 90) return;
            BlockPos bp = st.pos;
            addGadgetPing(vPos, rangeSq, bp.getX() + 0.5, bp.getY() + 0.5, bp.getZ() + 0.5, (byte) 4, 0.85F, cycle, 20, out);
        }
        for (OverclockRelayData.RelayEntry rl : OverclockRelayData.get(level).getAll()) {
            if (out.size() >= 90) return;
            if (rl.empDisabledUntilTick <= now) {
                BlockPos bp = rl.pos;
                addGadgetPing(vPos, rangeSq, bp.getX() + 0.5, bp.getY() + 0.65, bp.getZ() + 0.5, (byte) 4, 1.05F, cycle, 20, out);
            }
        }
        for (EntryTrapData.TrapEntry tr : EntryTrapData.get(level).getAllTraps()) {
            if (out.size() >= 90) return;
            if (tr.isArmed()) {
                BlockPos bp = tr.pos();
                addGadgetPing(vPos, rangeSq, bp.getX() + 0.5, bp.getY() + 0.5, bp.getZ() + 0.5, (byte) 4, 0.75F, cycle, 20, out);
            }
        }
        for (ThermiteData.PlacedThermite th : ThermiteData.get(level).getAllCharges()) {
            if (out.size() >= 90) return;
            BlockPos bp = th.matPos();
            addGadgetPing(vPos, rangeSq, bp.getX() + 0.5, bp.getY() + 0.5, bp.getZ() + 0.5, (byte) 4, 1.25F, cycle, 20, out);
        }
        for (BreachChargeData.PlacedCharge bc : BreachChargeData.get(level).getAllCharges()) {
            if (out.size() >= 90) return;
            BlockPos bp = bc.matPos();
            addGadgetPing(vPos, rangeSq, bp.getX() + 0.5, bp.getY() + 0.5, bp.getZ() + 0.5, (byte) 4, 1.1F, cycle, 20, out);
        }
        BlockPos defPos = MatchManager.getPlantedDefuserPos();
        if (defPos != null && out.size() < 90) {
            addGadgetPing(vPos, rangeSq * 2.5, defPos.getX() + 0.5, defPos.getY() + 0.35, defPos.getZ() + 0.5, (byte) 4, 1.45F, cycle, 20, out);
        }

        // 2. Entity gadgets & active drones
        for (Entity ent : level.getAllEntities()) {
            if (out.size() >= 94) return;
            if (!ent.isAlive()) continue;
            if (ent instanceof ElectroClawEntity claw && claw.isActive(now)) {
                addGadgetPing(vPos, rangeSq, ent.getX(), ent.getY() + 0.15, ent.getZ(), (byte) 4, 1.0F, cycle, 20, out);
            } else if (ent instanceof DenariConnectorEntity || ent instanceof SiphonDisruptorEntity || ent instanceof SelmaBreacherEntity) {
                addGadgetPing(vPos, rangeSq, ent.getX(), ent.getY() + 0.25, ent.getZ(), (byte) 4, 0.9F, cycle, 20, out);
            } else if (ent instanceof ReconDroneEntity || ent instanceof DemolitionDroneEntity
                    || ent instanceof OverrideDroneEntity || ent instanceof DeathmarkDroneEntity
                    || ent instanceof TwinShellEntity || ent instanceof PestBotEntity) {
                addGadgetPing(vPos, rangeSq, ent.getX(), ent.getY() + 0.2, ent.getZ(), (byte) 5, 1.0F, cycle, 20, out);
            }
        }
    }

    private static void addGadgetPing(
            Vec3 vPos, double rangeSq, double x, double y, double z,
            byte cat, float intensity, int age, int max, List<EchoVisorSyncPayload.SoundEntry> out
    ) {
        if (vPos.distanceToSqr(x, y, z) <= rangeSq) {
            out.add(new EchoVisorSyncPayload.SoundEntry(x, y, z, 0.0F, 0.45F, false, cat, intensity, age, max));
        }
    }

    private static boolean isPulsingAnyScanner(UUID playerId) {
        return TacticalRadarManager.isPlayerScanning(playerId)
                || PulseSensorManager.isPlayerScanning(playerId)
                || TacticalScannerManager.isPlayerScanning(playerId)
                || MotionScannerManager.isPlayerScanning(playerId);
    }

    private static boolean isJammedFor(ServerLevel level, ServerPlayer player, long now) {
        if (now < EMP_JAMMED_UNTIL.getOrDefault(player.getUUID(), 0L)) return true;
        return MuteManager.isBlockJammed(level, player.blockPosition());
    }

    private static void recordSound(TrackedSound s) {
        // Deduplicate rapid pings from the exact same entity + category so the list stays crisp and lean
        for (int i = SOUND_EVENTS.size() - 1; i >= 0; i--) {
            TrackedSound existing = SOUND_EVENTS.get(i);
            if (existing.dimension.equals(s.dimension) && existing.category == s.category) {
                boolean sameSource = (s.sourceEntityUuid != null && s.sourceEntityUuid.equals(existing.sourceEntityUuid))
                        || (s.sourceEntityUuid == null && existing.sourceEntityUuid == null
                        && Math.abs(existing.x - s.x) < 1.2 && Math.abs(existing.y - s.y) < 1.2 && Math.abs(existing.z - s.z) < 1.2);
                if (sameSource) {
                    SOUND_EVENTS.set(i, s);
                    return;
                }
            }
        }
        if (SOUND_EVENTS.size() >= 120) {
            SOUND_EVENTS.remove(0);
        }
        SOUND_EVENTS.add(s);
    }

    private static boolean isMovementSound(String ns, String path) {
        return ns.contains("footstep") || path.endsWith(".step") || path.contains(".step.")
                || path.contains("fall") || path.contains("swim") || path.contains("splash");
    }

    private static byte classifySound(String ns, String path, float volume) {
        if (path.contains("ambient") || path.contains("music") || path.contains("weather") || path.contains("rain")) {
            return -1;
        }
        if (path.contains("explode") || path.contains("explosion") || path.contains("boom") || path.contains("detonat")) {
            return 6;
        }
        if ("tacz".equals(ns) || "superbwarfare".equals(ns) || "scguns".equals(ns)
                || path.contains("shoot") || path.contains("fire") || path.contains("gun") || path.contains("silence")) {
            if (path.contains("reload") || path.contains("draw") || path.contains("bolt") || path.contains("mag")) {
                return 1;
            }
            return 0;
        }
        if (path.contains("reload") || path.contains("break") || path.contains("door")
                || path.contains("trapdoor") || path.contains("place") || path.contains("anvil")
                || path.contains("glass") || path.contains("wood") || path.contains("hurt")) {
            return 1;
        }
        if (isMovementSound(ns, path)) {
            return volume >= 0.45F ? (byte) 1 : (byte) 2;
        }
        if (volume >= 0.65F) {
            return 1;
        }
        return -1;
    }

    private static int durationForCategory(byte cat) {
        return switch (cat) {
            case 0, 6 -> Math.max(15, Wave8Config.ECHO_VISOR_GUNSHOT_DURATION_TICKS.get());
            case 1 -> Math.max(10, Wave8Config.ECHO_VISOR_SPRINT_DURATION_TICKS.get());
            case 3 -> Math.max(12, Wave8Config.ECHO_VISOR_SCANNER_DURATION_TICKS.get());
            default -> Math.max(8, Wave8Config.ECHO_VISOR_WALK_DURATION_TICKS.get());
        };
    }

    private static String resolveSide(Entity ent) {
        String s = MatchManager.getCombatantTeam(ent.getUUID());
        return ("ATK".equals(s) || "DEF".equals(s)) ? s : "";
    }

    private static boolean isFriendlyToViewer(UUID viewerId, String vSide, String vScoreTeam, LivingEntity other) {
        if (other.getUUID().equals(viewerId)) return true;
        if ("ATK".equals(vSide) || "DEF".equals(vSide)) {
            return vSide.equals(MatchManager.getCombatantTeam(other.getUUID()));
        }
        if (!vScoreTeam.isEmpty() && other.getTeam() != null) {
            return vScoreTeam.equals(other.getTeam().getName());
        }
        return false;
    }

    private static boolean isFriendlySource(
            UUID viewerId, String vSide, String vScoreTeam,
            @Nullable UUID srcId, String srcSide, String srcScoreTeam
    ) {
        if (srcId != null && srcId.equals(viewerId)) return true;
        if ("ATK".equals(vSide) || "DEF".equals(vSide)) {
            return vSide.equals(srcSide);
        }
        if (!vScoreTeam.isEmpty() && !srcScoreTeam.isEmpty()) {
            return vScoreTeam.equals(srcScoreTeam);
        }
        return false;
    }
}
