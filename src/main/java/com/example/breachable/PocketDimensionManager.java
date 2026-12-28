package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * In-map "Pocket Dimension" (Abyssal Rift) encounter:
 * - No dimension change or teleport: hunter & captive stay right inside the live map!
 * - Client-synced player & bot hiding: hunter & captive ONLY see each other; all other players/bots disappear,
 *   and outsiders on the map cannot see the two duelists until the rift ends.
 * - Hunter gets Speed II/III + Resistance I/II + Night Vision + temporary 3D Abyssal Rift Claws (insane attack
 *   speed & high damage) automatically equipped in hand and cleanly swapped back on exit!
 * - Captive gets zero combat/sprint debuffs — only oppressive Darkness + Abyssal Violet Fog visual effects.
 * - Non-participants cannot damage or be damaged by either duelist while the rift is active.
 */
public final class PocketDimensionManager {

    private static final class ActiveRift {
        final ResourceKey<Level> dimension;
        final UUID hunterUuid;
        final UUID captiveUuid;
        final int savedHotbarSlot;
        final ItemStack savedSlotStack;
        final boolean grantedClaws;
        int ticksRemaining;

        ActiveRift(
                ResourceKey<Level> dimension,
                UUID hunterUuid,
                UUID captiveUuid,
                int ticksRemaining,
                int savedHotbarSlot,
                ItemStack savedSlotStack,
                boolean grantedClaws
        ) {
            this.dimension = dimension;
            this.hunterUuid = hunterUuid;
            this.captiveUuid = captiveUuid;
            this.ticksRemaining = ticksRemaining;
            this.savedHotbarSlot = savedHotbarSlot;
            this.savedSlotStack = savedSlotStack;
            this.grantedClaws = grantedClaws;
        }
    }

    private static final Map<UUID, ActiveRift> ACTIVE_BY_HUNTER = new HashMap<>();
    private static final Map<UUID, UUID> CAPTIVE_TO_HUNTER = new HashMap<>();
    private static final Map<UUID, Long> COOLDOWN_UNTIL_TICK = new HashMap<>();

    private PocketDimensionManager() {}

    public static void clearStates() {
        ACTIVE_BY_HUNTER.clear();
        CAPTIVE_TO_HUNTER.clear();
        COOLDOWN_UNTIL_TICK.clear();
    }

    public static void clearLevel(ServerLevel level) {
        boolean changed = false;
        ResourceKey<Level> dim = level.dimension();
        Iterator<Map.Entry<UUID, ActiveRift>> it = ACTIVE_BY_HUNTER.entrySet().iterator();
        while (it.hasNext()) {
            ActiveRift rift = it.next().getValue();
            if (rift.dimension.equals(dim)) {
                ServerPlayer hunter = level.getServer().getPlayerList().getPlayer(rift.hunterUuid);
                ServerPlayer captive = level.getServer().getPlayerList().getPlayer(rift.captiveUuid);
                cleanupAndRestore(hunter, captive, rift);
                CAPTIVE_TO_HUNTER.remove(rift.captiveUuid);
                it.remove();
                changed = true;
            }
        }
        for (ServerPlayer sp : level.players()) {
            COOLDOWN_UNTIL_TICK.remove(sp.getUUID());
            if (!sp.getAbilities().instabuild) {
                stripClaws(sp);
            }
        }
        if (changed) {
            GadgetLaserSyncPayload.broadcastLevel(level);
        }
    }

