package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Server manager for active recon drones and camera piloting sessions. */
public final class DroneManager {
    private static final Map<UUID, Integer> ACTIVE_PILOTS = new HashMap<>();

    private DroneManager() {}

    @Nullable
    public static ReconDroneEntity deployDrone(ServerLevel level, ServerPlayer player) {
        // Enforce per-player drone cap by retiring oldest
        int maxPerPlayer = BreachConfig.DRONE_MAX_PER_PLAYER.get();
        List<ReconDroneEntity> owned = getOwnedDrones(level, player.getUUID());
        while (owned.size() >= maxPerPlayer && !owned.isEmpty()) {
            ReconDroneEntity oldest = owned.remove(0);
            onDroneRemoved(level, oldest, false);
            oldest.discard();
        }

        ReconDroneEntity drone = Breachable.RECON_DRONE_ENTITY.get().create(level);
        if (drone == null) return null;

        Vec3 look = player.getLookAngle();
        Vec3 spawnPos = player.getEyePosition().add(look.scale(0.65)).subtract(0, 0.25, 0);
        drone.moveTo(spawnPos.x, spawnPos.y, spawnPos.z, player.getYRot(), Math.max(-25.0f, Math.min(25.0f, player.getXRot())));
        drone.setYHeadRot(player.getYRot());
        drone.configureOwner(player);

        double throwSpeed = BreachConfig.DRONE_THROW_VELOCITY.get();
        drone.setDeltaMovement(look.scale(throwSpeed).add(0, 0.14, 0));

        level.addFreshEntity(drone);

        if (BreachConfig.DRONE_AUTO_CONNECT_ON_THROW.get()) {
            startPiloting(level, player, drone);
        } else {
            player.displayClientMessage(Component.translatable("msg.breachable.drone_deployed"), true);
        }

        return drone;
    }

    @Nullable
    public static DemolitionDroneEntity deployDemoDrone(ServerLevel level, ServerPlayer player) {
        DemolitionDroneEntity drone = Breachable.DEMO_DRONE_ENTITY.get().create(level);
        if (drone == null) return null;

        Vec3 look = player.getLookAngle();
        Vec3 spawnPos = player.getEyePosition().add(look.scale(0.65)).subtract(0, 0.25, 0);
        drone.moveTo(spawnPos.x, spawnPos.y, spawnPos.z, player.getYRot(), Math.max(-25.0f, Math.min(25.0f, player.getXRot())));
        drone.setYHeadRot(player.getYRot());
        drone.configureOwner(player);

        double throwSpeed = BreachConfig.DRONE_THROW_VELOCITY.get();
        drone.setDeltaMovement(look.scale(throwSpeed).add(0, 0.12, 0));

        level.addFreshEntity(drone);
        startPiloting(level, player, drone);
        return drone;
    }

