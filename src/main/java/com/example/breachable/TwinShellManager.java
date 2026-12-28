package com.example.breachable;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Server-side state and swap logic for Twin-Shell backup androids. */
public final class TwinShellManager {
    private static final Map<UUID, Integer> ACTIVE_SHELLS = new HashMap<>();
    private static final Set<UUID> DESTROYED_THIS_LIFE = new HashSet<>();
    private static final Map<UUID, Vec3> CHANNEL_ORIGIN = new HashMap<>();

    private static final DustParticleOptions TRANSFER_CYAN =
            new DustParticleOptions(new Vector3f(0.18f, 0.88f, 1.0f), 1.35f);
    private static final DustParticleOptions TRANSFER_AMBER =
            new DustParticleOptions(new Vector3f(1.0f, 0.65f, 0.15f), 1.15f);

    private TwinShellManager() {}

    @Nullable
    public static TwinShellEntity getShell(ServerLevel level, ServerPlayer owner) {
        Integer id = ACTIVE_SHELLS.get(owner.getUUID());
        if (id != null) {
            Entity e = level.getEntity(id);
            if (e instanceof TwinShellEntity shell && shell.isAlive()) {
                return shell;
            }
            ACTIVE_SHELLS.remove(owner.getUUID());
        }
        // Recover reference after chunk reload / server restart
        for (Entity e : level.getAllEntities()) {
            if (e instanceof TwinShellEntity shell && shell.isAlive() && owner.getUUID().equals(shell.getOwnerUuid())) {
                ACTIVE_SHELLS.put(owner.getUUID(), shell.getId());
                return shell;
            }
        }
        return null;
    }

    public static boolean tryDeployShell(ServerLevel level, ServerPlayer player) {
        if (!player.getAbilities().instabuild
                && !BreachConfig.TWIN_SHELL_ALLOW_REDEPLOY_AFTER_DESTROY.get()
                && DESTROYED_THIS_LIFE.contains(player.getUUID())) {
            player.displayClientMessage(Component.translatable("msg.breachable.twin_shell_lost"), true);
            level.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.7f, 0.6f);
            return false;
        }

        TwinShellEntity shell = Breachable.TWIN_SHELL_ENTITY.get().create(level);
        if (shell == null) return false;

        // Place ~1.1 blocks in front of the player if clear; otherwise drop right at their feet
        Vec3 horizLook = Vec3.directionFromRotation(0.0f, player.getYRot()).normalize();
        Vec3 candidate = player.position().add(horizLook.scale(1.1));
        BlockPos feet = BlockPos.containing(candidate);
        boolean free = level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty();
        Vec3 spawnPos = free ? candidate : player.position();

        shell.moveTo(spawnPos.x, spawnPos.y, spawnPos.z, player.getYRot(), 0.0f);
        shell.initializeFromOwner(player, player.getYRot());
        level.addFreshEntity(shell);

        ACTIVE_SHELLS.put(player.getUUID(), shell.getId());
        DESTROYED_THIS_LIFE.remove(player.getUUID());

