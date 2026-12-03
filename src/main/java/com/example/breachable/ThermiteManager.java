package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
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
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * R6-style Exothermic Breach Charge (Thermite Mat) manager:
 * - 2.5s unroll/attach channel onto walls or hatches -> sticks as a visible 3D mat in ThermiteData.
 * - Detonated remotely via BreachDetonatorItem (or right-clicking air with Thermite Charge).
 * - Mute Jammer blocks the remote detonation signal (and cancels active burns) while leaving the mat intact.
 * - Bandit electricity destroys hanging AND actively burning Thermite mats immediately (Bandit-tricking).
 * - Exposes shared computeTargetBlocks(...) so client PlacementPreviewRenderer matches server 1:1.
 */
public final class ThermiteManager {
    public static final int DETONATE_NONE = 0;
    public static final int DETONATE_ARMED = 1;
    public static final int DETONATE_JAMMED = 2;

    private static final List<ActiveThermite> ACTIVE_CHARGES = new ArrayList<>();
    private static final Map<UUID, PendingPlacement> PENDING_PLACEMENTS = new HashMap<>();

    private record PendingPlacement(
            ResourceKey<Level> dimension,
            BlockPos anchorPos,
            BlockPos matPos,
            Direction attachedFace,
            Direction uDir,
            Direction vDir
    ) {}

