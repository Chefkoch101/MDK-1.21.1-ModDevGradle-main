package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Server engine for the Psychologist's Sanity Station:
 * - Slowly regenerates Sanity for nearby teammates (radius & rate configurable)
 * - Destroyable by gunfire (20 HP default), 1 melee punch, or explosions
 * - Temporarily disabled by EMP grenades
 * - Owner can pick it back up via Shift + Right-Click
 */
public final class SanityStationManager {
    private static final DustParticleOptions CALM_AURA =
            new DustParticleOptions(new Vector3f(0.18f, 0.90f, 0.84f), 0.75f);

    private static final class PendingStation {
        final ResourceKey<Level> dimension;
        final BlockPos placePos;
        final Direction facing;

        PendingStation(ResourceKey<Level> dimension, BlockPos placePos, Direction facing) {
            this.dimension = dimension;
            this.placePos = placePos.immutable();
            this.facing = facing;
        }
    }

    private static final Map<UUID, PendingStation> CHANNELED = new HashMap<>();

    private SanityStationManager() {}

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
        if (!Wave8Config.PSYCH_ENABLED.get()) return false;
        BlockPos below = placePos.below();
        if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return false;
        if (!level.getBlockState(placePos).canBeReplaced()) return false;
        if (SanityStationData.get(level).isStation(placePos)) return false;

