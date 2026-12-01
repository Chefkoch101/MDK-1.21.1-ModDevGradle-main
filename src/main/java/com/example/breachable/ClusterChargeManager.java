package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ObserverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/** Server engine for Cluster Charges (drill phase -> fanned sub-grenade launch -> cleanup). */
public final class ClusterChargeManager {
    private static final class ActiveCluster {
        final ResourceKey<Level> dimension;
        @Nullable final UUID ownerUuid;
        final BlockPos anchorPos;
        final BlockPos mountPos;
        final Direction clickedFace;
        final Direction inward;
        final Direction spreadDir;
        int drillTicksRemaining;
        int pucksLeft;
        final int totalPucks;
        int fireCooldown = 0;

        ActiveCluster(
                ResourceKey<Level> dimension,
                @Nullable UUID ownerUuid,
                BlockPos anchorPos,
                BlockPos mountPos,
                Direction clickedFace,
                Direction spreadDir,
                int drillTicks,
                int totalPucks
        ) {
            this.dimension = dimension;
            this.ownerUuid = ownerUuid;
            this.anchorPos = anchorPos.immutable();
            this.mountPos = mountPos.immutable();
            this.clickedFace = clickedFace;
            this.inward = clickedFace.getOpposite();
            this.spreadDir = spreadDir;
            this.drillTicksRemaining = drillTicks;
            this.pucksLeft = totalPucks;
            this.totalPucks = totalPucks;
        }
    }

    private static final List<ActiveCluster> ACTIVE = new ArrayList<>();

    private ClusterChargeManager() {}

    public static void clearAll(ServerLevel level) {
        Iterator<ActiveCluster> it = ACTIVE.iterator();
        while (it.hasNext()) {
            ActiveCluster c = it.next();
            if (c.dimension.equals(level.dimension())) {
                clearMountBlock(level, c.mountPos);
                it.remove();
            }
        }
    }

    public static boolean tryPlaceCluster(
            ServerLevel level,
            Player player,
            BlockPos clickedPos,
            Direction clickedFace,
            ItemStack stack
    ) {
        BlockState state = level.getBlockState(clickedPos);
        if (!canPlaceOn(level, clickedPos, state)) {
            return false;
        }

        BlockPos mountPos = clickedPos.relative(clickedFace).immutable();
        if (!level.getBlockState(mountPos).canBeReplaced()) return false;

        // Prevent stacking two cluster charges on the same block
        for (ActiveCluster c : ACTIVE) {
            if (c.dimension.equals(level.dimension()) && (c.anchorPos.equals(clickedPos) || c.mountPos.equals(mountPos))) {
                return false;
            }
        }

        // Blocked by Mute jammer
        if (BreachConfig.MUTE_BLOCK_THERMITE.get()
                && (MuteManager.isBlockJammed(level, clickedPos) || MuteManager.isBlockJammed(level, mountPos))) {
            player.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
            level.playSound(null, clickedPos, SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.BLOCKS, 0.8f, 0.6f);
            return false;
        }

        // Electrified wall destroys the charge on placement
        if (BreachConfig.BANDIT_DESTROY_THERMITE.get() && BanditManager.isBlockElectrified(level, clickedPos)) {
            if (!player.getAbilities().instabuild) stack.shrink(1);
            Vec3 front = Vec3.atCenterOf(mountPos);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, front.x, front.y, front.z, 24, 0.3, 0.3, 0.3, 0.25);
            level.playSound(null, mountPos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0f, 1.35f);
            level.playSound(null, mountPos, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.9f, 0.8f);
            player.displayClientMessage(Component.translatable("msg.breachable.cluster_zapped"), true);
            return true;
        }

        Direction spreadDir = clickedFace.getAxis().isHorizontal()
                ? clickedFace.getClockWise()
                : player.getDirection().getClockWise();

        // Place visual nozzle block (Observer faces into the drilled wall)
        ResetData.recordOriginal(level, mountPos);
        level.setBlock(mountPos, Blocks.OBSERVER.defaultBlockState().setValue(ObserverBlock.FACING, clickedFace), 3);

