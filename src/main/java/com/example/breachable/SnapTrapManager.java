package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Server engine for the Spring Snap Trap (Frost-inspired floor clamp trap):
 * - Snaps shut on enemies walking over it: loud metallic slam, burst damage, and pins them in place!
 * - Teammates can rescue a pinned ally early by right-clicking the triggered trap.
 * - Destroyable by gunfire (24 HP default), 1 melee punch, or any explosion.
 */
public final class SnapTrapManager {

    private static final class PinnedVictim {
        final ResourceKey<Level> dimension;
        final BlockPos trapPos;
        final double lockX;
        final double lockY;
        final double lockZ;
        int ticksRemaining;

        PinnedVictim(ResourceKey<Level> dimension, BlockPos trapPos, double lockX, double lockY, double lockZ, int ticksRemaining) {
            this.dimension = dimension;
            this.trapPos = trapPos.immutable();
            this.lockX = lockX;
            this.lockY = lockY;
            this.lockZ = lockZ;
            this.ticksRemaining = ticksRemaining;
        }
    }

    private static final class PendingTrap {
        final ResourceKey<Level> dimension;
        final BlockPos placePos;
        final Direction facing;

        PendingTrap(ResourceKey<Level> dimension, BlockPos placePos, Direction facing) {
            this.dimension = dimension;
            this.placePos = placePos.immutable();
            this.facing = facing;
        }
    }

    private static final Map<UUID, PinnedVictim> PINNED = new HashMap<>();
    private static final Map<UUID, PendingTrap> CHANNELED_PLACEMENTS = new HashMap<>();

    private SnapTrapManager() {}

