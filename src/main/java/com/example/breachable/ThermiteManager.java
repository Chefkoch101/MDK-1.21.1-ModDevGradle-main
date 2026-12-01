package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class ThermiteManager {
    private static final List<ActiveThermite> ACTIVE_CHARGES = new ArrayList<>();

    private static final class ActiveThermite {
        final ResourceKey<Level> dimension;
        @Nullable final UUID ownerUuid;
        final BlockPos anchor;
        final Direction clickedFace;
        final Direction inward;
        final Direction uDir;
        final Direction vDir;
        final int uMin;
        final int uMax;
        final int vMin;
        final int vMax;
        final int depth;
        final int totalBurnTicks;
        int ticksElapsed = 0;

        ActiveThermite(
                ResourceKey<Level> dimension,
                @Nullable UUID ownerUuid,
                BlockPos anchor,
                Direction clickedFace,
                Direction uDir,
                Direction vDir,
                int width,
                int height,
                int depth,
                int totalBurnTicks
        ) {
            this.dimension = dimension;
            this.ownerUuid = ownerUuid;
            this.anchor = anchor.immutable();
            this.clickedFace = clickedFace;
            this.inward = clickedFace.getOpposite();
            this.uDir = uDir;
            this.vDir = vDir;
            this.uMin = -(width - 1) / 2;
            this.uMax = this.uMin + width - 1;
            this.vMin = -(height - 1) / 2;
            this.vMax = this.vMin + height - 1;
            this.depth = depth;
            this.totalBurnTicks = totalBurnTicks;
        }
    }

    private ThermiteManager() {}

    public static void clearActiveCharges(ServerLevel level) {
        ACTIVE_CHARGES.removeIf(charge -> charge.dimension.equals(level.dimension()));
    }

    public static void zapThermiteOnBlocks(ServerLevel level, Set<BlockPos> electrifiedBlocks) {
        if (ACTIVE_CHARGES.isEmpty() || electrifiedBlocks.isEmpty()) return;

        Iterator<ActiveThermite> it = ACTIVE_CHARGES.iterator();
        while (it.hasNext()) {
            ActiveThermite charge = it.next();
            if (!charge.dimension.equals(level.dimension())) continue;

            boolean hit = electrifiedBlocks.contains(charge.anchor);
            if (!hit) {
                outer:
                for (int d = 0; d < charge.depth; d++) {
                    for (int u = charge.uMin; u <= charge.uMax; u++) {
                        for (int v = charge.vMin; v <= charge.vMax; v++) {
                            BlockPos p = offsetPos(charge.anchor, charge.uDir, u, charge.vDir, v, charge.inward, d);
                            if (electrifiedBlocks.contains(p)) {
                                hit = true;
                                break outer;
                            }
                        }
                    }
                }
            }

            if (hit) {
                cancelWithSparks(level, charge);
                it.remove();
            }
        }
    }

    public static void jamThermiteInRadius(ServerLevel level, BlockPos jammerPos, double radius) {
        if (ACTIVE_CHARGES.isEmpty()) return;
        double radiusSq = radius * radius;
        Vec3 center = Vec3.atCenterOf(jammerPos);

        Iterator<ActiveThermite> it = ACTIVE_CHARGES.iterator();
        while (it.hasNext()) {
            ActiveThermite charge = it.next();
            if (!charge.dimension.equals(level.dimension())) continue;
            if (Vec3.atCenterOf(charge.anchor).distanceToSqr(center) <= radiusSq) {
                cancelWithSparks(level, charge);
                it.remove();
            }
        }
    }

    private static void cancelWithSparks(ServerLevel level, ActiveThermite charge) {
        Vec3 front = Vec3.atCenterOf(charge.anchor)
                .add(Vec3.atLowerCornerOf(charge.clickedFace.getNormal()).scale(0.6));
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, front.x, front.y, front.z, 26, 0.35, 0.35, 0.35, 0.3);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, front.x, front.y, front.z, 10, 0.25, 0.25, 0.25, 0.05);
        level.playSound(null, charge.anchor, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0f, 1.35f);
        level.playSound(null, charge.anchor, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.9f, 0.8f);
    }

    public static boolean tryPlaceThermite(
            ServerLevel level,
            Player player,
            BlockPos clickedPos,
            Direction clickedFace,
            ItemStack stack
    ) {
        BlockState state = level.getBlockState(clickedPos);
        if (!canThermiteAffect(level, clickedPos, state)) {
            return false;
        }

        if (BreachConfig.MUTE_BLOCK_THERMITE.get() && MuteManager.isBlockJammed(level, clickedPos)) {
            player.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
            level.playSound(null, clickedPos, SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.BLOCKS, 0.8f, 0.6f);
            return false;
        }

        for (ActiveThermite active : ACTIVE_CHARGES) {
            if (active.dimension.equals(level.dimension()) && active.anchor.equals(clickedPos)) {
                return false;
            }
        }

        int width = BreachConfig.THERMITE_WIDTH.get();
        int height = BreachConfig.THERMITE_HEIGHT.get();
        int depth = BreachConfig.THERMITE_DEPTH.get();
        int burnTicks = BreachConfig.THERMITE_BURN_TICKS.get();

        Direction uDir;
        Direction vDir;
        if (clickedFace.getAxis().isHorizontal()) {
            uDir = clickedFace.getClockWise();
            vDir = Direction.UP;
        } else {
            uDir = player.getDirection().getClockWise();
            vDir = player.getDirection();
            height = width;
        }

        ACTIVE_CHARGES.add(new ActiveThermite(
                level.dimension(),
                player.getUUID(),
                clickedPos,
                clickedFace,
                uDir,
                vDir,
                width,
                height,
                depth,
                burnTicks
        ));

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        level.playSound(null, clickedPos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 1.0f, 0.75f);
        level.playSound(null, clickedPos, SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 0.9f, 1.25f);
        return true;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (ACTIVE_CHARGES.isEmpty()) return;

        List<ActiveThermite> readyToDetonate = null;
        Iterator<ActiveThermite> it = ACTIVE_CHARGES.iterator();
        while (it.hasNext()) {
            ActiveThermite charge = it.next();
            ServerLevel level = event.getServer().getLevel(charge.dimension);
            if (level == null) {
                it.remove();
                continue;
            }

            if (level.getBlockState(charge.anchor).isAir()) {
                level.playSound(null, charge.anchor, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.7f, 1.2f);
                it.remove();
                continue;
            }

            charge.ticksElapsed++;
            spawnBurnEffects(level, charge);

            if (charge.ticksElapsed >= charge.totalBurnTicks) {
                if (readyToDetonate == null) readyToDetonate = new ArrayList<>();
                readyToDetonate.add(charge);
                it.remove();
            }
        }

        if (readyToDetonate != null) {
            for (ActiveThermite charge : readyToDetonate) {
                ServerLevel level = event.getServer().getLevel(charge.dimension);
                if (level != null) {
                    detonate(level, charge);
                }
            }
        }
    }

    private static void spawnBurnEffects(ServerLevel level, ActiveThermite charge) {
        double progress = (double) charge.ticksElapsed / Math.max(1, charge.totalBurnTicks);

        double uSpan = (charge.uMax - charge.uMin + 1);
        double vSpan = (charge.vMax - charge.vMin + 1);
        double perimeter = 2.0 * (uSpan + vSpan);

        for (int sparkIdx = 0; sparkIdx < 2; sparkIdx++) {
            double p = ((progress * 2.5 + sparkIdx * 0.5) % 1.0) * perimeter;
            double uPos;
            double vPos;
            if (p < uSpan) {
                uPos = charge.uMin - 0.5 + p;
                vPos = charge.vMax + 0.5;
            } else if (p < uSpan + vSpan) {
                uPos = charge.uMax + 0.5;
                vPos = charge.vMax + 0.5 - (p - uSpan);
            } else if (p < 2 * uSpan + vSpan) {
                uPos = charge.uMax + 0.5 - (p - uSpan - vSpan);
                vPos = charge.vMin - 0.5;
            } else {
                uPos = charge.uMin - 0.5;
                vPos = charge.vMin - 0.5 + (p - 2 * uSpan - vSpan);
            }

            Vec3 base = Vec3.atCenterOf(charge.anchor)
                    .add(Vec3.atLowerCornerOf(charge.uDir.getNormal()).scale(uPos))
                    .add(Vec3.atLowerCornerOf(charge.vDir.getNormal()).scale(vPos));

            Vec3 front = base.add(Vec3.atLowerCornerOf(charge.clickedFace.getNormal()).scale(0.56));
            Vec3 back = base.add(Vec3.atLowerCornerOf(charge.inward.getNormal()).scale(charge.depth - 0.44));

            for (Vec3 pt : new Vec3[]{front, back}) {
                level.sendParticles(ParticleTypes.FLAME, pt.x, pt.y, pt.z, 2, 0.05, 0.05, 0.05, 0.02);
                level.sendParticles(ParticleTypes.LAVA, pt.x, pt.y, pt.z, 1, 0.04, 0.04, 0.04, 0.06);
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pt.x, pt.y, pt.z, 2, 0.08, 0.08, 0.08, 0.12);
                if (charge.ticksElapsed % 2 == 0) {
                    level.sendParticles(ParticleTypes.SMOKE, pt.x, pt.y, pt.z, 1, 0.06, 0.06, 0.06, 0.03);
                }
            }
        }

        Vec3 centerFront = Vec3.atCenterOf(charge.anchor)
                .add(Vec3.atLowerCornerOf(charge.clickedFace.getNormal()).scale(0.56));
        level.sendParticles(ParticleTypes.FLAME, centerFront.x, centerFront.y, centerFront.z, 2, 0.12, 0.12, 0.12, 0.01);

        if (charge.ticksElapsed % 6 == 0) {
            float pitch = 0.75f + (float) progress * 0.9f;
            level.playSound(null, charge.anchor, SoundEvents.BLASTFURNACE_FIRE_CRACKLE, SoundSource.BLOCKS, 1.1f, pitch);
        }
        if (charge.ticksElapsed % 10 == 0) {
            float pitch = 1.2f + (float) progress * 0.6f;
            level.playSound(null, charge.anchor, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.45f, pitch);
        }
    }

    private static void detonate(ServerLevel level, ActiveThermite charge) {
        Player owner = charge.ownerUuid != null ? level.getPlayerByUUID(charge.ownerUuid) : null;
        float thermitePen = BreachConfig.THERMITE_PENETRATION.get().floatValue();
        boolean allowUnconfigured = BreachConfig.THERMITE_BREACH_UNCONFIGURED.get();
        boolean dropBlocks = BreachConfig.DROP_BLOCKS.get();

        BlockHealthData healthData = BlockHealthData.get(level);
        BarricadeData barricadeData = BarricadeData.get(level);
        ReinforcementData reinforcementData = ReinforcementData.get(level);
        MiraData miraData = MiraData.get(level);
        ShieldData shieldData = ShieldData.get(level);
        Set<Integer> barricadesToShatter = new HashSet<>();

        for (int d = 0; d < charge.depth; d++) {
            for (int u = charge.uMin; u <= charge.uMax; u++) {
                for (int v = charge.vMin; v <= charge.vMax; v++) {
                    BlockPos pos = offsetPos(charge.anchor, charge.uDir, u, charge.vDir, v, charge.inward, d);
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) continue;

                    ShieldData.PlacedShield shield = shieldData.getAt(pos);
                    if (shield != null) {
                        ShieldManager.destroyShield(level, shield.id(), false);
                        continue;
                    }

                    BarricadeData.BarricadeGroup group = barricadeData.getAt(pos);
                    if (group != null) {
                        barricadesToShatter.add(group.id());
                        continue;
                    }

                    if (!canThermiteAffect(level, pos, state)) continue;

                    ResetData.recordOriginal(level, pos);
                    boolean wasReinforced = ReinforcementManager.isValidReinforcedBlock(level, pos);
                    boolean wasMira = miraData.isMiraBlock(pos);
                    if (wasReinforced) reinforcementData.removeBlock(pos);
                    if (wasMira) miraData.removeBlock(pos);

                    healthData.remove(pos);
                    level.destroyBlockProgress(pos.hashCode(), pos, -1);
                    level.destroyBlock(pos, !(wasReinforced || wasMira) && dropBlocks, owner);
                    level.sendParticles(
                            new BlockParticleOption(ParticleTypes.BLOCK, state),
                            pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                            12, 0.35, 0.35, 0.35, 0.22
                    );
                }
            }
        }

        for (int id : barricadesToShatter) {
            BarricadeManager.shatterBarricade(level, barricadeData, id, false);
        }

        double borderBits = BreachConfig.THERMITE_BORDER_CARVE_BITS.get();
        if (borderBits > 0.0 && BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            for (int d = 0; d < charge.depth; d++) {
                for (int u = charge.uMin - 1; u <= charge.uMax + 1; u++) {
                    for (int v = charge.vMin - 1; v <= charge.vMax + 1; v++) {
                        boolean onU = (u == charge.uMin - 1 || u == charge.uMax + 1);
                        boolean onV = (v == charge.vMin - 1 || v == charge.vMax + 1);
                        if (onU == onV) continue;

                        BlockPos pos = offsetPos(charge.anchor, charge.uDir, u, charge.vDir, v, charge.inward, d);
                        Direction towardHole;
                        if (u == charge.uMin - 1) towardHole = charge.uDir;
                        else if (u == charge.uMax + 1) towardHole = charge.uDir.getOpposite();
                        else if (v == charge.vMin - 1) towardHole = charge.vDir;
                        else towardHole = charge.vDir.getOpposite();

                        ChiselCompat.carveThermiteRim(
                                level,
                                pos,
                                towardHole,
                                borderBits,
                                thermitePen,
                                allowUnconfigured,
                                owner
                        );
                    }
                }
            }
        }

        Vec3 blastCenter = Vec3.atCenterOf(charge.anchor);
        BanditManager.onExplosion(level, blastCenter, 3.0f);
        MuteManager.onExplosion(level, blastCenter, 3.0f);
        BreachChargeManager.onExplosion(level, blastCenter, 3.0f);
        RazorWireManager.onExplosion(level, blastCenter, 3.2f);
        ShieldManager.onExplosion(level, blastCenter, 3.2f, thermitePen);

        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, blastCenter.x, blastCenter.y, blastCenter.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.LAVA, blastCenter.x, blastCenter.y, blastCenter.z, 24, 0.8, 0.8, 0.8, 0.25);
        level.playSound(null, charge.anchor, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.6f, 0.9f);

        float entityDamage = BreachConfig.THERMITE_ENTITY_DAMAGE.get().floatValue();
        if (entityDamage > 0f) {
            double radius = 3.2;
            AABB box = new AABB(blastCenter, blastCenter).inflate(radius);
            for (LivingEntity living : level.getEntitiesOfClass(LivingEntity.class, box)) {
                double dist = living.position().add(0, living.getBbHeight() * 0.5, 0).distanceTo(blastCenter);
                if (dist > radius) continue;
                float falloff = (float) Math.max(0.2, 1.0 - (dist / radius));
                living.hurt(level.damageSources().explosion(owner, owner), entityDamage * falloff);
            }
        }
    }

    private static boolean canThermiteAffect(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.isAir()) return false;
        if (state.getDestroySpeed(level, pos) < 0f) return false;

        if (BarricadeData.get(level).isBarricade(pos)) return true;

        float pen = BreachConfig.THERMITE_PENETRATION.get().floatValue();
        if (ShieldData.get(level).isShieldBlock(pos)) {
            return pen >= BreachConfig.SHIELD_EXPLOSION_HARDNESS.get().floatValue();
        }
        if (MiraData.get(level).isMiraBlock(pos)) {
            return pen >= BreachConfig.MIRA_HARDNESS.get().floatValue();
        }
        if (ReinforcementManager.isValidReinforcedBlock(level, pos)) {
            return pen >= BreachConfig.REINFORCEMENT_HARDNESS.get().floatValue();
        }

        BreachConfig.BlockSpec spec = BreachConfig.getBlockSpec(state);
        if (spec != null) {
            return pen >= spec.hardness();
        }

        if (BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("chiselsandbits")) {
            return true;
        }

        return BreachConfig.THERMITE_BREACH_UNCONFIGURED.get();
    }

    private static BlockPos offsetPos(
            BlockPos origin,
            Direction uDir, int u,
            Direction vDir, int v,
            Direction dDir, int d
    ) {
        return origin.relative(uDir, u).relative(vDir, v).relative(dDir, d);
    }
}