    /** Plays an audible claw slash whoosh to nearby players (including the captive) when swinging at blocks. */
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!event.getEntity().getMainHandItem().is(Breachable.POCKET_CLAWS_ITEM.get())) return;

        float pitch = 1.48F + level.random.nextFloat() * 0.28F;
        Vec3 pos = event.getEntity().position();
        if (!playSoundToRiftPair(level, event.getEntity().getUUID(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, pos.x, pos.y, pos.z, 0.75F, pitch)) {
            level.playSound(null, event.getEntity().blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.75F, pitch);
        }
        if (!playSoundToRiftPair(level, event.getEntity().getUUID(), SoundEvents.PHANTOM_FLAP, SoundSource.PLAYERS, pos.x, pos.y, pos.z, 0.45F, 1.68F)) {
            level.playSound(null, event.getEntity().blockPosition(), SoundEvents.PHANTOM_FLAP, SoundSource.PLAYERS, 0.45F, 1.68F);
        }
    }

    /**
     * Sends particles ONLY to the hunter & captive if participantUuid is inside a Pocket Dimension.
     * Returns true if handled privately, false if the player is outside any Pocket Dimension.
     */
    public static boolean sendParticlesToRiftPair(
            ServerLevel level,
            UUID participantUuid,
            ParticleOptions type,
            double x, double y, double z,
            int count, double dx, double dy, double dz, double speed
    ) {
        ActiveRift rift = getRiftFor(participantUuid);
        if (rift == null) return false;
        ServerPlayer hunter = level.getServer().getPlayerList().getPlayer(rift.hunterUuid);
        ServerPlayer captive = level.getServer().getPlayerList().getPlayer(rift.captiveUuid);
        if (hunter != null) level.sendParticles(hunter, type, true, x, y, z, count, dx, dy, dz, speed);
        if (captive != null) level.sendParticles(captive, type, true, x, y, z, count, dx, dy, dz, speed);
        return true;
    }

    /**
     * Plays a 3D positional sound ONLY to the hunter & captive if participantUuid is inside a Pocket Dimension.
     * Returns true if handled privately, false if outside any Pocket Dimension.
     */
    public static boolean playSoundToRiftPair(
            ServerLevel level,
            UUID participantUuid,
            SoundEvent sound,
            SoundSource source,
            double x, double y, double z,
            float volume, float pitch
    ) {
        ActiveRift rift = getRiftFor(participantUuid);
        if (rift == null) return false;
        ServerPlayer hunter = level.getServer().getPlayerList().getPlayer(rift.hunterUuid);
        ServerPlayer captive = level.getServer().getPlayerList().getPlayer(rift.captiveUuid);
        var holder = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound);
        long seed = level.getRandom().nextLong();
        if (hunter != null) {
            hunter.connection.send(new ClientboundSoundPacket(holder, source, x, y, z, volume, pitch, seed));
        }
        if (captive != null) {
            captive.connection.send(new ClientboundSoundPacket(holder, source, x, y, z, volume, pitch, seed));
        }
        return true;
    }

    private static ActiveRift getRiftFor(UUID playerUuid) {
        ActiveRift asHunter = ACTIVE_BY_HUNTER.get(playerUuid);
        if (asHunter != null) return asHunter;
        UUID hunterId = CAPTIVE_TO_HUNTER.get(playerUuid);
        return hunterId != null ? ACTIVE_BY_HUNTER.get(hunterId) : null;
    }

    public static boolean isInPocketDimension(UUID playerUuid) {
        return ACTIVE_BY_HUNTER.containsKey(playerUuid) || CAPTIVE_TO_HUNTER.containsKey(playerUuid);
    }

    public static boolean isActiveHunter(UUID playerUuid) {
        return ACTIVE_BY_HUNTER.containsKey(playerUuid);
    }

    public static List<GadgetLaserSyncPayload.PocketRiftEntry> buildSyncList(ServerLevel level) {
        if (ACTIVE_BY_HUNTER.isEmpty()) return List.of();
        List<GadgetLaserSyncPayload.PocketRiftEntry> out = new ArrayList<>();
        ResourceKey<Level> dim = level.dimension();
        for (ActiveRift rift : ACTIVE_BY_HUNTER.values()) {
            if (rift.dimension.equals(dim)) {
                out.add(new GadgetLaserSyncPayload.PocketRiftEntry(rift.hunterUuid, rift.captiveUuid));
            }
        }
        return out;
    }

    public static boolean tryPullTarget(ServerLevel level, ServerPlayer hunter) {
        if (!Wave8Config.POCKET_ENABLED.get()) return false;
        if (isInPocketDimension(hunter.getUUID())) {
            hunter.displayClientMessage(Component.translatable("msg.breachable.pocket_already_active"), true);
            return false;
        }

        long now = level.getServer().getTickCount();
        long cdUntil = COOLDOWN_UNTIL_TICK.getOrDefault(hunter.getUUID(), 0L);
        if (now < cdUntil) {
            int secs = Math.max(1, (int) Math.ceil((cdUntil - now) / 20.0));
            hunter.displayClientMessage(Component.translatable("msg.breachable.pocket_cooldown", secs), true);
            return false;
        }

        double range = Wave8Config.POCKET_RANGE_BLOCKS.get();
        Vec3 eye = hunter.getEyePosition();
        Vec3 look = hunter.getLookAngle().normalize();
        Vec3 end = eye.add(look.scale(range));

        // Respect walls so you cannot pull someone blindly through solid concrete
        BlockHitResult wallHit = level.clip(new ClipContext(
                eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, hunter
        ));
        double maxDist = (wallHit.getType() == HitResult.Type.BLOCK)
                ? eye.distanceTo(wallHit.getLocation())
                : range;
        Vec3 clampedEnd = eye.add(look.scale(maxDist));

        ServerPlayer target = null;
        double bestDist = maxDist + 0.35;

        for (ServerPlayer candidate : level.players()) {
            if (candidate == hunter || !candidate.isAlive() || candidate.isSpectator()) continue;
            if (isInPocketDimension(candidate.getUUID())) continue;
            if (isSameTeam(hunter, candidate)) continue;

            var hitOpt = candidate.getBoundingBox().inflate(0.35).clip(eye, clampedEnd);
            if (hitOpt.isPresent()) {
                double d = eye.distanceTo(hitOpt.get());
                if (d < bestDist) {
                    bestDist = d;
                    target = candidate;
                }
            }
        }

        if (target == null) {
            hunter.displayClientMessage(Component.translatable("msg.breachable.pocket_no_target"), true);
            return false;
        }

        int duration = Wave8Config.POCKET_DURATION_TICKS.get();
        int cooldown = Wave8Config.POCKET_COOLDOWN_TICKS.get();
        COOLDOWN_UNTIL_TICK.put(hunter.getUUID(), now + cooldown);
        hunter.getCooldowns().addCooldown(Breachable.POCKET_RIFT_ITEM.get(), cooldown);

        // Save hunter's current hotbar slot item & equip the 3D Abyssal Rift Claws!
        boolean grantClaws = Wave8Config.POCKET_CLAWS_ENABLED.get();
        int savedSlot = hunter.getInventory().selected;
        ItemStack savedStack = ItemStack.EMPTY;
        if (grantClaws) {
            savedStack = hunter.getInventory().getItem(savedSlot).copy();
            hunter.getInventory().setItem(savedSlot, new ItemStack(Breachable.POCKET_CLAWS_ITEM.get()));
            hunter.inventoryMenu.broadcastChanges();
        }

        ActiveRift rift = new ActiveRift(
                level.dimension(), hunter.getUUID(), target.getUUID(), duration,
                savedSlot, savedStack, grantClaws
        );
        ACTIVE_BY_HUNTER.put(hunter.getUUID(), rift);
        CAPTIVE_TO_HUNTER.put(target.getUUID(), hunter.getUUID());

        spawnPrivateRiftBurst(level, hunter, target, hunter.position());
        spawnPrivateRiftBurst(level, hunter, target, target.position());

        playSoundToRiftPair(level, hunter.getUUID(), SoundEvents.WARDEN_ROAR, SoundSource.PLAYERS, target.getX(), target.getY(), target.getZ(), 1.0f, 0.55f);
        playSoundToRiftPair(level, hunter.getUUID(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, hunter.getX(), hunter.getY(), hunter.getZ(), 0.95f, 0.5f);

        hunter.displayClientMessage(Component.translatable("msg.breachable.pocket_hunter_start", target.getName().getString()), true);
        target.displayClientMessage(Component.translatable("msg.breachable.pocket_captive_start"), true);

        GadgetLaserSyncPayload.broadcastLevel(level);
        return true;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        long tick = event.getServer().getTickCount();

        // Safety sweep every 1s: ensure non-creative players outside a Pocket Dimension never keep temporary claws
        if (tick % 20 == 0) {
            for (ServerPlayer sp : event.getServer().getPlayerList().getPlayers()) {
                if (!sp.getAbilities().instabuild && !isActiveHunter(sp.getUUID())) {
                    stripClaws(sp);
                }
            }
        }

        if (ACTIVE_BY_HUNTER.isEmpty()) return;

        int speedAmp = Wave8Config.POCKET_HUNTER_SPEED_AMPLIFIER.get();
        int resAmp = Wave8Config.POCKET_HUNTER_RESISTANCE_AMPLIFIER.get();
        boolean muteEscape = Wave8Config.POCKET_ALLOW_MUTE_CANCEL.get();
        Set<ServerLevel> dirtyLevels = new HashSet<>();

        Iterator<Map.Entry<UUID, ActiveRift>> it = ACTIVE_BY_HUNTER.entrySet().iterator();
        while (it.hasNext()) {
            ActiveRift rift = it.next().getValue();
            ServerLevel level = event.getServer().getLevel(rift.dimension);
            if (level == null) {
                CAPTIVE_TO_HUNTER.remove(rift.captiveUuid);
                it.remove();
                continue;
            }

            ServerPlayer hunter = level.getServer().getPlayerList().getPlayer(rift.hunterUuid);
            ServerPlayer captive = level.getServer().getPlayerList().getPlayer(rift.captiveUuid);

            if (hunter == null || !hunter.isAlive() || captive == null || !captive.isAlive()
                    || !hunter.serverLevel().dimension().equals(rift.dimension)
                    || !captive.serverLevel().dimension().equals(rift.dimension)) {
                cleanupAndRestore(hunter, captive, rift);
                CAPTIVE_TO_HUNTER.remove(rift.captiveUuid);
                it.remove();
                dirtyLevels.add(level);
                continue;
            }

            // Optional tactical counter: standing right inside an active RF Signal Jammer breaks the tether
            if (muteEscape && isNearMuteJammer(level, captive.blockPosition())) {
                cleanupAndRestore(hunter, captive, rift);
                spawnPrivateRiftBurst(level, hunter, captive, captive.position());
                CAPTIVE_TO_HUNTER.remove(rift.captiveUuid);
                it.remove();
                dirtyLevels.add(level);
                captive.displayClientMessage(Component.translatable("msg.breachable.pocket_escaped_jammer"), true);
                hunter.displayClientMessage(Component.translatable("msg.breachable.pocket_broken_jammer"), true);
                continue;
            }

            rift.ticksRemaining--;
            if (rift.ticksRemaining <= 0) {
                // Time expired -> captive survives right where they currently are in the map!
                cleanupAndRestore(hunter, captive, rift);
                spawnPrivateRiftBurst(level, hunter, captive, captive.position());
                spawnPrivateRiftBurst(level, hunter, captive, hunter.position());
                playSoundToRiftPair(level, hunter.getUUID(), SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, captive.getX(), captive.getY(), captive.getZ(), 0.9f, 1.15f);
                captive.displayClientMessage(Component.translatable("msg.breachable.pocket_survived"), true);
                hunter.displayClientMessage(Component.translatable("msg.breachable.pocket_expired"), true);
                CAPTIVE_TO_HUNTER.remove(rift.captiveUuid);
                it.remove();
                dirtyLevels.add(level);
                continue;
            }

            // Hunter buffs: Speed II/III + Resistance I/II + Night Vision
            hunter.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 12, speedAmp, false, false, true));
            hunter.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 12, resAmp, false, false, true));
            hunter.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 220, 0, false, false, false));

            // Captive: ZERO combat/sprint debuffs — only pure visual Darkness + client abyssal fog
            captive.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 35, 0, false, false, true));

            // Send ongoing Pocket Dimension particles ONLY to hunter & captive so outsiders cannot track them!
            if (rift.ticksRemaining % 2 == 0) {
                Vec3 cPos = captive.position().add(0, 1.0, 0);
                Vec3 hPos = hunter.position().add(0, 1.0, 0);
                sendPrivateParticles(level, hunter, captive, ParticleTypes.SCULK_SOUL, cPos.x, cPos.y, cPos.z, 3, 0.45, 0.65, 0.45, 0.02);
                sendPrivateParticles(level, hunter, captive, ParticleTypes.LARGE_SMOKE, cPos.x, cPos.y, cPos.z, 3, 0.55, 0.60, 0.55, 0.01);
                sendPrivateParticles(level, hunter, captive, ParticleTypes.PORTAL, cPos.x, cPos.y, cPos.z, 6, 0.50, 0.70, 0.50, 0.15);

                sendPrivateParticles(level, hunter, captive, ParticleTypes.SMOKE, hPos.x, hPos.y, hPos.z, 3, 0.35, 0.55, 0.35, 0.01);
                sendPrivateParticles(level, hunter, captive, ParticleTypes.SOUL, hPos.x, hPos.y, hPos.z, 1, 0.30, 0.50, 0.30, 0.02);
            }

            if (rift.ticksRemaining % 10 == 0) {
                int secsLeft = Math.max(1, (int) Math.ceil(rift.ticksRemaining / 20.0));
                captive.displayClientMessage(Component.translatable("hud.breachable.pocket.captive", secsLeft), true);
                hunter.displayClientMessage(Component.translatable("hud.breachable.pocket.hunter", captive.getName().getString(), secsLeft), true);
            }
        }

        for (ServerLevel dirty : dirtyLevels) {
            GadgetLaserSyncPayload.broadcastLevel(dirty);
        }
    }

    /** Prevents players from dropping temporary Rift Claws into the world. */
    public static void onItemToss(ItemTossEvent event) {
        ItemStack stack = event.getEntity().getItem();
        if (!stack.is(Breachable.POCKET_CLAWS_ITEM.get())) return;
        if (event.getPlayer().getAbilities().instabuild) return;

        event.setCanceled(true);
        if (isActiveHunter(event.getPlayer().getUUID())) {
            event.getPlayer().getInventory().add(stack.copy());
        }
    }

    /**
     * 1. Isolates the 1v1 inside the Pocket Dimension so outside players cannot third-party either duelist.
     * 2. Applies exact Wave8Config claw damage whenever an attacker slashes with Rift Claws.
     */
    public static void onPlayerDamaged(LivingDamageEvent.Pre event) {
        LivingEntity attackerEntity = event.getSource().getEntity() instanceof LivingEntity le ? le : null;

        if (event.getEntity() instanceof ServerPlayer victim) {
            UUID victimId = victim.getUUID();
            boolean victimInRift = isInPocketDimension(victimId);
            UUID attackerId = attackerEntity != null ? attackerEntity.getUUID() : null;
            boolean attackerInRift = attackerId != null && isInPocketDimension(attackerId);

            if (victimInRift || attackerInRift) {
                boolean validPair = false;
                if (victimInRift && attackerInRift) {
                    UUID pairedHunterOfVictim = CAPTIVE_TO_HUNTER.get(victimId);
                    ActiveRift riftAsHunter = ACTIVE_BY_HUNTER.get(victimId);
                    validPair = (pairedHunterOfVictim != null && pairedHunterOfVictim.equals(attackerId))
                            || (riftAsHunter != null && riftAsHunter.captiveUuid.equals(attackerId));
                }
                if (!validPair) {
                    event.setNewDamage(0.0F);
                    return;
                }
            }
        }

        // Apply live-configurable Abyssal Rift Claws melee damage
        if (attackerEntity != null
                && attackerEntity.getMainHandItem().is(Breachable.POCKET_CLAWS_ITEM.get())
                && event.getSource().getDirectEntity() == attackerEntity
                && event.getNewDamage() > 0.0F) {
            event.setNewDamage(Wave8Config.POCKET_CLAWS_DAMAGE.get().floatValue());
        }
    }

    public static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer dead)) return;
        UUID id = dead.getUUID();
        ServerLevel level = dead.serverLevel();

        ActiveRift asHunter = ACTIVE_BY_HUNTER.remove(id);
        if (asHunter != null) {
            CAPTIVE_TO_HUNTER.remove(asHunter.captiveUuid);
            ServerPlayer captive = level.getServer().getPlayerList().getPlayer(asHunter.captiveUuid);
            cleanupAndRestore(dead, captive, asHunter);
            if (captive != null) spawnPrivateRiftBurst(level, dead, captive, captive.position());
            GadgetLaserSyncPayload.broadcastLevel(level);
            return;
        }

        UUID hunterId = CAPTIVE_TO_HUNTER.remove(id);
        if (hunterId != null) {
            ActiveRift rift = ACTIVE_BY_HUNTER.remove(hunterId);
            ServerPlayer hunter = level.getServer().getPlayerList().getPlayer(hunterId);
            cleanupAndRestore(hunter, dead, rift);
            if (hunter != null) {
                spawnPrivateRiftBurst(level, hunter, dead, hunter.position());
                hunter.displayClientMessage(Component.translatable("msg.breachable.pocket_claim", dead.getName().getString()), true);
                level.playSound(null, hunter.blockPosition(), SoundEvents.SCULK_SHRIEKER_SHRIEK, SoundSource.PLAYERS, 0.8f, 0.7f);
            }
            GadgetLaserSyncPayload.broadcastLevel(level);
        }
    }

    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            if (!sp.getAbilities().instabuild && !isActiveHunter(sp.getUUID())) {
                stripClaws(sp);
            }
            GadgetLaserSyncPayload.sendFullSync(sp.serverLevel(), sp);
        }
    }

    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            GadgetLaserSyncPayload.sendFullSync(sp.serverLevel(), sp);
        }
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer leaving)) return;
        UUID id = leaving.getUUID();
        ServerLevel level = leaving.serverLevel();
        boolean changed = false;

        ActiveRift asHunter = ACTIVE_BY_HUNTER.remove(id);
        if (asHunter != null) {
            CAPTIVE_TO_HUNTER.remove(asHunter.captiveUuid);
            ServerPlayer captive = level.getServer().getPlayerList().getPlayer(asHunter.captiveUuid);
            cleanupAndRestore(leaving, captive, asHunter);
            changed = true;
        }
        UUID hunterId = CAPTIVE_TO_HUNTER.remove(id);
        if (hunterId != null) {
            ActiveRift rift = ACTIVE_BY_HUNTER.remove(hunterId);
            ServerPlayer hunter = level.getServer().getPlayerList().getPlayer(hunterId);
            cleanupAndRestore(hunter, null, rift);
            changed = true;
        }
        if (changed) {
            GadgetLaserSyncPayload.broadcastLevel(level);
        }
    }

    private static void cleanupAndRestore(ServerPlayer hunter, ServerPlayer captive, ActiveRift rift) {
        if (hunter != null) {
            hunter.removeEffect(MobEffects.MOVEMENT_SPEED);
            hunter.removeEffect(MobEffects.DAMAGE_RESISTANCE);
            hunter.removeEffect(MobEffects.NIGHT_VISION);
            if (rift != null && rift.grantedClaws) {
                restoreHunterClaws(hunter, rift);
            }
        }
        if (captive != null) {
            captive.removeEffect(MobEffects.DARKNESS);
        }
    }

    private static void restoreHunterClaws(ServerPlayer hunter, ActiveRift rift) {
        stripClaws(hunter);
        if (!rift.savedSlotStack.isEmpty()) {
            Inventory inv = hunter.getInventory();
            int slot = rift.savedHotbarSlot;
            if (slot >= 0 && slot < 9 && inv.getItem(slot).isEmpty()) {
                inv.setItem(slot, rift.savedSlotStack.copy());
            } else if (!inv.add(rift.savedSlotStack.copy())) {
                hunter.drop(rift.savedSlotStack.copy(), false);
            }
        }
        hunter.inventoryMenu.broadcastChanges();
    }

    private static void stripClaws(ServerPlayer player) {
        Inventory inv = player.getInventory();
        boolean changed = false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).is(Breachable.POCKET_CLAWS_ITEM.get())) {
                inv.setItem(i, ItemStack.EMPTY);
                changed = true;
            }
        }
        if (changed) {
            player.inventoryMenu.broadcastChanges();
        }
    }

    private static void sendPrivateParticles(
            ServerLevel level, ServerPlayer a, ServerPlayer b,
            ParticleOptions type, double x, double y, double z,
            int count, double dx, double dy, double dz, double speed
    ) {
        level.sendParticles(a, type, true, x, y, z, count, dx, dy, dz, speed);
        level.sendParticles(b, type, true, x, y, z, count, dx, dy, dz, speed);
    }

    private static void spawnPrivateRiftBurst(ServerLevel level, ServerPlayer a, ServerPlayer b, Vec3 pos) {
        if (a != null) {
            level.sendParticles(a, ParticleTypes.SCULK_SOUL, true, pos.x, pos.y + 1.0, pos.z, 18, 0.55, 0.85, 0.55, 0.05);
            level.sendParticles(a, ParticleTypes.PORTAL, true, pos.x, pos.y + 1.0, pos.z, 28, 0.65, 0.95, 0.65, 0.25);
            level.sendParticles(a, ParticleTypes.LARGE_SMOKE, true, pos.x, pos.y + 0.8, pos.z, 12, 0.5, 0.6, 0.5, 0.02);
        }
        if (b != null) {
            level.sendParticles(b, ParticleTypes.SCULK_SOUL, true, pos.x, pos.y + 1.0, pos.z, 18, 0.55, 0.85, 0.55, 0.05);
            level.sendParticles(b, ParticleTypes.PORTAL, true, pos.x, pos.y + 1.0, pos.z, 28, 0.65, 0.95, 0.65, 0.25);
            level.sendParticles(b, ParticleTypes.LARGE_SMOKE, true, pos.x, pos.y + 0.8, pos.z, 12, 0.5, 0.6, 0.5, 0.02);
        }
    }

    private static boolean isNearMuteJammer(ServerLevel level, BlockPos center) {
        MuteData muteData = MuteData.get(level);
        int radius = 2;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (muteData.isJammer(center.offset(dx, dy, dz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isSameTeam(ServerPlayer a, ServerPlayer b) {
        return a.getTeam() != null && b.getTeam() != null && a.getTeam().isAlliedTo(b.getTeam());
    }
}
