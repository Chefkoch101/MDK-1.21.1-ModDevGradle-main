package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server engine for the Kinetic Stone Disc (bulletproof expanding stone barrier):
 * - Expands flush onto any wall, doorway, floor, or ceiling on the exact 1/16 bit grid (zero stacking gap!).
 * - Supports clean stacking of multiple discs in the same BlockPos with independent hit tracking & surgical bit removal.
 * - Shatters cleanly after 3 melee hits (vanilla left-click OR TaCZ gun melee), 1 Breaching Hammer hit, or explosions.
 */
public final class KineticBarrierManager {
    private static final double DISC_HALF_THICK = 2.0 / 16.0; // exact 4 bits thick (0.25 blocks)
    private static final Map<UUID, Long> LAST_MELEE_TICK = new HashMap<>();

    private KineticBarrierManager() {}

    public static BreachConfig.BlockSpec getBarrierSpec() {
        return new BreachConfig.BlockSpec(450.0F, 90.0F);
    }

    /**
     * Reflection-safe hook into TaCZ's GunMeleeEvent so gun-bash / bayonet melee strikes
     * crack & shatter Kinetic Stone Barriers (and Snap Traps!) cleanly.
     */
    @SuppressWarnings("unchecked")
    public static void registerTaczMeleeHook() {
        if (!ModList.get().isLoaded("tacz")) return;
        String[] candidates = {
                "com.tacz.guns.api.event.common.GunMeleeEvent",
                "com.tacz.guns.api.event.server.GunMeleeEvent"
        };
        for (String className : candidates) {
            try {
                Class<?> rawCls = Class.forName(className);
                if (!Event.class.isAssignableFrom(rawCls)) continue;
                Class<? extends Event> eventCls = (Class<? extends Event>) rawCls;
                NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, eventCls, event -> {
                    try {
                        Object shooter = extractShooter(event);
                        if (shooter instanceof ServerPlayer player) {
                            handleTaczMelee(player);
                        }
                    } catch (Throwable ignored) {}
                });
                return;
            } catch (ClassNotFoundException ignored) {}
        }
    }

    @Nullable
    private static Object extractShooter(Event event) {
        String[] methodNames = { "getShooter", "getEntity", "getPlayer" };
        for (String name : methodNames) {
            try {
                Method m = event.getClass().getMethod(name);
                Object res = m.invoke(event);
                if (res != null) return res;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static void handleTaczMelee(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator()) return;
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();
        double reach = 3.85;
        Vec3 end = eye.add(look.scale(reach));

        // 1. Check OUTLINE clip first (gives exact 3D hit location for stacked discs!)
        BlockHitResult outlineHit = level.clip(new ClipContext(
                eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player
        ));
        if (outlineHit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = outlineHit.getBlockPos();
            if (KineticBarrierData.get(level).isBarrierBlock(pos)) {
                applyMeleeHit(level, player, pos, outlineHit.getLocation());
                return;
            }
            if (SnapTrapManager.tryMeleeHitAt(level, pos)) {
                return;
            }
        }

        // 2. Fallback COLLIDER clip + tight step-ray along the melee cone for thin 4-bit C&B barrier edges
        BlockHitResult colliderHit = level.clip(new ClipContext(
                eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
        ));
        if (colliderHit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = colliderHit.getBlockPos();
            if (KineticBarrierData.get(level).isBarrierBlock(pos)) {
                applyMeleeHit(level, player, pos, colliderHit.getLocation());
                return;
            }
        }

        double maxScan = (colliderHit.getType() == HitResult.Type.BLOCK)
                ? Math.min(reach, eye.distanceTo(colliderHit.getLocation()) + 0.35)
                : reach;
        KineticBarrierData data = KineticBarrierData.get(level);
        for (double d = 0.35; d <= maxScan; d += 0.25) {
            Vec3 sample = eye.add(look.scale(d));
            BlockPos bp = BlockPos.containing(sample);
            if (data.isBarrierBlock(bp)) {
                applyMeleeHit(level, player, bp, sample);
                return;
            }
            if (SnapTrapData.get(level).isTrap(bp)) {
                SnapTrapManager.tryMeleeHitAt(level, bp);
                return;
            }
        }
    }

    public static boolean deployBarrier(
            ServerLevel level,
            BlockPos hitPos,
            Direction hitFace,
            Vec3 hitLoc,
            @Nullable Entity owner
    ) {
        if (!Wave8Config.KINETIC_ENABLED.get()) return false;

        double radius = Wave8Config.KINETIC_RADIUS_BLOCKS.get();
        int maxHits = Math.max(1, Wave8Config.KINETIC_MELEE_HITS_TO_BREAK.get());

        // Snap the normal coordinate cleanly to the 1/16 bit grid and offset by exact halfThick (2/16 = 0.125)
        // so every disc sits 100% flush against the floor, wall, ceiling, or previous stacked disc with ZERO gap!
        double cx = hitLoc.x;
        double cy = hitLoc.y;
        double cz = hitLoc.z;
        switch (hitFace.getAxis()) {
            case X -> cx = Math.round(hitLoc.x * 16.0) / 16.0 + hitFace.getStepX() * DISC_HALF_THICK;
            case Y -> cy = Math.round(hitLoc.y * 16.0) / 16.0 + hitFace.getStepY() * DISC_HALF_THICK;
            case Z -> cz = Math.round(hitLoc.z * 16.0) / 16.0 + hitFace.getStepZ() * DISC_HALF_THICK;
        }
        Vec3 center = new Vec3(cx, cy, cz);
        BlockPos centerPos = BlockPos.containing(center);

        boolean chiselMode = BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits");
        Set<BlockPos> placedBlocks;
        if (chiselMode) {
            placedBlocks = ChiselCompat.placeKineticBarrierDisc(level, center, hitFace, radius);
        } else {
            placedBlocks = placeFallbackDisc(level, centerPos, hitFace);
        }

        if (placedBlocks.isEmpty()) return false;

        UUID ownerUuid = owner != null ? owner.getUUID() : null;
        KineticBarrierData.get(level).registerBarrier(
                ownerUuid, centerPos, placedBlocks, maxHits,
                chiselMode, center, hitFace, radius
        );

        // If a horizontal disc expanded right under a standing player/entity's feet, lift them smoothly onto its top surface
        if (hitFace == Direction.UP && chiselMode) {
            double topY = center.y + DISC_HALF_THICK;
            double botY = center.y - DISC_HALF_THICK;
            AABB liftArea = new AABB(
                    center.x - radius - 0.35, botY - 0.10, center.z - radius - 0.35,
                    center.x + radius + 0.35, topY + 0.15, center.z + radius + 0.35
            );
            for (LivingEntity le : level.getEntitiesOfClass(LivingEntity.class, liftArea)) {
                if (!le.isAlive() || le.isSpectator()) continue;
                double footY = le.getY();
                if (footY >= botY - 0.10 && footY < topY - 0.005) {
                    double dx = le.getX() - center.x;
                    double dz = le.getZ() - center.z;
                    if (dx * dx + dz * dz <= (radius + 0.35) * (radius + 0.35)) {
                        le.teleportTo(le.getX(), topY + 0.005, le.getZ());
                    }
                }
            }
        }

        BlockState stoneFx = Blocks.DEEPSLATE_TILES.defaultBlockState();
        level.playSound(null, centerPos, stoneFx.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 1.25F, 0.78F);
        level.playSound(null, centerPos, SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.65F, 1.35F);
        level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, stoneFx),
                center.x, center.y, center.z, 26, 0.55, 0.55, 0.55, 0.22
        );
        level.sendParticles(ParticleTypes.CLOUD, center.x, center.y, center.z, 10, 0.45, 0.45, 0.45, 0.04);
        return true;
    }

    private static Set<BlockPos> placeFallbackDisc(ServerLevel level, BlockPos center, Direction face) {
        Set<BlockPos> placed = new HashSet<>();
        Direction axisU = (face.getAxis() == Direction.Axis.Y) ? Direction.EAST : face.getClockWise();
        Direction axisV = (face.getAxis() == Direction.Axis.Y) ? Direction.SOUTH : Direction.UP;

        for (int u = -1; u <= 1; u++) {
            for (int v = -1; v <= 1; v++) {
                if (Math.abs(u) + Math.abs(v) > 2) continue;
                BlockPos bp = center.relative(axisU, u).relative(axisV, v).immutable();
                BlockState cur = level.getBlockState(bp);
                if (!cur.canBeReplaced()) continue;
                ResetData.recordOriginal(level, bp);
                level.setBlock(bp, Blocks.DEEPSLATE_TILES.defaultBlockState(), 3);
                placed.add(bp);
            }
        }
        return placed;
    }

    /** Raycasts from a player's eyes to resolve the exact 3D surface hit point on a barrier block. */
    @Nullable
    public static Vec3 resolvePlayerHitPoint(ServerLevel level, Player player, BlockPos expectedPos) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();
        BlockHitResult clip = level.clip(new ClipContext(
                eye, eye.add(look.scale(6.0)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player
        ));
        if (clip.getType() == HitResult.Type.BLOCK && clip.getBlockPos().equals(expectedPos)) {
            return clip.getLocation();
        }
        return null;
    }

    /** Vanilla left-click melee hits crack & shatter ONLY the aimed stone barrier disc cleanly! */
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        if (!KineticBarrierData.get(level).isBarrierBlock(pos)) return;

        event.setCanceled(true);
        Player player = event.getEntity();
        Vec3 hitLoc = resolvePlayerHitPoint(level, player, pos);
        applyMeleeHit(level, player, pos, hitLoc);

        // Resync block state if still present so Creative-mode clients never prematurely hide the clicked block!
        BlockState cur = level.getBlockState(pos);
        if (!cur.isAir()) {
            level.sendBlockUpdated(pos, cur, cur, 3);
        }
    }

    /**
     * Intercepts direct BlockEvent.BreakEvent (e.g., Creative instant-break or mining) on Kinetic Barriers
     * so breaking one stacked disc shatters ONLY that aimed disc instead of deleting a 1x1 block out of BOTH discs!
     * Returns true if the event was handled and should be canceled.
     */
    public static boolean handleDirectBlockBreak(ServerLevel level, @Nullable Player player, BlockPos pos) {
        KineticBarrierData data = KineticBarrierData.get(level);
        if (!data.isBarrierBlock(pos)) return false;

        Vec3 hitLoc = player != null ? resolvePlayerHitPoint(level, player, pos) : null;
        KineticBarrierData.BarrierGroup target = data.getAtHit(pos, hitLoc);
        if (target == null) return false;

        destroyBarrier(level, target.id, true);
        return true;
    }

    /** Backwards-compatible 3-arg overload. */
    public static boolean applyMeleeHit(ServerLevel level, Player player, BlockPos pos) {
        return applyMeleeHit(level, player, pos, resolvePlayerHitPoint(level, player, pos));
    }

    /** Shared melee hit handler used by both vanilla LeftClickBlock and TaCZ GunMeleeEvent. */
    public static boolean applyMeleeHit(ServerLevel level, Player player, BlockPos pos, @Nullable Vec3 hitLoc) {
        KineticBarrierData data = KineticBarrierData.get(level);
        KineticBarrierData.BarrierGroup group = data.getAtHit(pos, hitLoc);
        if (group == null) return false;

        long now = level.getServer().getTickCount();
        long last = LAST_MELEE_TICK.getOrDefault(player.getUUID(), -100L);
        if (now - last < 3) return true;
        LAST_MELEE_TICK.put(player.getUUID(), now);

        boolean isHammer = player.getMainHandItem().getItem() instanceof SledgeHammerItem;
        if (isHammer || (player.getAbilities().instabuild && player.isShiftKeyDown())) {
            group.hitsRemaining = 0;
        } else {
            group.hitsRemaining--;
        }
        data.setDirty();

        BlockState stoneFx = Blocks.DEEPSLATE_TILES.defaultBlockState();
        if (group.hitsRemaining <= 0) {
            destroyBarrier(level, group.id, true);
        } else {
            int done = group.maxHits - group.hitsRemaining;
            int crackStage = Mth.clamp((int) Math.round((done / (double) group.maxHits) * 8.0), 1, 8);
            for (BlockPos bp : group.blocks) {
                level.destroyBlockProgress(bp.hashCode(), bp, crackStage);
            }
            level.playSound(null, pos, stoneFx.getSoundType().getBreakSound(), SoundSource.BLOCKS, 1.0F, 0.85F + done * 0.15F);
            level.playSound(null, pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.45F, 1.25F);
            Vec3 fxPos = hitLoc != null ? hitLoc : Vec3.atCenterOf(pos);
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, stoneFx),
                    fxPos.x, fxPos.y, fxPos.z, 14, 0.25, 0.25, 0.25, 0.16
            );
            player.displayClientMessage(Component.translatable("msg.breachable.kinetic_cracked", done, group.maxHits), true);
        }
        return true;
    }

    public static void onExplosion(ServerLevel level, Vec3 center, float rawRadius) {
        if (!Wave8Config.KINETIC_EXPLOSIONS_BREAK.get()) return;
        KineticBarrierData data = KineticBarrierData.get(level);
        if (data.getCount() == 0) return;

        double rSq = (rawRadius + 2.0) * (rawRadius + 2.0);
        for (KineticBarrierData.BarrierGroup group : data.getAll()) {
            boolean hit = false;
            for (BlockPos bp : group.blocks) {
                if (Vec3.atCenterOf(bp).distanceToSqr(center) <= rSq) {
                    hit = true;
                    break;
                }
            }
            if (hit) {
                destroyBarrier(level, group.id, true);
            }
        }
    }

    public static void destroyBarrier(ServerLevel level, int groupId, boolean fx) {
        KineticBarrierData data = KineticBarrierData.get(level);
        KineticBarrierData.BarrierGroup group = data.removeGroup(groupId);
        if (group == null) return;

        boolean hasChisel = BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits");
        BlockState stoneFx = Blocks.DEEPSLATE_TILES.defaultBlockState();

        for (BlockPos bp : group.blocks) {
            level.destroyBlockProgress(bp.hashCode(), bp, -1);
            List<KineticBarrierData.BarrierGroup> survivors = data.getGroupsAt(bp);

            if (!survivors.isEmpty() && hasChisel && group.hasGeometry) {
                // Another stacked disc shares this BlockPos -> surgically remove ONLY this disc's bits!
                ChiselCompat.removeKineticBarrierDiscInBlock(level, bp, group, survivors);
            } else if (!level.getBlockState(bp).isAir()) {
                level.setBlock(bp, Blocks.AIR.defaultBlockState(), 3);
            }

            if (fx) {
                double fxY = group.hasGeometry ? group.centerY : (bp.getY() + 0.5);
                level.sendParticles(
                        new BlockParticleOption(ParticleTypes.BLOCK, stoneFx),
                        bp.getX() + 0.5, fxY, bp.getZ() + 0.5, 10, 0.32, 0.16, 0.32, 0.18
                );
            }
        }
        if (fx) {
            level.playSound(null, group.centerPos, stoneFx.getSoundType().getBreakSound(), SoundSource.BLOCKS, 1.2F, 0.72F);
            level.playSound(null, group.centerPos, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.75F, 0.65F);
        }
    }

    public static int clearAll(ServerLevel level) {
        KineticBarrierData data = KineticBarrierData.get(level);
        int count = data.getCount();
        for (KineticBarrierData.BarrierGroup group : data.getAll()) {
            for (BlockPos bp : group.blocks) {
                level.destroyBlockProgress(bp.hashCode(), bp, -1);
                if (!level.getBlockState(bp).isAir()) {
                    level.setBlock(bp, Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
        data.clearAll();
        LAST_MELEE_TICK.clear();
        return count;
    }
}