    public static boolean canBeginPlacementClient(Level level, BlockPos placePos) {
        BlockPos below = placePos.below();
        return level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)
                && level.getBlockState(placePos).canBeReplaced();
    }

    public static boolean beginChannelDeployment(
            ServerLevel level,
            ServerPlayer player,
            BlockPos placePos,
            Direction facing
    ) {
        if (!Wave8Config.SNAP_TRAP_ENABLED.get()) return false;
        BlockPos below = placePos.below();
        if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return false;
        if (!level.getBlockState(placePos).canBeReplaced()) return false;
        if (SnapTrapData.get(level).isTrap(placePos)) return false;

        CHANNELED_PLACEMENTS.put(player.getUUID(), new PendingTrap(level.dimension(), placePos, facing));
        level.playSound(null, placePos, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 0.55F, 1.35F);
        return true;
    }

    public static void onChannelTick(ServerLevel level, ServerPlayer player, int elapsed, int total) {
        PendingTrap pending = CHANNELED_PLACEMENTS.get(player.getUUID());
        if (pending == null || !pending.dimension.equals(level.dimension())) {
            player.stopUsingItem();
            return;
        }
        BlockPos below = pending.placePos.below();
        if (player.position().distanceTo(Vec3.atCenterOf(pending.placePos)) > 4.2
                || !level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)
                || !level.getBlockState(pending.placePos).canBeReplaced()) {
            cancelChannelDeployment(level, player, true);
            player.stopUsingItem();
            return;
        }

        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 6, 3, false, false, false));
        player.displayClientMessage(buildProgressBar(Component.translatable("bar.breachable.placing_snap_trap"), elapsed, total), true);

        int unfoldTick = Math.round(total * 0.48F);
        int armTick = Math.round(total * 0.80F);
        if (elapsed == unfoldTick) {
            level.playSound(null, pending.placePos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.70F, 1.15F);
        } else if (elapsed == armTick) {
            level.playSound(null, pending.placePos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.85F, 1.45F);
            level.sendParticles(
                    ParticleTypes.ELECTRIC_SPARK,
                    pending.placePos.getX() + 0.5, pending.placePos.getY() + 0.12, pending.placePos.getZ() + 0.5,
                    5, 0.22, 0.04, 0.22, 0.08
            );
        }
    }

    public static boolean completeChannelDeployment(ServerLevel level, ServerPlayer player, ItemStack stack) {
        PendingTrap pending = CHANNELED_PLACEMENTS.remove(player.getUUID());
        if (pending == null || !pending.dimension.equals(level.dimension())) return false;
        return tryPlaceTrap(level, player, pending.placePos, pending.facing, stack);
    }

    public static void cancelChannelDeployment(ServerLevel level, ServerPlayer player, boolean showMessage) {
        PendingTrap removed = CHANNELED_PLACEMENTS.remove(player.getUUID());
        if (removed != null && showMessage) {
            player.displayClientMessage(Component.translatable("msg.breachable.snap_trap_cancelled"), true);
        }
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            CHANNELED_PLACEMENTS.remove(player.getUUID());
        }
    }

    public static boolean tryMeleeHitAt(ServerLevel level, BlockPos pos) {
        if (!SnapTrapData.get(level).isTrap(pos)) return false;
        destroyTrap(level, pos, true);
        return true;
    }

    private static Component buildProgressBar(Component label, int elapsed, int total) {
        int bars = 14;
        int filled = Math.max(0, Math.min(bars, Math.round((elapsed / (float) Math.max(1, total)) * bars)));
        StringBuilder sb = new StringBuilder(" §7[§b");
        for (int i = 0; i < bars; i++) {
            if (i == filled) sb.append("§8");
            sb.append("|");
        }
        int pct = Math.min(100, Math.round((elapsed / (float) Math.max(1, total)) * 100.0F));
        sb.append("§7] §f").append(pct).append("%");
        return label.copy().append(Component.literal(sb.toString()));
    }

    public static boolean tryPlaceTrap(
            ServerLevel level,
            ServerPlayer player,
            BlockPos placePos,
            Direction facing,
            ItemStack stack
    ) {
        if (!Wave8Config.SNAP_TRAP_ENABLED.get()) return false;
        BlockPos below = placePos.below();
        if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return false;
        if (!level.getBlockState(placePos).canBeReplaced()) return false;

        SnapTrapData data = SnapTrapData.get(level);
        if (data.isTrap(placePos)) return false;

        ResetData.recordOriginal(level, placePos);
        BlockState trapState = Breachable.SNAP_TRAP_BLOCK.get().defaultBlockState()
                .setValue(SnapTrapBlock.FACING, facing)
                .setValue(SnapTrapBlock.TRIGGERED, false);
        level.setBlock(placePos, trapState, 3);

        String teamName = player.getTeam() != null ? player.getTeam().getName() : MatchManager.getPlayerTeam(player.getUUID());
        float hp = Wave8Config.SNAP_TRAP_HP.get().floatValue();
        data.addTrap(placePos, player.getUUID(), teamName, hp);

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        level.playSound(null, placePos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.85F, 0.80F);
        level.sendParticles(ParticleTypes.CRIT, placePos.getX() + 0.5, placePos.getY() + 0.12, placePos.getZ() + 0.5, 6, 0.25, 0.05, 0.25, 0.05);
        return true;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.SNAP_TRAP_ENABLED.get()) return;

        // 1. Maintain pinned victims
        if (!PINNED.isEmpty()) {
            Iterator<Map.Entry<UUID, PinnedVictim>> it = PINNED.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, PinnedVictim> entry = it.next();
                UUID vid = entry.getKey();
                PinnedVictim pv = entry.getValue();
                ServerLevel level = event.getServer().getLevel(pv.dimension);
                if (level == null) {
                    it.remove();
                    continue;
                }

                LivingEntity victim = findLiving(level, vid);
                if (victim == null || !victim.isAlive()
                        || (victim instanceof ServerPlayer sp && sp.isSpectator())
                        || !SnapTrapData.get(level).isTrap(pv.trapPos)) {
                    it.remove();
                    continue;
                }

                pv.ticksRemaining--;
                if (pv.ticksRemaining <= 0) {
                    it.remove();
                    if (victim instanceof ServerPlayer sp) {
                        sp.displayClientMessage(Component.translatable("msg.breachable.snap_trap_freed"), true);
                    }
                    level.playSound(null, pv.trapPos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.7F, 1.15F);
                    continue;
                }

                // Keep victim pinned tightly over the steel jaws
                if (victim instanceof ServerPlayer sp) {
                    double dx = sp.getX() - pv.lockX;
                    double dz = sp.getZ() - pv.lockZ;
                    if (dx * dx + dz * dz > 0.04 || Math.abs(sp.getY() - pv.lockY) > 0.35) {
                        sp.teleportTo(level, pv.lockX, pv.lockY, pv.lockZ, sp.getYRot(), sp.getXRot());
                    }
                    sp.setDeltaMovement(0.0, Math.min(0.0, sp.getDeltaMovement().y), 0.0);
                    sp.hurtMarked = true;
                    if (pv.ticksRemaining % 10 == 0) {
                        int secs = Math.max(1, (int) Math.ceil(pv.ticksRemaining / 20.0));
                        sp.displayClientMessage(Component.translatable("hud.breachable.snap_trap.pinned", secs), true);
                    }
                } else {
                    victim.setPos(pv.lockX, pv.lockY, pv.lockZ);
                    victim.setDeltaMovement(Vec3.ZERO);
                }
                victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 10, 6, false, false, true));
            }
        }

        // 2. Check armed traps for enemy footsteps
        float dmg = Wave8Config.SNAP_TRAP_DAMAGE.get().floatValue();
        int rootTicks = Wave8Config.SNAP_TRAP_ROOT_TICKS.get();

        for (ServerLevel level : event.getServer().getAllLevels()) {
            SnapTrapData data = SnapTrapData.get(level);
            if (data.getCount() == 0) continue;

            for (SnapTrapData.TrapEntry trap : data.getAll()) {
                BlockState state = level.getBlockState(trap.pos);
                if (!(state.getBlock() instanceof SnapTrapBlock)) {
                    data.removeTrap(trap.pos);
                    releaseAt(trap.pos);
                    continue;
                }
                if (trap.triggered) continue;

                AABB box = new AABB(
                        trap.pos.getX() + 0.14, trap.pos.getY(), trap.pos.getZ() + 0.14,
                        trap.pos.getX() + 0.86, trap.pos.getY() + 0.55, trap.pos.getZ() + 0.86
                );

                for (LivingEntity ent : level.getEntitiesOfClass(LivingEntity.class, box)) {
                    if (!ent.isAlive() || ent.isSpectator()) continue;
                    if (ent instanceof Player p && isFriendly(trap, p)) continue;
                    if (ent instanceof SquadMinionEntity bot && isFriendlyBot(trap, bot)) continue;
                    if (ent instanceof ReconDroneEntity || ent instanceof DemolitionDroneEntity) continue;
                    if (PocketDimensionManager.isInPocketDimension(ent.getUUID())) continue;

                    // SNAP!
                    trap.triggered = true;
                    data.setDirty();
                    level.setBlock(trap.pos, state.setValue(SnapTrapBlock.TRIGGERED, true), 3);

                    boolean oc = OverclockRelayManager.isPosOverclocked(level, trap.pos);
                    if (dmg > 0.0F) {
                        MatchStatsTracker.tagHitContext(ent.getUUID(), "Snap Trap", false, false, level.getServer().getTickCount());
                        ent.hurt(level.damageSources().generic(), oc ? dmg * 1.35F : dmg);
                    }
                    double cx = trap.pos.getX() + 0.5;
                    double cy = trap.pos.getY() + 0.05;
                    double cz = trap.pos.getZ() + 0.5;
                    if (ent.isAlive() && rootTicks > 0) {
                        int effRoot = oc ? Math.round(rootTicks * 1.35F) : rootTicks;
                        PINNED.put(ent.getUUID(), new PinnedVictim(level.dimension(), trap.pos, cx, cy, cz, effRoot));
                    }

                    level.playSound(null, trap.pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 1.0F, 1.35F);
                    level.playSound(null, trap.pos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 1.0F, 0.55F);
                    level.playSound(null, trap.pos, SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 0.9F, 0.85F);
                    level.sendParticles(
                            new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_BLOCK.defaultBlockState()),
                            cx, cy + 0.2, cz, 14, 0.25, 0.15, 0.25, 0.16
                    );
                    level.sendParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy + 0.2, cz, 10, 0.2, 0.15, 0.2, 0.14);

                    if (trap.ownerUuid != null) {
                        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(trap.ownerUuid);
                        if (owner != null) {
                            owner.displayClientMessage(Component.translatable("msg.breachable.snap_trap_triggered", ent.getName().getString()), true);
                            owner.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.7F, 1.4F);
                        }
                    }
                    break;
                }
            }
        }
    }

    /** 1 melee hit destroys any Snap Trap (armed or triggered). */
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        if (!SnapTrapData.get(level).isTrap(pos)) return;

        destroyTrap(level, pos, true);
        event.setCanceled(true);
    }

    /** Right-Click rescues a pinned teammate; Shift+Right-Click lets owner pick up an armed trap. */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        SnapTrapData data = SnapTrapData.get(level);
        SnapTrapData.TrapEntry trap = data.getTrap(pos);
        if (trap == null) return;

        Player player = event.getEntity();

        // Rescue pinned ally from a triggered trap
        if (trap.triggered && Wave8Config.SNAP_TRAP_ALLOW_TEAMMATE_RESCUE.get()) {
            boolean freedAny = releaseAtWithNotify(level, pos, player);
            if (freedAny) {
                destroyTrap(level, pos, false);
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.SUCCESS);
                return;
            }
        }

        // Owner pickup of an armed trap
        if (!trap.triggered && player.isShiftKeyDown() && Wave8Config.SNAP_TRAP_ALLOW_OWNER_PICKUP.get()) {
            if (trap.ownerUuid == null || trap.ownerUuid.equals(player.getUUID()) || player.getAbilities().instabuild) {
                data.removeTrap(pos);
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.8F, 1.15F);
                if (!player.getAbilities().instabuild) {
                    ItemStack ret = new ItemStack(Breachable.SNAP_TRAP_ITEM.get());
                    if (!player.getInventory().add(ret)) {
                        player.drop(ret, false);
                    }
                }
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.SUCCESS);
            }
        }
    }

    /** Called by BreachHandler when a gun bullet hits a block. Returns true if the block was a Snap Trap. */
    public static boolean tryBulletHitAt(ServerLevel level, BlockPos pos, float bulletDamage) {
        SnapTrapData data = SnapTrapData.get(level);
        SnapTrapData.TrapEntry trap = data.getTrap(pos);
        if (trap == null) return false;

        trap.hp -= Math.max(8.0F, bulletDamage);
        data.setDirty();
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.15, pos.getZ() + 0.5, 6, 0.15, 0.08, 0.15, 0.12);
        if (trap.hp <= 0.0F) {
            destroyTrap(level, pos, true);
        } else {
            level.playSound(null, pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.45F, 1.65F);
        }
        return true;
    }

    public static void onExplosion(ServerLevel level, Vec3 center, float rawRadius) {
        SnapTrapData data = SnapTrapData.get(level);
        if (data.getCount() == 0) return;
        double rSq = (rawRadius + 1.5) * (rawRadius + 1.5);
        for (SnapTrapData.TrapEntry trap : data.getAll()) {
            if (Vec3.atCenterOf(trap.pos).distanceToSqr(center) <= rSq) {
                destroyTrap(level, trap.pos, true);
            }
        }
    }

    public static void onBlockBreak(ServerLevel level, BlockPos pos) {
        if (SnapTrapData.get(level).removeTrap(pos) != null) {
            releaseAt(pos);
        }
    }

    public static int clearAll(ServerLevel level) {
        SnapTrapData data = SnapTrapData.get(level);
        int count = data.getCount();
        for (SnapTrapData.TrapEntry trap : data.getAll()) {
            if (level.getBlockState(trap.pos).getBlock() instanceof SnapTrapBlock) {
                level.setBlock(trap.pos, Blocks.AIR.defaultBlockState(), 3);
            }
        }
        data.clearAll();
        ResourceKey<Level> dim = level.dimension();
        PINNED.entrySet().removeIf(e -> e.getValue().dimension.equals(dim));
        CHANNELED_PLACEMENTS.entrySet().removeIf(e -> e.getValue().dimension.equals(dim));
        return count;
    }

    private static void destroyTrap(ServerLevel level, BlockPos pos, boolean fx) {
        SnapTrapData.get(level).removeTrap(pos);
        releaseAt(pos);
        if (level.getBlockState(pos).getBlock() instanceof SnapTrapBlock) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }
        if (fx) {
            level.playSound(null, pos, SoundEvents.ANVIL_DESTROY, SoundSource.BLOCKS, 0.7F, 1.25F);
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_BLOCK.defaultBlockState()),
                    pos.getX() + 0.5, pos.getY() + 0.15, pos.getZ() + 0.5, 12, 0.25, 0.12, 0.25, 0.14
            );
        }
    }

    private static void releaseAt(BlockPos pos) {
        PINNED.entrySet().removeIf(e -> e.getValue().trapPos.equals(pos));
    }

    private static boolean releaseAtWithNotify(ServerLevel level, BlockPos pos, Player rescuer) {
        boolean freed = false;
        Iterator<Map.Entry<UUID, PinnedVictim>> it = PINNED.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, PinnedVictim> e = it.next();
            if (e.getValue().trapPos.equals(pos) && !e.getKey().equals(rescuer.getUUID())) {
                LivingEntity victim = findLiving(level, e.getKey());
                if (victim instanceof ServerPlayer sp) {
                    sp.displayClientMessage(Component.translatable("msg.breachable.snap_trap_rescued", rescuer.getName().getString()), true);
                }
                it.remove();
                freed = true;
            }
        }
        if (freed) {
            level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.9F, 1.2F);
        }
        return freed;
    }

    private static LivingEntity findLiving(ServerLevel level, UUID uuid) {
        ServerPlayer sp = level.getServer().getPlayerList().getPlayer(uuid);
        if (sp != null) return sp;
        var e = level.getEntity(uuid);
        return e instanceof LivingEntity le ? le : null;
    }

    private static boolean isFriendly(SnapTrapData.TrapEntry trap, Player p) {
        if (trap.ownerUuid != null && trap.ownerUuid.equals(p.getUUID())) return true;
        if (!trap.teamName.isEmpty()) {
            Team t = p.getTeam();
            if (t != null && trap.teamName.equals(t.getName())) return true;
            String mSide = MatchManager.getPlayerTeam(p.getUUID());
            if (!mSide.isEmpty() && trap.teamName.equals(mSide)) return true;
        }
        return false;
    }

    private static boolean isFriendlyBot(SnapTrapData.TrapEntry trap, SquadMinionEntity bot) {
        if (trap.ownerUuid != null && trap.ownerUuid.equals(bot.getLeaderUuid())) return true;
        if (!trap.teamName.isEmpty()) {
            if (trap.teamName.equals(bot.getMatchSide())) return true;
            Team t = bot.getTeam();
            if (t != null && trap.teamName.equals(t.getName())) return true;
        }
        return false;
    }
}