    @Nullable
    public static OverrideDroneEntity deployOverrideDrone(ServerLevel level, ServerPlayer player) {
        int maxPerPlayer = Math.max(1, Wave8Config.OVERRIDE_DRONE_MAX_PER_PLAYER.get());
        List<OverrideDroneEntity> owned = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof OverrideDroneEntity od && od.isAlive() && player.getUUID().equals(od.getOwnerUuid())) {
                owned.add(od);
            }
        }
        owned.sort(Comparator.comparingInt(Entity::getId));
        while (owned.size() >= maxPerPlayer && !owned.isEmpty()) {
            OverrideDroneEntity oldest = owned.remove(0);
            onDroneRemoved(level, oldest, false);
            oldest.discard();
        }

        OverrideDroneEntity drone = Breachable.OVERRIDE_DRONE_ENTITY.get().create(level);
        if (drone == null) return null;

        Vec3 look = player.getLookAngle();
        Vec3 spawnPos = player.getEyePosition().add(look.scale(0.65)).subtract(0, 0.25, 0);
        drone.moveTo(spawnPos.x, spawnPos.y, spawnPos.z, player.getYRot(), Math.max(-25.0f, Math.min(25.0f, player.getXRot())));
        drone.setYHeadRot(player.getYRot());
        drone.configureOwner(player);

        double throwSpeed = BreachConfig.DRONE_THROW_VELOCITY.get();
        drone.setDeltaMovement(look.scale(throwSpeed).add(0, 0.12, 0));

        level.addFreshEntity(drone);
        startPiloting(level, player, drone);
        return drone;
    }

    @Nullable
    public static HoloDecoyEntity deployHoloDecoy(ServerLevel level, ServerPlayer player) {
        List<HoloDecoyEntity> oldDecoys = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof HoloDecoyEntity old && old.isAlive() && player.getUUID().equals(old.getOwnerUuid())) {
                oldDecoys.add(old);
            }
        }
        for (HoloDecoyEntity old : oldDecoys) {
            old.dissolveSafely(level);
        }

        HoloDecoyEntity decoy = Breachable.HOLO_DECOY_ENTITY.get().create(level);
        if (decoy == null) return null;

        Vec3 horizLook = Vec3.directionFromRotation(0.0f, player.getYRot()).normalize();
        Vec3 spawnPos = player.position();
        for (double dist : new double[]{0.90, 0.65, 0.40}) {
            Vec3 candidate = player.position().add(horizLook.scale(dist));
            net.minecraft.world.phys.AABB testBox = decoy.getType().getDimensions().makeBoundingBox(candidate);
            boolean clearPath = level.clip(new net.minecraft.world.level.ClipContext(
                    player.getEyePosition(),
                    candidate.add(0.0, 1.0, 0.0),
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE,
                    player
            )).getType() == net.minecraft.world.phys.HitResult.Type.MISS;
            if (clearPath && level.noCollision(decoy, testBox)) {
                spawnPos = candidate;
                break;
            }
        }

        decoy.moveTo(spawnPos.x, spawnPos.y, spawnPos.z, player.getYRot(), player.getXRot());
        decoy.setYHeadRot(player.getYRot());
        decoy.yBodyRot = player.getYRot();
        decoy.initializeFromOwner(player);

        level.addFreshEntity(decoy);
        startPiloting(level, player, decoy);
        player.displayClientMessage(Component.translatable("msg.breachable.holo_deployed"), true);
        return decoy;
    }

    public static void connectOrCycleDrone(ServerLevel level, ServerPlayer player) {
        List<ReconDroneEntity> available = getAccessibleDrones(level, player);
        if (available.isEmpty()) {
            player.displayClientMessage(Component.translatable("msg.breachable.drone_none"), true);
            return;
        }

        Integer currentId = ACTIVE_PILOTS.get(player.getUUID());
        int nextIdx = 0;
        if (currentId != null) {
            for (int i = 0; i < available.size(); i++) {
                if (available.get(i).getId() == currentId) {
                    nextIdx = (i + 1) % available.size();
                    break;
                }
            }
        }

        ReconDroneEntity target = available.get(nextIdx);
        startPiloting(level, player, target);
    }

    public static void startPiloting(ServerLevel level, ServerPlayer player, ReconDroneEntity drone) {
        Integer prevId = ACTIVE_PILOTS.put(player.getUUID(), drone.getId());
        if (prevId != null && prevId != drone.getId()) {
            Entity prev = level.getEntity(prevId);
            if (prev instanceof ReconDroneEntity prevDrone) {
                prevDrone.setCameraActive(isAnyonePiloting(prevId));
            }
        }

        drone.setCameraActive(true);
        player.playNotifySound(SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.PLAYERS, 0.45f, 1.65f);
        syncSessionToPlayer(level, player, drone);
        broadcastActivePilots(level.getServer());
    }

    public static void stopPiloting(ServerLevel level, ServerPlayer player, @Nullable Component reasonMessage) {
        Integer droneId = ACTIVE_PILOTS.remove(player.getUUID());
        if (droneId != null) {
            Entity e = level.getEntity(droneId);
            if (e instanceof HoloDecoyEntity decoy && decoy.isAlive()) {
                decoy.dissolveSafely(level);
            } else if (e instanceof ReconDroneEntity drone) {
                drone.setCameraActive(isAnyonePiloting(droneId));
            }
        }

        PacketDistributor.sendToPlayer(player, new DroneSessionPayload(false, -1, false, 1.0f, 1.0f, 0, 0));
        if (reasonMessage != null) {
            player.displayClientMessage(reasonMessage, true);
        }
        broadcastActivePilots(level.getServer());
    }

    public static void handleControlInput(ServerPlayer player, DroneControlPayload payload) {
        ServerLevel level = player.serverLevel();

        if (payload.exit()) {
            stopPiloting(level, player, Component.translatable("msg.breachable.drone_disconnected"));
            return;
        }

        Integer activeId = ACTIVE_PILOTS.get(player.getUUID());
        if (activeId == null || activeId != payload.droneEntityId()) {
            PacketDistributor.sendToPlayer(player, new DroneSessionPayload(false, -1, false, 1.0f, 1.0f, 0, 0));
            return;
        }

        Entity e = level.getEntity(activeId);
        if (!(e instanceof ReconDroneEntity drone) || !drone.isAlive() || !drone.canPlayerPilot(player)) {
            stopPiloting(level, player, Component.translatable("msg.breachable.drone_signal_lost"));
            return;
        }

        if (payload.cycleNext()) {
            boolean canCycle = !(drone instanceof HoloDecoyEntity)
                    && (!(drone instanceof DemolitionDroneEntity) || drone.isHacked());
            if (canCycle) {
                connectOrCycleDrone(level, player);
            }
            return;
        }

        drone.applyControlInput(payload.forward(), payload.strafe(), payload.yaw(), payload.pitch(), payload.jump());
        if (payload.scan()) {
            drone.triggerScan(player);
        }
    }

    public static void disconnectAllPilotsOfDrone(ServerLevel level, ReconDroneEntity drone, @Nullable Component reason) {
        int id = drone.getId();
        List<UUID> affected = new ArrayList<>();
        for (Map.Entry<UUID, Integer> entry : ACTIVE_PILOTS.entrySet()) {
            if (entry.getValue() == id) {
                affected.add(entry.getKey());
            }
        }
        if (affected.isEmpty()) return;
        for (UUID uuid : affected) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(uuid);
            ACTIVE_PILOTS.remove(uuid);
            if (player != null) {
                PacketDistributor.sendToPlayer(player, new DroneSessionPayload(false, -1, false, 1.0f, 1.0f, 0, 0));
                if (reason != null) {
                    player.displayClientMessage(reason, true);
                }
                player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.85f, 0.5f);
            }
        }
        drone.setCameraActive(false);
        broadcastActivePilots(level.getServer());
    }

    public static void onDroneRemoved(ServerLevel level, ReconDroneEntity drone, boolean destroyed) {
        int id = drone.getId();
        List<UUID> affected = new ArrayList<>();
        for (Map.Entry<UUID, Integer> entry : ACTIVE_PILOTS.entrySet()) {
            if (entry.getValue() == id) {
                affected.add(entry.getKey());
            }
        }
        if (affected.isEmpty()) return;

        for (UUID uuid : affected) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(uuid);
            ACTIVE_PILOTS.remove(uuid);
            if (player != null) {
                PacketDistributor.sendToPlayer(player, new DroneSessionPayload(false, -1, false, 1.0f, 1.0f, 0, 0));
                if (destroyed) {
                    player.displayClientMessage(Component.translatable("msg.breachable.drone_destroyed"), true);
                    player.playNotifySound(SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.7f, 0.8f);
                }
            }
        }
        broadcastActivePilots(level.getServer());
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (ACTIVE_PILOTS.isEmpty()) return;
        long gameTime = event.getServer().getTickCount();
        if (gameTime % 4 != 0) return;

        boolean changed = false;
        Iterator<Map.Entry<UUID, Integer>> it = ACTIVE_PILOTS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Integer> entry = it.next();
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(entry.getKey());
            if (player == null || !player.isAlive() || player.isSpectator()) {
                it.remove();
                changed = true;
                if (player != null) {
                    PacketDistributor.sendToPlayer(player, new DroneSessionPayload(false, -1, false, 1.0f, 1.0f, 0, 0));
                }
                continue;
            }

            ServerLevel level = player.serverLevel();
            Entity e = level.getEntity(entry.getValue());
            if (!(e instanceof ReconDroneEntity drone) || !drone.isAlive()) {
                it.remove();
                changed = true;
                PacketDistributor.sendToPlayer(player, new DroneSessionPayload(false, -1, false, 1.0f, 1.0f, 0, 0));
                continue;
            }

            drone.setCameraActive(true);
            syncSessionToPlayer(level, player, drone);
        }

        if (changed) {
            broadcastActivePilots(event.getServer());
        }
    }

    public static void onPlayerDamaged(LivingDamageEvent.Post event) {
        if (!BreachConfig.DRONE_EXIT_ON_PLAYER_DAMAGE.get()) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (event.getNewDamage() <= 0.0f) return;
        if (!ACTIVE_PILOTS.containsKey(player.getUUID())) return;

        stopPiloting(player.serverLevel(), player, Component.translatable("msg.breachable.drone_under_attack"));
    }

    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new DronePilotsPayload(new ArrayList<>(ACTIVE_PILOTS.keySet())));
        }
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Integer id = ACTIVE_PILOTS.remove(player.getUUID());
            if (id != null) {
                Entity e = player.serverLevel().getEntity(id);
                if (e instanceof HoloDecoyEntity decoy && decoy.isAlive()) {
                    decoy.dissolveSafely(player.serverLevel());
                } else if (e instanceof ReconDroneEntity drone) {
                    drone.setCameraActive(isAnyonePiloting(id));
                }
                broadcastActivePilots(player.serverLevel().getServer());
            }
        }
    }

    public static int clearAllDrones(ServerLevel level) {
        int removed = 0;
        for (ReconDroneEntity drone : getAllDrones(level)) {
            onDroneRemoved(level, drone, false);
            drone.discard();
            removed++;
        }
        return removed;
    }

    public static int getDroneCount(ServerLevel level) {
        return getAllDrones(level).size();
    }

    private static void broadcastActivePilots(MinecraftServer server) {
        DronePilotsPayload payload = new DronePilotsPayload(new ArrayList<>(ACTIVE_PILOTS.keySet()));
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(sp, payload);
        }
    }

    private static List<ReconDroneEntity> getAllDrones(ServerLevel level) {
        List<ReconDroneEntity> list = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof ReconDroneEntity drone && drone.isAlive()) {
                list.add(drone);
            }
        }
        return list;
    }

    public static void enforceMaxStickyCams(ServerLevel level, UUID ownerUuid) {
        int maxCams = Math.max(1, BreachConfig.STICKY_CAM_MAX_PER_PLAYER.get());
        List<StickyCamEntity> owned = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof StickyCamEntity cam && cam.isAlive() && ownerUuid.equals(cam.getOwnerUuid())) {
                owned.add(cam);
            }
        }
        owned.sort(Comparator.comparingInt(Entity::getId));
        while (owned.size() >= maxCams && !owned.isEmpty()) {
            StickyCamEntity oldest = owned.remove(0);
            onDroneRemoved(level, oldest, false);
            oldest.discard();
        }
    }

    private static List<ReconDroneEntity> getOwnedDrones(ServerLevel level, UUID ownerUuid) {
        List<ReconDroneEntity> list = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof ReconDroneEntity drone
                    && !(drone instanceof StickyCamEntity)
                    && !(drone instanceof DemolitionDroneEntity)
                    && !(drone instanceof HoloDecoyEntity)
                    && !(drone instanceof TwinShellEntity)
                    && !(drone instanceof OverrideDroneEntity)
                    && drone.isAlive() && ownerUuid.equals(drone.getOwnerUuid())) {
                list.add(drone);
            }
        }
        list.sort(Comparator.comparingInt(Entity::getId));
        return list;
    }

    private static List<ReconDroneEntity> getAccessibleDrones(ServerLevel level, ServerPlayer player) {
        List<ReconDroneEntity> list = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof ReconDroneEntity drone
                    && !(drone instanceof HoloDecoyEntity)
                    && drone.isAlive() && drone.canPlayerPilot(player)) {
                list.add(drone);
            }
        }
        list.sort(Comparator.comparingInt(Entity::getId));
        return list;
    }

    /** Returns the ReconDroneEntity (Recon, Override, Demo, or Cam) currently piloted by this player, or null. */
    @Nullable
    public static ReconDroneEntity getPilotedDrone(ServerLevel level, ServerPlayer player) {
        Integer id = ACTIVE_PILOTS.get(player.getUUID());
        if (id == null) return null;
        Entity ent = level.getEntity(id);
        return (ent instanceof ReconDroneEntity drone && drone.isAlive()) ? drone : null;
    }

    private static boolean isAnyonePiloting(int droneEntityId) {
        for (int id : ACTIVE_PILOTS.values()) {
            if (id == droneEntityId) return true;
        }
        return false;
    }

    private static void syncSessionToPlayer(ServerLevel level, ServerPlayer player, ReconDroneEntity drone) {
        List<ReconDroneEntity> accessible = getAccessibleDrones(level, player);
        int idx = 1;
        for (int i = 0; i < accessible.size(); i++) {
            if (accessible.get(i).getId() == drone.getId()) {
                idx = i + 1;
                break;
            }
        }
        int total = Math.max(1, accessible.size());

        PacketDistributor.sendToPlayer(player, new DroneSessionPayload(
                true,
                drone.getId(),
                drone.isJammed(),
                drone.getJumpReadyFraction(),
                drone.getScanReadyFraction(),
                idx,
                total
        ));
    }
}