        int drillTicks = Math.max(10, BreachConfig.CLUSTER_DRILL_TICKS.get());
        int puckCount = Math.max(1, BreachConfig.CLUSTER_PUCK_COUNT.get());
        ACTIVE.add(new ActiveCluster(level.dimension(), player.getUUID(), clickedPos, mountPos, clickedFace, spreadDir, drillTicks, puckCount));

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        level.playSound(null, mountPos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 1.0f, 0.7f);
        level.playSound(null, mountPos, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 0.95f, 0.8f);
        player.displayClientMessage(Component.translatable("msg.breachable.cluster_deployed"), true);
        return true;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (ACTIVE.isEmpty()) return;

        List<ActiveCluster> toFire = null;
        Iterator<ActiveCluster> it = ACTIVE.iterator();

        while (it.hasNext()) {
            ActiveCluster c = it.next();
            ServerLevel level = event.getServer().getLevel(c.dimension);
            if (level == null) {
                it.remove();
                continue;
            }

            // Abort if host wall or charge itself is destroyed
            if (level.getBlockState(c.anchorPos).isAir() || !level.getBlockState(c.mountPos).is(Blocks.OBSERVER)) {
                clearMountBlock(level, c.mountPos);
                it.remove();
                continue;
            }

            // Abort if jammed or electrified mid-drill
            if ((BreachConfig.MUTE_CANCEL_ACTIVE_THERMITE.get() && (MuteManager.isBlockJammed(level, c.anchorPos) || MuteManager.isBlockJammed(level, c.mountPos)))
                    || (BreachConfig.BANDIT_DESTROY_THERMITE.get() && BanditManager.isBlockElectrified(level, c.anchorPos))) {
                destroyWithSparks(level, c);
                it.remove();
                continue;
            }

            if (c.drillTicksRemaining > 0) {
                c.drillTicksRemaining--;
                if (c.drillTicksRemaining % 5 == 0) {
                    level.playSound(null, c.anchorPos, SoundEvents.GRINDSTONE_USE, SoundSource.BLOCKS, 1.15f, 1.35f);
                    Vec3 exitPt = Vec3.atCenterOf(c.anchorPos).add(Vec3.atLowerCornerOf(c.inward.getNormal()).scale(0.55));
                    level.sendParticles(ParticleTypes.ELECTRIC_SPARK, exitPt.x, exitPt.y, exitPt.z, 6, 0.12, 0.12, 0.12, 0.1);
                }
                continue;
            }

            if (c.fireCooldown > 0) {
                c.fireCooldown--;
                continue;
            }

            if (c.pucksLeft > 0) {
                if (toFire == null) toFire = new ArrayList<>();
                toFire.add(c);
                c.pucksLeft--;
                c.fireCooldown = Math.max(2, BreachConfig.CLUSTER_FIRE_INTERVAL_TICKS.get());
                if (c.pucksLeft <= 0) {
                    clearMountBlock(level, c.mountPos);
                    it.remove();
                }
            } else {
                clearMountBlock(level, c.mountPos);
                it.remove();
            }
        }

