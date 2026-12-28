package com.example.breachable;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Server authority for Mozzie's Pest Launcher & enemy Recon/Demolition drone hijacking. */
public final class PestManager {
    private static final DustParticleOptions CYAN_ARC =
            new DustParticleOptions(new Vector3f(0.18f, 0.90f, 1.0f), 0.55f);

    private PestManager() {}

    /** Resolves a player's active Match team ("ATK"/"DEF") or Vanilla scoreboard team name. */
    public static String resolvePlayerTeamTag(@Nullable Entity entity) {
        if (entity == null) return "";
        if (entity instanceof Player p) {
            String mTeam = MatchManager.getPlayerTeam(p.getUUID());
            if ("ATK".equals(mTeam) || "DEF".equals(mTeam)) return mTeam;
        }
        return entity.getTeam() != null ? entity.getTeam().getName() : "";
    }

    public static boolean canHackDrone(@Nullable UUID pestOwnerUuid, String pestTeam, ReconDroneEntity drone) {
        if (drone == null || !drone.isAlive() || drone.isHacked()) return false;
        // Sticky Cams, Holo Decoys, and Skopos Twin-Shells are not floor drones
        if (drone instanceof StickyCamEntity || drone instanceof HoloDecoyEntity || drone instanceof TwinShellEntity) {
            return false;
        }
        // Demolition Drones can be hacked when enabled and not yet armed/detonating!
        if (drone instanceof DemolitionDroneEntity demo) {
            if (!Wave8Config.PEST_HACK_DEMO_DRONES.get() || demo.isArmed()) {
                return false;
            }
        }
        // Never hijack own or friendly drones
        UUID dOwner = drone.getOwnerUuid();
        if (pestOwnerUuid != null && pestOwnerUuid.equals(dOwner)) return false;

        String droneTeam = drone.getTeamName();
        if (droneTeam.isEmpty() && dOwner != null) {
            String mt = MatchManager.getPlayerTeam(dOwner);
            if ("ATK".equals(mt) || "DEF".equals(mt)) droneTeam = mt;
        }
        if (!pestTeam.isEmpty() && !droneTeam.isEmpty() && pestTeam.equals(droneTeam)) {
            return false;
        }
        return true;
    }

    public static void hackDrone(
            ServerLevel level,
            @Nullable UUID newOwnerUuid,
            String newTeam,
            Vec3 pestOrigin,
            ReconDroneEntity drone
    ) {
        // 1. Immediately kick out any enemy currently piloting this drone
        DroneManager.disconnectAllPilotsOfDrone(
                level,
                drone,
                Component.translatable("msg.breachable.drone_hacked_victim")
        );

        // 2. Transfer ownership & team to Mozzie and flag drone as hacked
        drone.hijackToNewOwner(newOwnerUuid, newTeam);

        // 3. If it's a Demolition Drone, refill & pause its drive timer until Defender actively pilots it!
        boolean isDemo = drone instanceof DemolitionDroneEntity;
        if (drone instanceof DemolitionDroneEntity demo) {
            demo.onHijackedRefillDrive();
        }

        // 4. Visual cyan hijack beam + sparks + futuristic override chime
        Vec3 targetPos = drone.position().add(0.0, 0.18, 0.0);
        for (int i = 0; i <= 10; i++) {
            double t = i / 10.0;
            double x = pestOrigin.x + (targetPos.x - pestOrigin.x) * t;
            double y = pestOrigin.y + (targetPos.y - pestOrigin.y) * t + Math.sin(t * Math.PI) * 0.35;
            double z = pestOrigin.z + (targetPos.z - pestOrigin.z) * t;
            level.sendParticles(CYAN_ARC, x, y, z, 2, 0.04, 0.04, 0.04, 0.0);
        }
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, targetPos.x, targetPos.y, targetPos.z, 22, 0.22, 0.15, 0.22, 0.2);
        level.playSound(null, drone.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.85f, 1.85f);
        level.playSound(null, drone.blockPosition(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 0.9f, 1.6f);

        // 5. Notify Mozzie owner!
        if (newOwnerUuid != null) {
            ServerPlayer owner = level.getServer().getPlayerList().getPlayer(newOwnerUuid);
            if (owner != null) {
                String msgKey = isDemo ? "msg.breachable.pest_hacked_demo_drone" : "msg.breachable.pest_hacked_drone";
                owner.displayClientMessage(Component.translatable(msgKey), true);
                owner.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.85f, 1.55f);
            }
        }
    }

    public static void enforceMaxPests(ServerLevel level, UUID ownerUuid) {
        int maxPests = Math.max(1, Wave8Config.PEST_MAX_PER_PLAYER.get());
        List<PestBotEntity> owned = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof PestBotEntity pest && pest.isAlive() && ownerUuid.equals(pest.getOwnerUuid())) {
                owned.add(pest);
            }
        }
        owned.sort(Comparator.comparingInt(Entity::getId));
        while (owned.size() >= maxPests && !owned.isEmpty()) {
            PestBotEntity oldest = owned.remove(0);
            oldest.discard();
        }
    }

    public static void clearAll(ServerLevel level) {
        List<Entity> toRemove = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof PestBotEntity || e instanceof PestProjectileEntity) {
                toRemove.add(e);
            }
        }
        for (Entity e : toRemove) {
            e.discard();
        }
    }
}