    private static final class ActiveThermite {
        final ResourceKey<Level> dimension;
        final int chargeId;
        @Nullable final UUID ownerUuid;
        final BlockPos anchor;
        final BlockPos matPos;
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
                int chargeId,
                @Nullable UUID ownerUuid,
                BlockPos anchor,
                BlockPos matPos,
                Direction clickedFace,
                Direction uDir,
                Direction vDir,
                int width,
                int height,
                int depth,
                int totalBurnTicks
        ) {
            this.dimension = dimension;
            this.chargeId = chargeId;
            this.ownerUuid = ownerUuid;
            this.anchor = anchor.immutable();
            this.matPos = matPos.immutable();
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

    // =========================================================================
    // SHARED 1:1 GEOMETRY (used identically by Server Detonation & Client Outline)
    // =========================================================================

    public static List<BlockPos> computeTargetBlocks(
            BlockPos anchor,
            Direction clickedFace,
            Direction playerHorizontalFacing
    ) {
        int width = BreachConfig.THERMITE_WIDTH.get();
        int height = BreachConfig.THERMITE_HEIGHT.get();
        int depth = BreachConfig.THERMITE_DEPTH.get();

        Direction uDir;
        Direction vDir;
        if (clickedFace.getAxis().isHorizontal()) {
            uDir = clickedFace.getClockWise();
            vDir = Direction.UP;
        } else {
            uDir = playerHorizontalFacing.getClockWise();
            vDir = playerHorizontalFacing;
            height = width;
        }

        int uMin = -(width - 1) / 2;
        int uMax = uMin + width - 1;
        int vMin = -(height - 1) / 2;
        int vMax = vMin + height - 1;
        Direction inward = clickedFace.getOpposite();

        List<BlockPos> result = new ArrayList<>(width * height * depth);
        for (int d = 0; d < depth; d++) {
            for (int u = uMin; u <= uMax; u++) {
                for (int v = vMin; v <= vMax; v++) {
                    result.add(offsetPos(anchor, uDir, u, vDir, v, inward, d));
                }
            }
        }
        return result;
    }

    /** Client-side pre-check so the 2.5s unroll animation only starts on valid breachable surfaces. */
    public static boolean canClientStartPlacement(Level level, BlockPos clickedPos, Direction clickedFace) {
        BlockState state = level.getBlockState(clickedPos);
        if (!canThermiteAffectClient(level, clickedPos, state)) return false;
        BlockPos matPos = clickedPos.relative(clickedFace);
        return level.getBlockState(matPos).canBeReplaced();
    }

    public static boolean canThermiteAffectClient(Level level, BlockPos pos, BlockState state) {
        if (state.isAir() || state.getDestroySpeed(level, pos) < 0f) return false;
        if (ReinforcementManager.isClientPlacedGadgetBlock(level, pos, state)) return false;
        float pen = BreachConfig.THERMITE_PENETRATION.get().floatValue();

        if (ReinforcementManager.isClientArmoredBlock(level, pos, state)) {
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

    // =========================================================================
    // 2.5s HOLD-TO-UNROLL PLACEMENT FLOW
    // =========================================================================

    public static boolean beginPlacement(
            ServerLevel level,
            Player player,
            BlockPos clickedPos,
            Direction clickedFace
    ) {
        BlockState state = level.getBlockState(clickedPos);
        if (!canThermiteAffect(level, clickedPos, state)) {
            return false;
        }

        BlockPos matPos = clickedPos.relative(clickedFace);
        if (!isMatSpaceFree(level, matPos)) {
            return false;
        }

        Direction uDir;
        Direction vDir;
        if (clickedFace.getAxis().isHorizontal()) {
            uDir = clickedFace.getClockWise();
            vDir = Direction.UP;
        } else {
            uDir = player.getDirection().getClockWise();
            vDir = player.getDirection();
        }

        PENDING_PLACEMENTS.put(player.getUUID(), new PendingPlacement(
                level.dimension(),
                clickedPos.immutable(),
                matPos.immutable(),
                clickedFace,
                uDir,
                vDir
        ));

        level.playSound(null, clickedPos, SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.PLAYERS, 0.7f, 0.9f);
        return true;
    }

    public static void onPlaceUseTick(ServerLevel level, ServerPlayer player, int elapsed, int total) {
        PendingPlacement pending = PENDING_PLACEMENTS.get(player.getUUID());
        if (pending == null || !pending.dimension().equals(level.dimension())) {
            player.stopUsingItem();
            return;
        }

        boolean valid = player.position().distanceTo(Vec3.atCenterOf(pending.anchorPos())) <= 5.75
                && canThermiteAffect(level, pending.anchorPos(), level.getBlockState(pending.anchorPos()))
                && isMatSpaceFree(level, pending.matPos());
        if (!valid) {
            PENDING_PLACEMENTS.remove(player.getUUID());
            player.stopUsingItem();
            player.displayClientMessage(Component.translatable("msg.breachable.thermite_cancelled"), true);
            return;
        }

        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 6, 3, false, false, false));
        player.displayClientMessage(buildProgressBar(Component.translatable("bar.breachable.placing_thermite"), elapsed, total), true);

        // Authentic R6 tactile audio cues across the 2.5s (50 tick) unroll sequence
        if (elapsed == 12) {
            level.playSound(null, pending.matPos(), SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, 0.85f, 0.8f);
        } else if (elapsed == 24) {
            level.playSound(null, pending.matPos(), SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.75f, 0.85f);
        } else if (elapsed == 36) {
            level.playSound(null, pending.matPos(), SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 0.8f, 1.1f);
        } else if (elapsed == 46) {
            level.playSound(null, pending.matPos(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.9f, 1.55f);
        }
    }

    public static boolean completePlacement(ServerLevel level, ServerPlayer player, ItemStack stack) {
        PendingPlacement pending = PENDING_PLACEMENTS.remove(player.getUUID());
        if (pending == null || !pending.dimension().equals(level.dimension())) {
            return false;
        }

        BlockPos anchorPos = pending.anchorPos();
        BlockPos matPos = pending.matPos();
        Direction face = pending.attachedFace();

        if (!canThermiteAffect(level, anchorPos, level.getBlockState(anchorPos)) || !isMatSpaceFree(level, matPos)) {
            player.displayClientMessage(Component.translatable("msg.breachable.thermite_invalid"), true);
            return false;
        }

        // Bandit-tricking: electrified wall fries the mat immediately on contact!
        if (BreachConfig.BANDIT_DESTROY_THERMITE.get() && BanditManager.isBlockElectrified(level, anchorPos)) {
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            Vec3 front = Vec3.atCenterOf(matPos);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, front.x, front.y, front.z, 26, 0.35, 0.35, 0.35, 0.28);
            level.playSound(null, matPos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0f, 1.35f);
            level.playSound(null, matPos, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.9f, 0.8f);
            player.displayClientMessage(Component.translatable("msg.breachable.thermite_zapped"), true);
            return true;
        }

        // Place sleek physical 3D Exothermic mat on the wall/hatch (Mute Jammer does NOT prevent sticking — only blocks remote trigger!)
        if (BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            ChiselCompat.placeThermiteChargeModel(level, matPos, face);
        } else {
            level.setBlock(matPos, Blocks.DEEPSLATE_TILES.defaultBlockState(), 3);
        }

        ThermiteData.get(level).registerCharge(player.getUUID(), anchorPos, matPos, face, pending.uDir(), pending.vDir());

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        level.playSound(null, matPos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 1.0f, 0.78f);
        level.playSound(null, matPos, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.9f, 1.45f);
        player.displayClientMessage(Component.translatable("msg.breachable.thermite_placed"), true);
        return true;
    }

    /**
     * Direct place-and-ignite helper (used by SquadMinionEntity AI bots to breach reinforced walls autonomously).
     * Places the physical 3D Thermite mat and starts its burn timer immediately, respecting Bandit & Mute counterplay.
     */
    /** Autonomous entity Thermite deployment (used by Match Bots without requiring a human leader). */
    public static boolean tryPlaceThermiteAsEntity(
            ServerLevel level,
            LivingEntity placer,
            BlockPos clickedPos,
            Direction clickedFace,
            ItemStack stack
    ) {
        if (placer instanceof Player p) {
            return tryPlaceThermite(level, p, clickedPos, clickedFace, stack);
        }
        BlockState state = level.getBlockState(clickedPos);
        if (!canThermiteAffect(level, clickedPos, state)) return false;
        BlockPos matPos = clickedPos.relative(clickedFace);
        if (!isMatSpaceFree(level, matPos)) return false;

        if (BreachConfig.MUTE_BLOCK_THERMITE.get()
                && (MuteManager.isBlockJammed(level, clickedPos) || MuteManager.isBlockJammed(level, matPos))) {
            level.playSound(null, clickedPos, SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.BLOCKS, 0.8f, 0.6f);
            return false;
        }

        if (BreachConfig.BANDIT_DESTROY_THERMITE.get() && BanditManager.isBlockElectrified(level, clickedPos)) {
            Vec3 front = Vec3.atCenterOf(matPos);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, front.x, front.y, front.z, 26, 0.35, 0.35, 0.35, 0.28);
            level.playSound(null, matPos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0f, 1.35f);
            level.playSound(null, matPos, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.9f, 0.8f);
            return true;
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
            uDir = placer.getDirection().getClockWise();
            vDir = placer.getDirection();
            height = width;
        }

        if (BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            ChiselCompat.placeThermiteChargeModel(level, matPos, clickedFace);
        } else {
            level.setBlock(matPos, Blocks.DEEPSLATE_TILES.defaultBlockState(), 3);
        }

        ThermiteData.PlacedThermite placed = ThermiteData.get(level).registerCharge(
                placer.getUUID(), clickedPos, matPos, clickedFace, uDir, vDir
        );
        ACTIVE_CHARGES.add(new ActiveThermite(
                level.dimension(), placed.id(), placed.ownerUuid(), placed.anchorPos(), placed.matPos(),
                placed.attachedFace(), placed.uDir(), placed.vDir(), width, height, depth, burnTicks
        ));
        level.playSound(null, matPos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 1.0f, 0.78f);
        level.playSound(null, matPos, SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 0.95f, 1.25f);
        return true;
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

        BlockPos matPos = clickedPos.relative(clickedFace);
        if (!isMatSpaceFree(level, matPos)) {
            return false;
        }

        if (BreachConfig.MUTE_BLOCK_THERMITE.get()
                && (MuteManager.isBlockJammed(level, clickedPos) || MuteManager.isBlockJammed(level, matPos))) {
            level.playSound(null, clickedPos, SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.BLOCKS, 0.8f, 0.6f);
            return false;
        }

        if (BreachConfig.BANDIT_DESTROY_THERMITE.get() && BanditManager.isBlockElectrified(level, clickedPos)) {
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            Vec3 front = Vec3.atCenterOf(matPos);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, front.x, front.y, front.z, 26, 0.35, 0.35, 0.35, 0.28);
            level.playSound(null, matPos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0f, 1.35f);
            level.playSound(null, matPos, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.9f, 0.8f);
            return true;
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

        if (BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            ChiselCompat.placeThermiteChargeModel(level, matPos, clickedFace);
        } else {
            level.setBlock(matPos, Blocks.DEEPSLATE_TILES.defaultBlockState(), 3);
        }

        ThermiteData.PlacedThermite placed = ThermiteData.get(level).registerCharge(
                player.getUUID(), clickedPos, matPos, clickedFace, uDir, vDir
        );

        ACTIVE_CHARGES.add(new ActiveThermite(
                level.dimension(),
                placed.id(),
                placed.ownerUuid(),
                placed.anchorPos(),
                placed.matPos(),
                placed.attachedFace(),
                placed.uDir(),
                placed.vDir(),
                width,
                height,
                depth,
                burnTicks
        ));

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        level.playSound(null, matPos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 1.0f, 0.78f);
        level.playSound(null, matPos, SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 0.95f, 1.25f);
        return true;
    }