        if (toFire != null) {
            for (ActiveCluster c : toFire) {
                ServerLevel level = event.getServer().getLevel(c.dimension);
                if (level != null) {
                    launchOnePuck(level, c);
                }
            }
        }
    }

    private static void launchOnePuck(ServerLevel level, ActiveCluster c) {
        int shotIndex = c.totalPucks - c.pucksLeft - 1;
        double norm = c.totalPucks <= 1 ? 0.0 : ((shotIndex / (double) (c.totalPucks - 1)) * 2.0 - 1.0); // -1 .. +1

        // Exit point just behind the drilled wall or ceiling
        Vec3 inwardVec = Vec3.atLowerCornerOf(c.inward.getNormal());
        Vec3 spreadVec = Vec3.atLowerCornerOf(c.spreadDir.getNormal());

        // Scan up to 2 blocks deep for the first open air pocket behind the wall
        BlockPos exitBlock = c.anchorPos.relative(c.inward);
        if (!level.getBlockState(exitBlock).getCollisionShape(level, exitBlock).isEmpty()) {
            BlockPos second = exitBlock.relative(c.inward);
            if (level.getBlockState(second).getCollisionShape(level, second).isEmpty()) {
                exitBlock = second;
            }
        }

        Vec3 spawnPos = Vec3.atCenterOf(exitBlock).subtract(inwardVec.scale(0.22));
        Player owner = c.ownerUuid != null ? level.getPlayerByUUID(c.ownerUuid) : null;

        int fuse = Math.max(10, BreachConfig.CLUSTER_PUCK_FUSE_TICKS.get());
        ClusterPuckEntity puck = new ClusterPuckEntity(level, spawnPos.x, spawnPos.y, spawnPos.z, owner, fuse);

        double speed = BreachConfig.CLUSTER_LAUNCH_SPEED.get();
        double lateral = norm * 0.58 + (level.random.nextDouble() - 0.5) * 0.14;
        double upward = c.inward.getAxis().isHorizontal() ? (0.18 + level.random.nextDouble() * 0.10) : 0.0;

        Vec3 vel = inwardVec.scale(speed)
                .add(spreadVec.scale(lateral * speed))
                .add(0, upward, 0);
        puck.setDeltaMovement(vel);
        level.addFreshEntity(puck);

        level.sendParticles(ParticleTypes.SMOKE, spawnPos.x, spawnPos.y, spawnPos.z, 5, 0.1, 0.1, 0.1, 0.04);
        level.playSound(null, exitBlock, SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 1.0f, 1.55f);
        level.playSound(null, c.mountPos, SoundEvents.DISPENSER_LAUNCH, SoundSource.BLOCKS, 0.9f, 1.2f);
    }

    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        Iterator<ActiveCluster> it = ACTIVE.iterator();
        while (it.hasNext()) {
            ActiveCluster c = it.next();
            if (c.dimension.equals(level.dimension()) && c.mountPos.equals(pos)) {
                event.setCanceled(true);
                destroyWithSparks(level, c);
                it.remove();
                return;
            }
        }
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius) {
        double radiusSq = radius * radius;
        int count = 0;
        Iterator<ActiveCluster> it = ACTIVE.iterator();
        while (it.hasNext()) {
            ActiveCluster c = it.next();
            if (!c.dimension.equals(level.dimension())) continue;
            if (Vec3.atCenterOf(c.mountPos).distanceToSqr(center) <= radiusSq) {
                destroyWithSparks(level, c);
                it.remove();
                count++;
            }
        }
        return count;
    }

    private static void destroyWithSparks(ServerLevel level, ActiveCluster c) {
        clearMountBlock(level, c.mountPos);
        Vec3 pt = Vec3.atCenterOf(c.mountPos);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pt.x, pt.y, pt.z, 18, 0.25, 0.25, 0.25, 0.2);
        level.playSound(null, c.mountPos, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 1.0f, 0.9f);
    }

    private static void clearMountBlock(ServerLevel level, BlockPos pos) {
        if (level.getBlockState(pos).is(Blocks.OBSERVER)) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }
    }

    private static boolean canPlaceOn(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.isAir() || state.getDestroySpeed(level, pos) < 0f) return false;
        if (ReinforcementManager.isValidReinforcedBlock(level, pos)) return false;
        if (MiraData.get(level).isMiraBlock(pos)) return false;
        if (ShieldData.get(level).isShieldBlock(pos)) return false;

        BarricadeData.BarricadeGroup group = BarricadeData.get(level).getAt(pos);
        if (group != null) {
            return !group.armored() || BreachConfig.CLUSTER_ALLOW_CASTLE.get();
        }

        double maxHardness = BreachConfig.CLUSTER_MAX_HARDNESS.get();
        BreachConfig.BlockSpec spec = BreachConfig.getBlockSpec(state);
        if (spec != null) {
            return spec.hardness() <= maxHardness;
        }
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("chiselsandbits");
    }
}