        spawnTransferBurst(level, spawnPos);
        level.playSound(null, shell.blockPosition(), SoundEvents.PISTON_EXTEND, SoundSource.PLAYERS, 0.85f, 1.25f);
        level.playSound(null, shell.blockPosition(), SoundEvents.ANVIL_PLACE, SoundSource.PLAYERS, 0.4f, 1.55f);
        player.displayClientMessage(Component.translatable("msg.breachable.twin_shell_deployed"), true);
        return true;
    }

    public static boolean canStartSwap(ServerLevel level, ServerPlayer player, TwinShellEntity shell) {
        if (shell.isEmpDisabled()) {
            player.displayClientMessage(Component.translatable("msg.breachable.twin_shell_emp_blocked"), true);
            level.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.7f, 0.55f);
            return false;
        }
        if (BreachConfig.TWIN_SHELL_BLOCKED_BY_MUTE.get()) {
            if (MuteManager.isBlockJammed(level, player.blockPosition())
                    || MuteManager.isBlockJammed(level, shell.blockPosition())) {
                player.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
                level.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.7f, 0.55f);
                return false;
            }
        }
        return true;
    }

    public static void markChannelStart(ServerPlayer player) {
        CHANNEL_ORIGIN.put(player.getUUID(), player.position());
    }

    public static void clearChannelStart(ServerPlayer player) {
        CHANNEL_ORIGIN.remove(player.getUUID());
    }

    public static boolean validateChannelTick(ServerLevel level, ServerPlayer player, TwinShellEntity shell) {
        if (!shell.isAlive() || shell.isEmpDisabled()) {
            player.displayClientMessage(Component.translatable("msg.breachable.twin_shell_emp_blocked"), true);
            return false;
        }
        if (BreachConfig.TWIN_SHELL_BLOCKED_BY_MUTE.get()
                && (MuteManager.isBlockJammed(level, player.blockPosition())
                || MuteManager.isBlockJammed(level, shell.blockPosition()))) {
            player.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
            return false;
        }
        Vec3 origin = CHANNEL_ORIGIN.get(player.getUUID());
        if (origin != null && origin.distanceToSqr(player.position()) > 1.44) {
            player.displayClientMessage(Component.translatable("msg.breachable.twin_shell_moved"), true);
            return false;
        }
        return true;
    }

    public static boolean executeSwap(ServerLevel level, ServerPlayer player) {
        TwinShellEntity shell = getShell(level, player);
        if (shell == null || !canStartSwap(level, player, shell)) {
            return false;
        }

        // Exit camera tablet if active so the client camera snaps cleanly to the new body
        DroneManager.stopPiloting(level, player, null);

        Vec3 oldPlayerPos = player.position();
        float oldPlayerYaw = player.getYRot();

        Vec3 targetPos = shell.position();
        float targetYaw = shell.getShieldYaw();

        // Capture both health pools before mutating either entity
        float playerVanillaHp = player.getHealth();
        MedSystemCompat.LimbSnapshot playerLimbs = MedSystemCompat.readLimbs(player);

        float shellVanillaHp = shell.getStoredVanillaHp();
        boolean shellHasLimbs = shell.hasStoredMedLimbs();
        float[] shellLimbs = shell.getStoredLimbHp();

        // Swap positions and facing
        player.teleportTo(level, targetPos.x, targetPos.y, targetPos.z, targetYaw, 0.0f);
        player.setDeltaMovement(Vec3.ZERO);
        player.hurtMarked = true;

        shell.anchorAt(oldPlayerPos.x, oldPlayerPos.y, oldPlayerPos.z, oldPlayerYaw);
        shell.copyAppearanceFrom(player);

        // Swap separate health pools (vanilla + MedSystem limbs if installed)
        if (BreachConfig.TWIN_SHELL_SEPARATE_HEALTH.get()) {
            player.setHealth(Mth.clamp(shellVanillaHp, 1.0f, player.getMaxHealth()));
            shell.setStoredVanillaHp(playerVanillaHp);

            if (playerLimbs.hasMedSystem()) {
                if (shellHasLimbs) {
                    MedSystemCompat.applyLimbHealth(player, shellLimbs);
                }
                shell.setStoredLimbHp(playerLimbs.limbHp());
            }
        }

        spawnTransferBurst(level, oldPlayerPos);
        spawnTransferBurst(level, targetPos);
        level.playSound(null, BlockPos.containing(oldPlayerPos), SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.85f, 1.55f);
        level.playSound(null, BlockPos.containing(targetPos), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.9f, 1.75f);
        player.displayClientMessage(Component.translatable("msg.breachable.twin_shell_swapped"), true);
        return true;
    }

    public static void onShellDestroyed(ServerLevel level, TwinShellEntity shell) {
        UUID ownerUuid = shell.getOwnerUuid();
        if (ownerUuid == null) return;
        ACTIVE_SHELLS.remove(ownerUuid);
        DESTROYED_THIS_LIFE.add(ownerUuid);

        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(ownerUuid);
        if (owner != null && owner.isAlive()) {
            owner.displayClientMessage(Component.translatable("msg.breachable.twin_shell_destroyed"), true);
            owner.playNotifySound(SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.85f, 0.75f);
        }
    }

    public static void recallShell(ServerLevel level, TwinShellEntity shell) {
        UUID ownerUuid = shell.getOwnerUuid();
        if (ownerUuid != null) {
            ACTIVE_SHELLS.remove(ownerUuid);
        }
        DroneManager.onDroneRemoved(level, shell, false);
        shell.discard();
    }

    public static void onPlayerDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        removeOwnerShell(player.serverLevel(), player.getUUID());
        // Allow fresh deployment after respawning
        DESTROYED_THIS_LIFE.remove(player.getUUID());
        CHANNEL_ORIGIN.remove(player.getUUID());
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        removeOwnerShell(player.serverLevel(), player.getUUID());
        DESTROYED_THIS_LIFE.remove(player.getUUID());
        CHANNEL_ORIGIN.remove(player.getUUID());
    }

    private static void removeOwnerShell(ServerLevel level, UUID ownerUuid) {
        ACTIVE_SHELLS.remove(ownerUuid);
        List<TwinShellEntity> toRemove = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof TwinShellEntity shell && shell.isAlive() && ownerUuid.equals(shell.getOwnerUuid())) {
                toRemove.add(shell);
            }
        }
        for (TwinShellEntity shell : toRemove) {
            DroneManager.onDroneRemoved(level, shell, false);
            shell.discard();
        }
    }

    public static void clearAll(ServerLevel level) {
        ACTIVE_SHELLS.clear();
        DESTROYED_THIS_LIFE.clear();
        CHANNEL_ORIGIN.clear();
        List<TwinShellEntity> toRemove = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof TwinShellEntity shell) {
                toRemove.add(shell);
            }
        }
        for (TwinShellEntity shell : toRemove) {
            DroneManager.onDroneRemoved(level, shell, false);
            shell.discard();
        }
    }

    public static void spawnWarmupSparks(ServerLevel level, TwinShellEntity shell) {
        level.sendParticles(TRANSFER_AMBER, shell.getX(), shell.getY() + 1.1, shell.getZ(), 8, 0.28, 0.5, 0.28, 0.04);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, shell.getX(), shell.getY() + 1.2, shell.getZ(), 5, 0.25, 0.45, 0.25, 0.12);
    }

    private static void spawnTransferBurst(ServerLevel level, Vec3 pos) {
        level.sendParticles(TRANSFER_CYAN, pos.x, pos.y + 1.0, pos.z, 26, 0.35, 0.65, 0.35, 0.06);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.x, pos.y + 1.0, pos.z, 14, 0.3, 0.55, 0.3, 0.15);
    }

    public static Component buildTransferBar(int elapsed, int total) {
        int bars = 12;
        int filled = Mth.clamp((int) Math.round((elapsed / (double) Math.max(1, total)) * bars), 0, bars);
        String bar = "█".repeat(filled) + "░".repeat(bars - filled);
        return Component.translatable("msg.breachable.twin_shell_channeling", bar)
                .withStyle(ChatFormatting.AQUA);
    }
}
