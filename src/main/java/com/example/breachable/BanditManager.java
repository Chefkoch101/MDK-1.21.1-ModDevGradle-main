package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;

public final class BanditManager {
    private static final Direction[] HORIZONTAL = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
    private static final Map<UUID, Long> LAST_SHOCK_TICK = new HashMap<>();
    private static final Map<ResourceKey<Level>, Map<BlockPos, Long>> EMP_DISABLED_UNTIL = new HashMap<>();

    private BanditManager() {}

    public static void clearEmpDisabled(ServerLevel level) {
        EMP_DISABLED_UNTIL.remove(level.dimension());
    }

    public static boolean isBatteryDisabled(ServerLevel level, BlockPos pos, long gameTime) {
        Map<BlockPos, Long> map = EMP_DISABLED_UNTIL.get(level.dimension());
        if (map == null) return false;
        Long until = map.get(pos);
        if (until == null) return false;
        if (gameTime >= until) {
            map.remove(pos);
            level.playSound(null, pos, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.BLOCKS, 0.55f, 1.55f);
            return false;
        }
        return true;
    }

    public static int disableInRadius(ServerLevel level, Vec3 center, double radius, int disableTicks, boolean destroy) {
        BanditData data = BanditData.get(level);
        double radiusSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        Map<BlockPos, Long> map = EMP_DISABLED_UNTIL.computeIfAbsent(level.dimension(), k -> new HashMap<>());
        int count = 0;

        for (BlockPos pos : data.getAllBatteries()) {
            if (Vec3.atCenterOf(pos).distanceToSqr(center) > radiusSq) continue;
            count++;
            if (destroy) {
                destroyBattery(level, pos, false);
            } else {
                map.put(pos.immutable(), until);
                level.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + 0.45, pos.getZ() + 0.5, 10, 0.2, 0.15, 0.2, 0.03);
                level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.7f, 1.4f);
            }
        }
        return count;
    }

    public static boolean isBlockElectrified(ServerLevel level, BlockPos targetPos) {
        if (ElectroClawManager.isBlockElectrified(level, targetPos)) {
            return true;
        }
        long gameTime = level.getServer().getTickCount();
        for (BlockPos batPos : BanditData.get(level).getAllBatteries()) {
            if (isBatteryDisabled(level, batPos, gameTime)) continue;
            if (batPos.equals(targetPos)) return true;
            if (collectElectrifiedBlocks(level, batPos).contains(targetPos)) return true;
        }
        return false;
    }

    public static boolean tryPlaceBattery(
            ServerLevel level,
            Player player,
            BlockPos clickedPos,
            Direction clickedFace,
            ItemStack stack
    ) {
        BlockPos placePos;
        Direction preferredWallDir = null;

        if (clickedFace == Direction.UP) {
            placePos = clickedPos.above();
        } else if (clickedFace.getAxis().isHorizontal()) {
            placePos = clickedPos.relative(clickedFace);
            preferredWallDir = clickedFace.getOpposite();
        } else {
            return false;
        }

        if (!level.getBlockState(placePos).canBeReplaced()) return false;
        if (BanditData.get(level).isBattery(placePos)
                || BarricadeData.get(level).isBarricade(placePos)
                || ShieldData.get(level).isShieldBlock(placePos)
                || RazorWireData.get(level).isWire(placePos)) {
            return false;
        }

        BlockPos below = placePos.below();
        if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return false;

        Direction wallDir = preferredWallDir != null ? preferredWallDir : findAdjacentElectrifiableDir(level, placePos);
        if (wallDir == null) {
            wallDir = player.getDirection();
        }

        if (BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            ChiselCompat.placeBanditBatteryModel(level, placePos, wallDir);
        } else {
            level.setBlock(placePos, Blocks.COPPER_BLOCK.defaultBlockState(), 3);
        }

        BanditData.get(level).addBattery(placePos);

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        level.playSound(null, placePos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.9f, 1.1f);
        level.playSound(null, placePos, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.BLOCKS, 0.7f, 1.5f);

        Set<BlockPos> electrified = collectElectrifiedBlocks(level, placePos);
        if (!electrified.isEmpty() && BreachConfig.BANDIT_DESTROY_THERMITE.get()) {
            ThermiteManager.zapThermiteOnBlocks(level, electrified);
            BreachChargeManager.zapChargesOnBlocks(level, electrified);
        }

        return true;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        long gameTime = event.getServer().getTickCount();
        if (gameTime % 4 != 0) return;

        for (ServerLevel level : event.getServer().getAllLevels()) {
            BanditData data = BanditData.get(level);
            List<BlockPos> batteries = data.getAllBatteries();
            if (batteries.isEmpty()) continue;

            RazorWireData wireData = RazorWireData.get(level);
            Set<BlockPos> allElectrified = new HashSet<>();
            BlockPos activeSoundSource = null;

            for (BlockPos batPos : batteries) {
                BlockState state = level.getBlockState(batPos);
                BlockPos below = batPos.below();

                if (state.isAir() || !level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
                    destroyBattery(level, batPos, false);
                    continue;
                }

                if (isBatteryDisabled(level, batPos, gameTime)) {
                    if (gameTime % 8 == 0) {
                        level.sendParticles(
                                ParticleTypes.SMOKE,
                                batPos.getX() + 0.5, batPos.getY() + 0.45, batPos.getZ() + 0.5,
                                2, 0.12, 0.1, 0.12, 0.02
                        );
                    }
                    continue;
                }

                if (activeSoundSource == null) activeSoundSource = batPos;

                if (gameTime % 8 == 0) {
                    level.sendParticles(
                            ParticleTypes.ELECTRIC_SPARK,
                            batPos.getX() + 0.5, batPos.getY() + 0.42, batPos.getZ() + 0.5,
                            3, 0.18, 0.08, 0.18, 0.08
                    );
                }

                allElectrified.add(batPos);
                allElectrified.addAll(collectElectrifiedBlocks(level, batPos));
            }

            if (allElectrified.isEmpty()) continue;

            if (BreachConfig.BANDIT_DESTROY_THERMITE.get()) {
                ThermiteManager.zapThermiteOnBlocks(level, allElectrified);
                BreachChargeManager.zapChargesOnBlocks(level, allElectrified);
            }

            if (gameTime % 8 == 0) {
                int sparkLimit = 0;
                for (BlockPos p : allElectrified) {
                    if (data.isBattery(p)) continue;
                    if (sparkLimit++ > 28) break;
                    boolean isWire = wireData.isWire(p);
                    level.sendParticles(
                            ParticleTypes.ELECTRIC_SPARK,
                            p.getX() + 0.5, p.getY() + (isWire ? 0.22 : 0.5), p.getZ() + 0.5,
                            2, 0.42, isWire ? 0.12 : 0.42, 0.42, 0.06
                    );
                }
            }
            if (gameTime % 24 == 0 && activeSoundSource != null) {
                level.playSound(null, activeSoundSource, SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS, 0.35f, 1.85f);
            }

            boolean anyBatteryOverclocked = false;
            for (BlockPos bp : batteries) {
                if (OverclockRelayManager.isPosOverclocked(level, bp)) { anyBatteryOverclocked = true; break; }
            }
            float shockDamage = BreachConfig.BANDIT_SHOCK_DAMAGE.get().floatValue() * (anyBatteryOverclocked ? 1.50F : 1.0F);
            int shockInterval = anyBatteryOverclocked ? Math.max(4, Math.round(BreachConfig.BANDIT_SHOCK_INTERVAL_TICKS.get() * 0.65F)) : BreachConfig.BANDIT_SHOCK_INTERVAL_TICKS.get();
            if (shockDamage > 0f) {
                for (BlockPos p : allElectrified) {
                    AABB touchBox = new AABB(p).inflate(0.14);
                    for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, touchBox)) {
                        if (!entity.isAlive() || entity.isSpectator()) continue;
                        long last = LAST_SHOCK_TICK.getOrDefault(entity.getUUID(), -100L);
                        if (gameTime - last < shockInterval) continue;
                        LAST_SHOCK_TICK.put(entity.getUUID(), gameTime);

                        entity.hurt(level.damageSources().lightningBolt(), shockDamage);
                        Vec3 center = entity.position().add(0, entity.getBbHeight() * 0.5, 0);
                        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, center.x, center.y, center.z, 10, 0.25, 0.35, 0.25, 0.2);
                        level.playSound(null, entity.blockPosition(), SoundEvents.FIREWORK_ROCKET_TWINKLE, SoundSource.BLOCKS, 0.6f, 1.7f);
                    }
                }
            }
        }
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        if (!player.isShiftKeyDown()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        if (!BanditData.get(level).isBattery(pos)) return;

        destroyBattery(level, pos, true);

        if (BreachConfig.BANDIT_RETURN_ON_PICKUP.get() && !player.getAbilities().instabuild) {
            ItemStack returned = new ItemStack(Breachable.BANDIT_BATTERY_ITEM.get());
            if (!player.getInventory().add(returned)) {
                player.drop(returned, false);
            }
        }

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        if (!BanditData.get(level).isBattery(pos)) return;

        event.setCanceled(true);
        destroyBattery(level, pos, false);
    }

    public static boolean tryDestroyBatteryAt(ServerLevel level, BlockPos pos) {
        if (!BanditData.get(level).isBattery(pos)) return false;
        destroyBattery(level, pos, false);
        return true;
    }

    public static void onExplosion(ServerLevel level, Vec3 center, float rawRadius) {
        ElectroClawManager.onExplosion(level, center, rawRadius);
        EchoVisorManager.onExplosion(level, center, rawRadius);
        BanditData data = BanditData.get(level);
        double maxDist = Math.max(2.0, rawRadius * 0.85);
        for (BlockPos pos : data.getAllBatteries()) {
            if (Vec3.atCenterOf(pos).distanceTo(center) <= maxDist) {
                destroyBattery(level, pos, false);
            }
        }
    }

    public static void destroyBattery(ServerLevel level, BlockPos pos, boolean pickup) {
        Map<BlockPos, Long> map = EMP_DISABLED_UNTIL.get(level.dimension());
        if (map != null) map.remove(pos);

        BanditData.get(level).removeBattery(pos);
        if (!level.getBlockState(pos).isAir()) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }
        level.sendParticles(
                ParticleTypes.ELECTRIC_SPARK,
                pos.getX() + 0.5, pos.getY() + 0.35, pos.getZ() + 0.5,
                pickup ? 6 : 22, 0.25, 0.2, 0.25, 0.25
        );
        if (!pickup) {
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_BLOCK.defaultBlockState()),
                    pos.getX() + 0.5, pos.getY() + 0.35, pos.getZ() + 0.5,
                    12, 0.25, 0.2, 0.25, 0.15
            );
            level.playSound(null, pos, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 1.0f, 0.85f);
        } else {
            level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.8f, 1.2f);
        }
    }

    private static Direction findAdjacentElectrifiableDir(ServerLevel level, BlockPos batPos) {
        ReinforcementData rData = ReinforcementData.get(level);
        BarricadeData bData = BarricadeData.get(level);
        RazorWireData wData = RazorWireData.get(level);
        boolean allowCastle = BreachConfig.BANDIT_ELECTRIFY_CASTLE.get();
        boolean allowWire = BreachConfig.RAZOR_WIRE_ELECTRIFY_BY_BANDIT.get();

        for (Direction dir : HORIZONTAL) {
            BlockPos adj = batPos.relative(dir);
            if (rData.isReinforced(adj)) return dir;
            if (allowCastle) {
                BarricadeData.BarricadeGroup g = bData.getAt(adj);
                if (g != null && g.armored()) return dir;
            }
            if (allowWire && wData.isWire(adj)) return dir;
        }
        return null;
    }

    private static Set<BlockPos> collectElectrifiedBlocks(ServerLevel level, BlockPos batPos) {
        Set<BlockPos> result = new HashSet<>();
        ReinforcementData rData = ReinforcementData.get(level);
        BarricadeData bData = BarricadeData.get(level);
        RazorWireData wData = RazorWireData.get(level);
        boolean allowCastle = BreachConfig.BANDIT_ELECTRIFY_CASTLE.get();
        boolean allowWire = BreachConfig.RAZOR_WIRE_ELECTRIFY_BY_BANDIT.get();

        Queue<BlockPos> wireQueue = allowWire ? new ArrayDeque<>() : null;
        int wireCount = 0;

        for (Direction dir : HORIZONTAL) {
            BlockPos adj = batPos.relative(dir);
            ReinforcementData.ReinforcementGroup rGroup = rData.getAt(adj);
            if (rGroup != null) {
                result.addAll(rGroup.blocks());
            }
            if (allowCastle) {
                BarricadeData.BarricadeGroup bGroup = bData.getAt(adj);
                if (bGroup != null && bGroup.armored()) {
                    result.addAll(bGroup.blocks());
                }
            }
            if (allowWire && wData.isWire(adj) && result.add(adj.immutable())) {
                wireQueue.add(adj.immutable());
                wireCount++;
            }
        }

        // Connected razor wire clusters (up to 8 blocks) share power from a single battery
        if (wireQueue != null) {
            while (!wireQueue.isEmpty() && wireCount < 8) {
                BlockPos cur = wireQueue.poll();
                for (Direction dir : HORIZONTAL) {
                    BlockPos next = cur.relative(dir).immutable();
                    if (wData.isWire(next) && result.add(next)) {
                        wireQueue.add(next);
                        wireCount++;
                        if (wireCount >= 8) break;
                    }
                }
            }
        }

        return result;
    }
}