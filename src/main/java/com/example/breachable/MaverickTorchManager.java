package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class MaverickTorchManager {
    private static final class DwellState {
        BlockPos targetBlock;
        double currentDepthBits;
        long lastTick;
    }

    private static final Map<UUID, DwellState> PLAYER_DWELL = new HashMap<>();
    private static final Map<Long, Integer> FALLBACK_MELT = new HashMap<>();
    private static final Map<UUID, Long> LAST_BURN_DAMAGE = new HashMap<>();
    private static final Map<UUID, Long> LAST_SHOCK_TICK = new HashMap<>();

    private MaverickTorchManager() {}

    public static void clearStates() {
        PLAYER_DWELL.clear();
        FALLBACK_MELT.clear();
        LAST_BURN_DAMAGE.clear();
        LAST_SHOCK_TICK.clear();
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.MAVERICK_ENABLED.get()) return;
        long tick = event.getServer().getTickCount();
        if (tick % 2 != 0) return;

        double reach = Wave8Config.MAVERICK_REACH_BLOCKS.get();
        int fuelInterval = Math.max(1, Wave8Config.MAVERICK_FUEL_CONSUME_INTERVAL_TICKS.get());
        float soundVol = Wave8Config.MAVERICK_SOUND_VOLUME.get().floatValue();

        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            if (!player.isUsingItem()) {
                PLAYER_DWELL.remove(player.getUUID());
                continue;
            }
            ItemStack useStack = player.getUseItem();
            if (!(useStack.getItem() instanceof MaverickTorchItem)) {
                PLAYER_DWELL.remove(player.getUUID());
                continue;
            }

            if (!player.getAbilities().instabuild) {
                if (useStack.getDamageValue() >= useStack.getMaxDamage() - 1) {
                    player.stopUsingItem();
                    PLAYER_DWELL.remove(player.getUUID());
                    player.displayClientMessage(Component.translatable("msg.breachable.maverick_empty"), true);
                    continue;
                }
                if (tick % fuelInterval == 0) {
                    EquipmentSlot slot = player.getUsedItemHand() == InteractionHand.MAIN_HAND
                            ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND;
                    useStack.hurtAndBreak(1, player, slot);
                }
            }

            ServerLevel level = player.serverLevel();
            Vec3 eye = player.getEyePosition();
            Vec3 look = player.getLookAngle().normalize();
            Vec3 end = eye.add(look.scale(reach));

            if (tryBurnEntity(level, player, eye, end, tick)) {
                spawnTorchJet(level, eye, look, 1.4);
                continue;
            }

            BlockHitResult hit = level.clip(new ClipContext(
                    eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
            ));

            if (hit.getType() != HitResult.Type.BLOCK) {
                PLAYER_DWELL.remove(player.getUUID());
                spawnTorchJet(level, eye, look, 1.3);
                if (tick % 8 == 0 && soundVol > 0.0f) {
                    level.playSound(null, player.blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, soundVol * 0.45f, 1.85f);
                }
                continue;
            }

            BlockPos pos = hit.getBlockPos();
            Vec3 hitLoc = hit.getLocation();
            BlockState state = level.getBlockState(pos);

            double hitDist = Math.max(0.35, eye.distanceTo(hitLoc));
            spawnTorchJet(level, eye, look, Math.min(hitDist, reach));
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, hitLoc.x, hitLoc.y, hitLoc.z, 2, 0.04, 0.04, 0.04, 0.01);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, hitLoc.x, hitLoc.y, hitLoc.z, 4, 0.06, 0.06, 0.06, 0.14);
            level.sendParticles(ParticleTypes.FLAME, hitLoc.x, hitLoc.y, hitLoc.z, 1, 0.03, 0.03, 0.03, 0.01);
            if (tick % 6 == 0) {
                level.sendParticles(ParticleTypes.SMOKE, hitLoc.x, hitLoc.y, hitLoc.z, 1, 0.05, 0.05, 0.05, 0.02);
                if (soundVol > 0.0f) {
                    level.playSound(null, pos, SoundEvents.BLASTFURNACE_FIRE_CRACKLE, SoundSource.BLOCKS, soundVol, 1.65f);
                    level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, soundVol * 0.7f, 1.75f);
                }
            }

            if (state.isAir() || state.getDestroySpeed(level, pos) < 0.0F) continue;
            if (MiraData.get(level).isMiraBlock(pos)) continue;

            boolean allowReinf = Wave8Config.MAVERICK_CAN_CUT_REINFORCED.get();
            boolean allowBarricade = Wave8Config.MAVERICK_CAN_CUT_BARRICADES.get();
            boolean allowCastle = Wave8Config.MAVERICK_CAN_CUT_CASTLE.get();

            boolean isReinforced = ReinforcementManager.isValidReinforcedBlock(level, pos);
            if (isReinforced && !allowReinf) continue;

            BarricadeData.BarricadeGroup barricade = BarricadeData.get(level).getAt(pos);
            if (barricade != null) {
                if (barricade.armored() && !allowCastle) continue;
                if (!barricade.armored() && !allowBarricade) continue;
            }

            float shockDmg = Wave8Config.MAVERICK_ELECTRIFIED_SELF_DAMAGE.get().floatValue();
            if (shockDmg > 0.0f && BanditManager.isBlockElectrified(level, pos)) {
                long lastShock = LAST_SHOCK_TICK.getOrDefault(player.getUUID(), -100L);
                if (tick - lastShock >= 16) {
                    LAST_SHOCK_TICK.put(player.getUUID(), tick);
                    player.hurt(level.damageSources().lightningBolt(), shockDmg);
                    level.sendParticles(ParticleTypes.ELECTRIC_SPARK, hitLoc.x, hitLoc.y, hitLoc.z, 10, 0.2, 0.2, 0.2, 0.2);
                }
            }

            DwellState dwell = PLAYER_DWELL.computeIfAbsent(player.getUUID(), k -> new DwellState());
            double maxDepthBits = Math.max(2.0, Wave8Config.MAVERICK_MAX_PIERCE_DEPTH.get() * 16.0);
            double stepBits = Math.max(0.5, Wave8Config.MAVERICK_PIERCE_STEP_PER_TICK.get() * 16.0);
            if (dwell.targetBlock == null || !dwell.targetBlock.equals(pos) || (tick - dwell.lastTick) > 8) {
                dwell.targetBlock = pos.immutable();
                dwell.currentDepthBits = Math.min(maxDepthBits, 3.0);
            } else {
                dwell.currentDepthBits = Math.min(maxDepthBits, dwell.currentDepthBits + stepBits);
            }
            dwell.lastTick = tick;

            double radiusBits = Math.max(1.5, Wave8Config.MAVERICK_CARVE_RADIUS_BLOCKS.get() * 16.0);
            boolean cbLoaded = BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits");

            if (cbLoaded) {
                ChiselCompat.carveTorchBeam(
                        level,
                        hitLoc.add(look.scale(0.02)),
                        look,
                        radiusBits,
                        dwell.currentDepthBits,
                        allowReinf,
                        allowBarricade,
                        allowCastle,
                        player
                );
                continue;
            }

            if (!Wave8Config.MAVERICK_NO_CB_FALLBACK_BREAK.get()) continue;
            long key = pos.asLong();
            int progress = FALLBACK_MELT.getOrDefault(key, 0) + 1;
            int needed = isReinforced
                    ? Wave8Config.MAVERICK_NO_CB_REINFORCED_TICKS.get()
                    : Wave8Config.MAVERICK_NO_CB_SOFT_TICKS.get();
            if (progress >= needed) {
                FALLBACK_MELT.remove(key);
                ResetData.recordOriginal(level, pos);
                if (isReinforced) {
                    ReinforcementData.get(level).removeBlock(pos);
                }
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                level.playSound(null, pos, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.55f, 1.35f);
            } else {
                FALLBACK_MELT.put(key, progress);
            }
        }
    }

    private static boolean tryBurnEntity(ServerLevel level, ServerPlayer shooter, Vec3 eye, Vec3 end, long tick) {
        float dmg = Wave8Config.MAVERICK_ENTITY_BURN_DAMAGE.get().floatValue();
        if (dmg <= 0.0f) return false;

        double reach = Wave8Config.MAVERICK_REACH_BLOCKS.get();
        AABB search = new AABB(eye, end).inflate(0.35);
        LivingEntity closest = null;
        double bestDist = reach + 0.2;
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, search)) {
            if (target == shooter || !target.isAlive() || target.isSpectator()) continue;
            var hitOpt = target.getBoundingBox().inflate(0.22).clip(eye, end);
            if (hitOpt.isPresent()) {
                double d = eye.distanceTo(hitOpt.get());
                if (d < bestDist) {
                    bestDist = d;
                    closest = target;
                }
            }
        }
        if (closest == null) return false;

        int interval = Math.max(1, Wave8Config.MAVERICK_ENTITY_BURN_INTERVAL_TICKS.get());
        long last = LAST_BURN_DAMAGE.getOrDefault(closest.getUUID(), -100L);
        if (tick - last >= interval) {
            LAST_BURN_DAMAGE.put(closest.getUUID(), tick);
            closest.hurt(level.damageSources().inFire(), dmg);
            float fireSec = Wave8Config.MAVERICK_ENTITY_IGNITE_SECONDS.get().floatValue();
            if (fireSec > 0.0f) {
                closest.igniteForSeconds(fireSec);
            }
            Vec3 p = closest.position().add(0, closest.getBbHeight() * 0.6, 0);
            level.sendParticles(ParticleTypes.FLAME, p.x, p.y, p.z, 6, 0.2, 0.2, 0.2, 0.04);
            level.playSound(null, closest.blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.45f, 1.4f);
        }
        return true;
    }

    private static void spawnTorchJet(ServerLevel level, Vec3 eye, Vec3 look, double dist) {
        Vec3 right = look.cross(new Vec3(0, 1, 0));
        if (right.lengthSqr() > 1e-4) right = right.normalize();
        Vec3 nozzle = eye.add(look.scale(0.55)).add(right.scale(0.22)).add(0, -0.18, 0);
        Vec3 tip = eye.add(look.scale(dist));
        for (int i = 1; i <= 3; i++) {
            Vec3 pt = nozzle.lerp(tip, i / 3.5);
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, pt.x, pt.y, pt.z, 1, 0.015, 0.015, 0.015, 0.004);
        }
    }
}