        CHANNELED.put(player.getUUID(), new PendingStation(level.dimension(), placePos, facing));
        level.playSound(null, placePos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.35F, 1.65F);
        return true;
    }

    public static void onChannelTick(ServerLevel level, ServerPlayer player, int elapsed, int total) {
        PendingStation pending = CHANNELED.get(player.getUUID());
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
        if (elapsed % 8 == 0) {
            level.playSound(null, pending.placePos, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.35F, 1.4F);
        }
    }

    public static void completeChannelDeployment(ServerLevel level, ServerPlayer player, ItemStack stack) {
        PendingStation pending = CHANNELED.remove(player.getUUID());
        if (pending == null || !pending.dimension.equals(level.dimension())) return;

        BlockPos pos = pending.placePos;
        BlockPos below = pos.below();
        if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)
                || !level.getBlockState(pos).canBeReplaced()) {
            return;
        }

        BlockState state = Breachable.SANITY_STATION_BLOCK.get().defaultBlockState()
                .setValue(SanityStationBlock.FACING, pending.facing)
                .setValue(SanityStationBlock.ACTIVE, true);
        level.setBlock(pos, state, 3);

        String teamName = resolveTeamTag(player);
        float hp = Wave8Config.PSYCH_STATION_HP.get().floatValue();
        SanityStationData.get(level).addStation(pos, player.getUUID(), teamName, hp);

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        level.playSound(null, pos, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 0.75F, 1.45F);
        level.sendParticles(CALM_AURA, pos.getX() + 0.5, pos.getY() + 0.45, pos.getZ() + 0.5, 12, 0.35, 0.2, 0.35, 0.02);
        player.displayClientMessage(Component.translatable("msg.breachable.sanity_station_deployed"), true);
    }

    public static void cancelChannelDeployment(ServerLevel level, ServerPlayer player, boolean notify) {
        PendingStation removed = CHANNELED.remove(player.getUUID());
        if (removed != null && notify) {
            player.displayClientMessage(Component.translatable("msg.breachable.sanity_station_canceled"), true);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.PSYCH_ENABLED.get()) return;
        int tick = event.getServer().getTickCount();
        if (tick % 10 != 0) return; // Run every 0.5 seconds

        double radius = Wave8Config.PSYCH_STATION_RADIUS.get();
        double radiusSq = radius * radius;
        float regenHalfSec = Wave8Config.PSYCH_STATION_REGEN_PER_SEC.get().floatValue() * 0.5f;

        for (ServerLevel level : event.getServer().getAllLevels()) {
            SanityStationData data = SanityStationData.get(level);
            if (data.getCount() == 0) continue;
            long gameTime = level.getGameTime();

            for (SanityStationData.StationEntry entry : data.getAll()) {
                BlockState bs = level.getBlockState(entry.pos);
                if (!(bs.getBlock() instanceof SanityStationBlock)) {
                    data.removeStation(entry.pos);
                    continue;
                }
                BlockPos below = entry.pos.below();
                if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
                    destroyStation(level, entry.pos, true);
                    continue;
                }

                boolean empDisabled = entry.empDisabledUntilTick > gameTime;
                boolean currentlyActive = bs.getValue(SanityStationBlock.ACTIVE);
                if (currentlyActive == empDisabled) {
                    level.setBlock(entry.pos, bs.setValue(SanityStationBlock.ACTIVE, !empDisabled), 3);
                }

                Vec3 center = Vec3.atCenterOf(entry.pos);
                if (empDisabled) {
                    level.sendParticles(ParticleTypes.ELECTRIC_SPARK, center.x, entry.pos.getY() + 0.4, center.z, 3, 0.18, 0.12, 0.18, 0.04);
                    continue;
                }

                if (tick % 20 == 0) {
                    level.sendParticles(CALM_AURA, center.x, entry.pos.getY() + 0.45, center.z, 4, 0.28, 0.18, 0.28, 0.01);
                }

                if (regenHalfSec <= 0.0f) continue;
                boolean oc = OverclockRelayManager.isPosOverclocked(level, entry.pos);
                double effRSq = oc ? (radius * 1.25) * (radius * 1.25) : radiusSq;
                float effRegen = oc ? regenHalfSec * 1.60F : regenHalfSec;

                for (ServerPlayer sp : level.players()) {
                    if (!sp.isAlive() || sp.isSpectator()) continue;
                    if (sp.position().distanceToSqr(center) > effRSq) continue;
                    if (!isFriendly(entry, sp)) continue;

                    float cur = SanityManager.getSanity(sp.getUUID());
                    if (cur < 1.0f) {
                        SanityManager.addSanitySilent(sp, effRegen);
                        if (tick % 20 == 0) {
                            level.sendParticles(CALM_AURA, sp.getX(), sp.getY() + 1.1, sp.getZ(), 2, 0.25, 0.25, 0.25, 0.01);
                        }
                    }
                }
            }
        }
    }

    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getLevel().isClientSide() || !(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos pos = event.getPos();
        if (!SanityStationData.get(level).isStation(pos)) return;
        destroyStation(level, pos, true);
        event.setCanceled(true);
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide() || !(event.getLevel() instanceof ServerLevel level)) return;
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;

        BlockPos pos = event.getPos();
        SanityStationData.StationEntry entry = SanityStationData.get(level).getStation(pos);
        if (entry == null) return;

        if (player.isShiftKeyDown() && entry.ownerUuid != null && entry.ownerUuid.equals(player.getUUID())) {
            destroyStation(level, pos, false);
            level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.7F, 1.15F);
            if (!player.getAbilities().instabuild) {
                ItemStack ret = new ItemStack(Breachable.SANITY_STATION_ITEM.get());
                if (!player.getInventory().add(ret)) {
                    player.drop(ret, false);
                }
            }
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        CHANNELED.remove(event.getEntity().getUUID());
    }

    public static boolean tryBulletHitAt(ServerLevel level, BlockPos pos, float bulletDamage) {
        SanityStationData data = SanityStationData.get(level);
        SanityStationData.StationEntry entry = data.getStation(pos);
        if (entry == null) return false;

        entry.hp -= Math.max(8.0F, bulletDamage);
        data.setDirty();
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5, 6, 0.16, 0.12, 0.16, 0.12);
        if (entry.hp <= 0.0F) {
            destroyStation(level, pos, true);
        } else {
            level.playSound(null, pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.4F, 1.75F);
        }
        return true;
    }

    public static void onExplosion(ServerLevel level, Vec3 center, float rawRadius) {
        SanityStationData data = SanityStationData.get(level);
        if (data.getCount() == 0) return;
        double rSq = (rawRadius + 1.5) * (rawRadius + 1.5);
        for (SanityStationData.StationEntry entry : data.getAll()) {
            if (Vec3.atCenterOf(entry.pos).distanceToSqr(center) <= rSq) {
                destroyStation(level, entry.pos, true);
            }
        }
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        SanityStationData data = SanityStationData.get(level);
        if (data.getCount() == 0) return 0;
        double rSq = radius * radius;
        long until = level.getGameTime() + Math.max(20, disableTicks);
        int affected = 0;
        for (SanityStationData.StationEntry entry : data.getAll()) {
            if (Vec3.atCenterOf(entry.pos).distanceToSqr(center) <= rSq) {
                entry.empDisabledUntilTick = Math.max(entry.empDisabledUntilTick, until);
                BlockState bs = level.getBlockState(entry.pos);
                if (bs.getBlock() instanceof SanityStationBlock) {
                    level.setBlock(entry.pos, bs.setValue(SanityStationBlock.ACTIVE, false), 3);
                }
                affected++;
            }
        }
        if (affected > 0) data.setDirty();
        return affected;
    }

    public static void onBlockBreak(ServerLevel level, BlockPos pos) {
        SanityStationData.get(level).removeStation(pos);
    }

    public static int clearAll(ServerLevel level) {
        SanityStationData data = SanityStationData.get(level);
        int count = data.getCount();
        for (SanityStationData.StationEntry entry : data.getAll()) {
            if (level.getBlockState(entry.pos).getBlock() instanceof SanityStationBlock) {
                level.setBlock(entry.pos, Blocks.AIR.defaultBlockState(), 3);
            }
        }
        data.clearAll();
        ResourceKey<Level> dim = level.dimension();
        CHANNELED.entrySet().removeIf(e -> e.getValue().dimension.equals(dim));
        return count;
    }

    private static void destroyStation(ServerLevel level, BlockPos pos, boolean fx) {
        SanityStationData.get(level).removeStation(pos);
        if (level.getBlockState(pos).getBlock() instanceof SanityStationBlock) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }
        if (fx) {
            level.playSound(null, pos, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.85F, 0.85F);
            level.playSound(null, pos, SoundEvents.ANVIL_DESTROY, SoundSource.BLOCKS, 0.55F, 1.35F);
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_BLOCK.defaultBlockState()),
                    pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5, 14, 0.25, 0.16, 0.25, 0.14
            );
        }
    }

    private static String resolveTeamTag(ServerPlayer player) {
        String side = MatchManager.getPlayerTeam(player.getUUID());
        if (side.equals("ATK") || side.equals("DEF")) return side;
        Team team = player.getTeam();
        return team != null ? team.getName() : "";
    }

    private static boolean isFriendly(SanityStationData.StationEntry entry, Player p) {
        if (entry.ownerUuid != null && entry.ownerUuid.equals(p.getUUID())) return true;
        if (!entry.teamName.isEmpty()) {
            String mSide = MatchManager.getPlayerTeam(p.getUUID());
            if (!mSide.isEmpty() && entry.teamName.equals(mSide)) return true;
            Team t = p.getTeam();
            if (t != null && entry.teamName.equals(t.getName())) return true;
        }
        return false;
    }
}
