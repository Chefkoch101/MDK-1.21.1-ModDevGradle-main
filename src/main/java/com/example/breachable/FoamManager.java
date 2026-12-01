package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.joml.Vector3f;

public final class FoamManager {
    private static final DustParticleOptions FOAM_PUFF =
            new DustParticleOptions(new Vector3f(0.95f, 0.87f, 0.48f), 1.4f);

    private FoamManager() {}

    public static BreachConfig.BlockSpec getFoamSpec() {
        return new BreachConfig.BlockSpec(
                BreachConfig.FOAM_HP.get().floatValue(),
                BreachConfig.FOAM_HARDNESS.get().floatValue()
        );
    }

    public static boolean isFoamMaterial(BlockState state) {
        return state.is(Blocks.SMOOTH_SANDSTONE) || state.is(Blocks.YELLOW_TERRACOTTA);
    }

    public static void deployFoam(ServerLevel level, Vec3 center, double radiusBlocks) {
        if (BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            ChiselCompat.placeFoamCluster(level, center, radiusBlocks);
        } else {
            placeFallbackFoam(level, center, radiusBlocks);
        }

        BlockPos soundPos = BlockPos.containing(center);
        level.sendParticles(FOAM_PUFF, center.x, center.y, center.z, 22, radiusBlocks * 0.45, radiusBlocks * 0.45, radiusBlocks * 0.45, 0.05);
        level.sendParticles(ParticleTypes.CLOUD, center.x, center.y, center.z, 8, radiusBlocks * 0.3, radiusBlocks * 0.3, radiusBlocks * 0.3, 0.03);
        level.playSound(null, soundPos, SoundEvents.HONEY_BLOCK_PLACE, SoundSource.BLOCKS, 1.1f, 0.9f);
        level.playSound(null, soundPos, SoundEvents.SLIME_SQUISH, SoundSource.BLOCKS, 0.9f, 0.75f);
    }

    private static void placeFallbackFoam(ServerLevel level, Vec3 center, double radiusBlocks) {
        int r = Mth.ceil(radiusBlocks);
        BlockPos origin = BlockPos.containing(center);
        FoamData foamData = FoamData.get(level);

        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos pos = origin.offset(dx, dy, dz);
                    if (Vec3.atCenterOf(pos).distanceTo(center) > radiusBlocks) continue;
                    if (!level.getBlockState(pos).canBeReplaced()) continue;
                    if (intersectsLivingEntity(level, pos)) continue;

                    ResetData.recordOriginal(level, pos);
                    level.setBlock(pos, Blocks.YELLOW_TERRACOTTA.defaultBlockState(), 3);
                    foamData.addFoamBlock(pos);
                }
            }
        }
    }

    public static boolean intersectsLivingEntity(ServerLevel level, BlockPos pos) {
        AABB box = new AABB(pos).deflate(0.05);
        return !level.getEntitiesOfClass(LivingEntity.class, box, e -> e.isAlive() && !e.isSpectator()).isEmpty();
    }
}