    public static void cancelPlacement(Player player) {
        PENDING_PLACEMENTS.remove(player.getUUID());
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING_PLACEMENTS.remove(event.getEntity().getUUID());
    }

    // =========================================================================
    // REMOTE DETONATION (via BreachDetonatorItem or ThermiteItem air right-click)
    // =========================================================================

    public static int tryDetonateOwnedDetailed(ServerLevel level, Player player) {
        List<ThermiteData.PlacedThermite> owned = ThermiteData.get(level).getByOwner(player.getUUID());
        if (owned.isEmpty()) {
            return DETONATE_NONE;
        }

        int width = BreachConfig.THERMITE_WIDTH.get();
        int height = BreachConfig.THERMITE_HEIGHT.get();
        int depth = BreachConfig.THERMITE_DEPTH.get();
        int burnTicks = BreachConfig.THERMITE_BURN_TICKS.get();

        int armedNow = 0;
        boolean anyJammed = false;

        for (ThermiteData.PlacedThermite placed : owned) {
            if (isAlreadyBurning(level, placed.id())) continue;

            if (BreachConfig.MUTE_BLOCK_THERMITE.get()
                    && (MuteManager.isBlockJammed(level, placed.anchorPos()) || MuteManager.isBlockJammed(level, placed.matPos()))) {
                anyJammed = true;
                continue;
            }

            int h = placed.attachedFace().getAxis().isHorizontal() ? height : width;
            ACTIVE_CHARGES.add(new ActiveThermite(
                    level.dimension(),
                    placed.id(),
                    placed.ownerUuid(),
                    placed.anchorPos(),
                    placed.matPos(),
                    placed.attachedFace(),
                    placed.uDir(),
                    placed.vDir(),
                    width,
                    h,
                    depth,
                    burnTicks
            ));

            level.playSound(null, placed.matPos(), SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 1.0f, 1.25f);
            armedNow++;
        }

        if (armedNow > 0) {
            level.playSound(null, player.blockPosition(), SoundEvents.LEVER_CLICK, SoundSource.PLAYERS, 0.75f, 1.55f);
            return DETONATE_ARMED;
        }
        if (anyJammed) {
            level.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.8f, 0.6f);
            return DETONATE_JAMMED;
        }
        return DETONATE_NONE;
    }

    // =========================================================================
    // COUNTERPLAY: BANDIT, MUTE, PICKUP, MELEE, GUNFIRE & EXPLOSIONS
    // =========================================================================

    public static void clearActiveCharges(ServerLevel level) {
        ACTIVE_CHARGES.removeIf(charge -> charge.dimension.equals(level.dimension()));
        PENDING_PLACEMENTS.entrySet().removeIf(e -> e.getValue().dimension().equals(level.dimension()));
    }

    /** Bandit electricity destroys BOTH hanging unarmed mats and actively burning mats (true R6 Bandit-tricking). */
    public static void zapThermiteOnBlocks(ServerLevel level, Set<BlockPos> electrifiedBlocks) {
        if (electrifiedBlocks.isEmpty()) return;

        // 1. Zap any hanging mats in ThermiteData whose anchor block is electrified
        for (ThermiteData.PlacedThermite placed : ThermiteData.get(level).getAllCharges()) {
            if (electrifiedBlocks.contains(placed.anchorPos())) {
                Vec3 front = Vec3.atCenterOf(placed.matPos());
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, front.x, front.y, front.z, 26, 0.35, 0.35, 0.35, 0.3);
                level.sendParticles(ParticleTypes.LARGE_SMOKE, front.x, front.y, front.z, 8, 0.2, 0.2, 0.2, 0.05);
                level.playSound(null, placed.matPos(), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0f, 1.35f);
                destroyPlacedCharge(level, placed.id(), false);
            }
        }

        // 2. Zap any actively burning mats whose breach footprint touches electrified blocks
        if (ACTIVE_CHARGES.isEmpty()) return;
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
                destroyPlacedCharge(level, charge.chargeId, false);
            }
        }
    }

    /**
     * Mute Jammer cancels ACTIVELY BURNING Thermite charges in radius (leaves unarmed hanging mats intact so they
     * stay jammed silently until the Jammer is destroyed or EMP'd).
     */
    public static void jamThermiteInRadius(ServerLevel level, BlockPos jammerPos, double radius) {
        if (ACTIVE_CHARGES.isEmpty()) return;
        double radiusSq = radius * radius;
        Vec3 center = Vec3.atCenterOf(jammerPos);

        Iterator<ActiveThermite> it = ACTIVE_CHARGES.iterator();
        while (it.hasNext()) {
            ActiveThermite charge = it.next();
            if (!charge.dimension.equals(level.dimension())) continue;
            if (Vec3.atCenterOf(charge.anchor).distanceToSqr(center) <= radiusSq
                    || Vec3.atCenterOf(charge.matPos).distanceToSqr(center) <= radiusSq) {
                cancelWithSparks(level, charge);
                it.remove();
            }
        }
    }

    /** Shift + Right-Click picks up an unarmed hanging Thermite mat and returns the item. */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        if (!player.isShiftKeyDown()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        ThermiteData.PlacedThermite placed = ThermiteData.get(level).getAt(pos);
        if (placed == null) return;
        if (isAlreadyBurning(level, placed.id())) return;

        destroyPlacedCharge(level, placed.id(), true);

        if (!player.getAbilities().instabuild) {
            ItemStack returned = new ItemStack(Breachable.THERMITE_ITEM.get());
            if (!player.getInventory().add(returned)) {
                player.drop(returned, false);
            }
        }

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    /** Left-click melee destroys a hanging (or burning) Thermite mat harmlessly. */
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        ThermiteData.PlacedThermite placed = ThermiteData.get(level).getAt(pos);
        if (placed == null) return;

        event.setCanceled(true);
        destroyPlacedCharge(level, placed.id(), false);
    }

    /** Handles destruction from TaCZ / Superb Warfare gunfire via BreachHandler. */
    public static boolean tryDestroyChargeAt(ServerLevel level, BlockPos pos) {
        ThermiteData.PlacedThermite placed = ThermiteData.get(level).getAt(pos);
        if (placed == null) return false;
        destroyPlacedCharge(level, placed.id(), false);
        return true;
    }

    public static void onExplosion(ServerLevel level, Vec3 center, float rawRadius) {
        double maxDist = Math.max(2.0, rawRadius * 0.85);
        for (ThermiteData.PlacedThermite placed : ThermiteData.get(level).getAllCharges()) {
            if (Vec3.atCenterOf(placed.matPos()).distanceTo(center) <= maxDist) {
                destroyPlacedCharge(level, placed.id(), false);
            }
        }
    }

    public static void destroyPlacedCharge(ServerLevel level, int chargeId, boolean pickup) {
        ACTIVE_CHARGES.removeIf(a -> a.dimension.equals(level.dimension()) && a.chargeId == chargeId);
        ThermiteData.PlacedThermite removed = ThermiteData.get(level).removeCharge(chargeId);
        if (removed == null) return;

        BlockPos pos = removed.matPos();
        if (!level.getBlockState(pos).isAir()) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }

        if (!pickup) {
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 16, 0.22, 0.22, 0.22, 0.22);
            level.playSound(null, pos, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.9f, 0.85f);
        } else {
            level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.8f, 1.2f);
        }
    }

    private static void cancelWithSparks(ServerLevel level, ActiveThermite charge) {
        Vec3 front = Vec3.atCenterOf(charge.anchor)
                .add(Vec3.atLowerCornerOf(charge.clickedFace.getNormal()).scale(0.6));
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, front.x, front.y, front.z, 26, 0.35, 0.35, 0.35, 0.3);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, front.x, front.y, front.z, 10, 0.25, 0.25, 0.25, 0.05);
        level.playSound(null, charge.anchor, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0f, 1.35f);
    }

    // =========================================================================
    // SERVER TICK: IDLE STANDBY SMOKE + BURNING PERIMETER SPARKS + DETONATION
    // =========================================================================

    public static void onServerTick(ServerTickEvent.Post event) {
        long gameTime = event.getServer().getTickCount();

        // Subtle standby smoke wisps & anchor integrity check for hanging mats (every 12 ticks)
        if (gameTime % 12 == 0) {
            for (ServerLevel level : event.getServer().getAllLevels()) {
                ThermiteData data = ThermiteData.get(level);
                if (data.getCount() == 0) continue;
                for (ThermiteData.PlacedThermite placed : data.getAllCharges()) {
                    if (!level.isLoaded(placed.matPos())) continue;
                    if (level.getBlockState(placed.anchorPos()).isAir()) {
                        destroyPlacedCharge(level, placed.id(), false);
                        continue;
                    }
                    if (!isAlreadyBurning(level, placed.id())) {
                        Vec3 p = Vec3.atCenterOf(placed.anchorPos())
                                .add(Vec3.atLowerCornerOf(placed.attachedFace().getNormal()).scale(0.60));
                        level.sendParticles(ParticleTypes.SMOKE, p.x, p.y, p.z, 1, 0.06, 0.04, 0.06, 0.01);
                    }
                }
            }
        }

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
                destroyPlacedCharge(level, charge.chargeId, false);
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
        // Remove the physical hanging mat block & SavedData entry before blasting
        ThermiteData.get(level).removeCharge(charge.chargeId);
        if (!level.getBlockState(charge.matPos).isAir()) {
            level.setBlock(charge.matPos, Blocks.AIR.defaultBlockState(), 3);
        }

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
                    if (wasMira) {
                        miraData.removeBlock(pos);
                        MiraManager.syncAllToLevel(level);
                    }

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
        onExplosion(level, blastCenter, 2.5f);
        RazorWireManager.onExplosion(level, blastCenter, 3.2f);
        ShieldManager.onExplosion(level, blastCenter, 3.2f, thermitePen);
        DenariManager.onExplosion(level, blastCenter, 3.4f);
        SiphonManager.onExplosion(level, blastCenter, 3.4f);
        AceSelmaManager.onExplosion(level, blastCenter, 3.4f);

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

    private static boolean isMatSpaceFree(ServerLevel level, BlockPos matPos) {
        if (!level.getBlockState(matPos).canBeReplaced()) return false;
        return !ThermiteData.get(level).isChargeBlock(matPos)
                && !BreachChargeData.get(level).isChargeBlock(matPos)
                && !BarricadeData.get(level).isBarricade(matPos)
                && !BanditData.get(level).isBattery(matPos)
                && !MuteData.get(level).isJammer(matPos)
                && !ShieldData.get(level).isShieldBlock(matPos);
    }

    private static boolean isAlreadyBurning(ServerLevel level, int chargeId) {
        for (ActiveThermite a : ACTIVE_CHARGES) {
            if (a.dimension.equals(level.dimension()) && a.chargeId == chargeId) return true;
        }
        return false;
    }

    private static boolean canThermiteAffect(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.isAir()) return false;
        if (state.getDestroySpeed(level, pos) < 0f) return false;
        if (ThermiteData.get(level).isChargeBlock(pos)
                || BreachChargeData.get(level).isChargeBlock(pos)
                || BanditData.get(level).isBattery(pos)
                || MuteData.get(level).isJammer(pos)) {
            return false;
        }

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

    private static Component buildProgressBar(Component label, int elapsed, int total) {
        int bars = 16;
        int filled = Math.max(0, Math.min(bars, Math.round((elapsed / (float) Math.max(1, total)) * bars)));
        StringBuilder sb = new StringBuilder(" §7[§6");
        for (int i = 0; i < bars; i++) {
            if (i == filled) sb.append("§8");
            sb.append("|");
        }
        int pct = Math.min(100, Math.round((elapsed / (float) Math.max(1, total)) * 100.0F));
        sb.append("§7] §f").append(pct).append("%");
        return label.copy().append(Component.literal(sb.toString()));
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
