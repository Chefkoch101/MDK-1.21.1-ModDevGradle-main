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
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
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
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

public final class BreachChargeManager {
    public static final int DETONATE_NONE = 0;
    public static final int DETONATE_ARMED = 1;
    public static final int DETONATE_JAMMED = 2;

    private static final List<ArmedCharge> ARMED_CHARGES = new ArrayList<>();
    private static final Map<UUID, PendingPlacement> PENDING_PLACEMENTS = new HashMap<>();

    private record PendingPlacement(
            ResourceKey<Level> dimension,
            BlockPos anchorPos,
            BlockPos matPos,
            Direction attachedFace
    ) {}

    private static final class ArmedCharge {
        final ResourceKey<Level> dimension;
        final int chargeId;
        int ticksRemaining;

        ArmedCharge(ResourceKey<Level> dimension, int chargeId, int ticksRemaining) {
            this.dimension = dimension;
            this.chargeId = chargeId;
            this.ticksRemaining = ticksRemaining;
        }
    }

    private BreachChargeManager() {}

    public static void clearArmedCharges(ServerLevel level) {
        ARMED_CHARGES.removeIf(a -> a.dimension.equals(level.dimension()));
        PENDING_PLACEMENTS.entrySet().removeIf(e -> e.getValue().dimension().equals(level.dimension()));
    }

    public static boolean canClientStartPlacement(Level level, BlockPos clickedPos, Direction clickedFace) {
        BlockState state = level.getBlockState(clickedPos);
        if (!canBreachChargeAffectClient(level, clickedPos, state)) return false;
        BlockPos matPos = clickedPos.relative(clickedFace);
        return level.getBlockState(matPos).canBeReplaced();
    }

    public static boolean beginPlacement(
            ServerLevel level,
            ServerPlayer player,
            BlockPos clickedPos,
            Direction clickedFace
    ) {
        BlockState state = level.getBlockState(clickedPos);
        if (!canBreachChargeAffect(level, clickedPos, state)) {
            if (ReinforcementManager.isValidReinforcedBlock(level, clickedPos) || MiraData.get(level).isMiraBlock(clickedPos)) {
                player.displayClientMessage(Component.translatable("msg.breachable.breach_too_hard"), true);
                level.playSound(null, clickedPos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.5f, 1.5f);
            }
            return false;
        }

        BlockPos matPos = clickedPos.relative(clickedFace);
        if (!isMatSpaceFree(level, matPos)) {
            return false;
        }

        PENDING_PLACEMENTS.put(player.getUUID(), new PendingPlacement(
                level.dimension(),
                clickedPos.immutable(),
                matPos.immutable(),
                clickedFace
        ));
        level.playSound(null, clickedPos, SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, 0.7f, 0.9f);
        return true;
    }

    public static void onPlaceUseTick(ServerLevel level, ServerPlayer player, int elapsed, int total) {
        PendingPlacement pending = PENDING_PLACEMENTS.get(player.getUUID());
        if (pending == null || !pending.dimension().equals(level.dimension())) {
            player.stopUsingItem();
            return;
        }

        boolean valid = player.position().distanceTo(Vec3.atCenterOf(pending.anchorPos())) <= 5.75
                && canBreachChargeAffect(level, pending.anchorPos(), level.getBlockState(pending.anchorPos()))
                && isMatSpaceFree(level, pending.matPos());
        if (!valid) {
            PENDING_PLACEMENTS.remove(player.getUUID());
            player.stopUsingItem();
            player.displayClientMessage(Component.translatable("msg.breachable.breach_cancelled"), true);
            return;
        }

        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 6, 3, false, false, false));
        player.displayClientMessage(buildProgressBar(Component.translatable("bar.breachable.placing_breach"), elapsed, total), true);

        if (elapsed == 10) {
            level.playSound(null, pending.matPos(), SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.75f, 0.95f);
        } else if (elapsed == 24) {
            level.playSound(null, pending.matPos(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.85f, 1.55f);
        }
    }

    public static boolean completePlacement(ServerLevel level, ServerPlayer player, ItemStack stack) {
        PendingPlacement pending = PENDING_PLACEMENTS.remove(player.getUUID());
        if (pending == null || !pending.dimension().equals(level.dimension())) return false;
        return tryPlaceCharge(level, player, pending.anchorPos(), pending.attachedFace(), stack);
    }

    public static void cancelPlacement(Player player) {
        PENDING_PLACEMENTS.remove(player.getUUID());
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING_PLACEMENTS.remove(event.getEntity().getUUID());
    }

    private static boolean isMatSpaceFree(ServerLevel level, BlockPos matPos) {
        if (!level.getBlockState(matPos).canBeReplaced()) return false;
        return !BreachChargeData.get(level).isChargeBlock(matPos)
                && !ThermiteData.get(level).isChargeBlock(matPos)
                && !BarricadeData.get(level).isBarricade(matPos)
                && !BanditData.get(level).isBattery(matPos)
                && !MuteData.get(level).isJammer(matPos)
                && !ShieldData.get(level).isShieldBlock(matPos);
    }

    private static Component buildProgressBar(Component label, int elapsed, int total) {
        int bars = 14;
        int filled = Math.max(0, Math.min(bars, Math.round((elapsed / (float) Math.max(1, total)) * bars)));
        StringBuilder sb = new StringBuilder(" §7[§e");
        for (int i = 0; i < bars; i++) {
            if (i == filled) sb.append("§8");
            sb.append("|");
        }
        int pct = Math.min(100, Math.round((elapsed / (float) Math.max(1, total)) * 100.0F));
        sb.append("§7] §f").append(pct).append("%");
        return label.copy().append(Component.literal(sb.toString()));
    }

    public static boolean tryPlaceCharge(
            ServerLevel level,
            Player player,
            BlockPos clickedPos,
            Direction clickedFace,
            ItemStack stack
    ) {
        BlockState state = level.getBlockState(clickedPos);
        if (!canBreachChargeAffect(level, clickedPos, state)) {
            if (ReinforcementManager.isValidReinforcedBlock(level, clickedPos) || MiraData.get(level).isMiraBlock(clickedPos)) {
                player.displayClientMessage(Component.translatable("msg.breachable.breach_too_hard"), true);
                level.playSound(null, clickedPos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.5f, 1.5f);
            }
            return false;
        }

        BlockPos matPos = clickedPos.relative(clickedFace);
        if (!level.getBlockState(matPos).canBeReplaced()) return false;
        if (BreachChargeData.get(level).isChargeBlock(matPos)
                || ThermiteData.get(level).isChargeBlock(matPos)
                || BarricadeData.get(level).isBarricade(matPos)
                || BanditData.get(level).isBattery(matPos)
                || MuteData.get(level).isJammer(matPos)
                || ShieldData.get(level).isShieldBlock(matPos)) {
            return false;
        }

        // Electrified surfaces (e.g. Bandit-wired armored panels) fry the charge immediately
        if (BreachConfig.BANDIT_DESTROY_THERMITE.get() && BanditManager.isBlockElectrified(level, clickedPos)) {
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            Vec3 front = Vec3.atCenterOf(matPos);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, front.x, front.y, front.z, 24, 0.3, 0.3, 0.3, 0.25);
            level.playSound(null, matPos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0f, 1.35f);
            level.playSound(null, matPos, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.9f, 0.8f);
            player.displayClientMessage(Component.translatable("msg.breachable.breach_zapped"), true);
            return true;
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

        if (BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            ChiselCompat.placeBreachChargeModel(level, matPos, clickedFace);
        } else {
            level.setBlock(matPos, Blocks.BLACK_CONCRETE.defaultBlockState(), 3);
        }

        BreachChargeData.get(level).registerCharge(player.getUUID(), clickedPos, matPos, clickedFace, uDir, vDir);

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        level.playSound(null, matPos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.9f, 0.9f);
        level.playSound(null, matPos, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.8f, 1.2f);
        player.displayClientMessage(Component.translatable("msg.breachable.breach_placed"), true);
        return true;
    }

    /** Shared 1:1 breach footprint calculation used by both Server detonation and Client PlacementPreviewRenderer. */
    public static List<BlockPos> computeTargetBlocks(
            BlockPos anchor,
            Direction attachedFace,
            Direction playerHorizontalFacing,
            Predicate<BlockPos> canAffectBlock
    ) {
        int width = BreachConfig.BREACH_CHARGE_WIDTH.get();
        int height = BreachConfig.BREACH_CHARGE_HEIGHT.get();
        int depth = BreachConfig.BREACH_CHARGE_DEPTH.get();

        Direction inward = attachedFace.getOpposite();
        Direction uDir;
        Direction vDir;
        if (attachedFace.getAxis().isHorizontal()) {
            uDir = attachedFace.getClockWise();
            vDir = Direction.UP;
        } else {
            uDir = playerHorizontalFacing.getClockWise();
            vDir = playerHorizontalFacing;
        }

        int uMin = -(width - 1) / 2;
        int uMax = uMin + width - 1;
        int vMin;
        int vMax;
        if (attachedFace.getAxis().isHorizontal()) {
            if (height >= 2 && canAffectBlock.test(anchor.below())) {
                vMin = -1;
                vMax = height - 2;
            } else {
                vMin = 0;
                vMax = height - 1;
            }
        } else {
            vMin = uMin;
            vMax = uMax;
        }

        List<BlockPos> result = new ArrayList<>();
        for (int d = 0; d < depth; d++) {
            for (int u = uMin; u <= uMax; u++) {
                for (int v = vMin; v <= vMax; v++) {
                    result.add(anchor.relative(uDir, u).relative(vDir, v).relative(inward, d));
                }
            }
        }
        return result;
    }

    public static boolean canBreachChargeAffectClient(Level level, BlockPos pos, BlockState state) {
        if (state.isAir() || state.getDestroySpeed(level, pos) < 0f) return false;
        if (ReinforcementManager.isClientArmoredBlock(level, pos, state)) return false;
        if (ReinforcementManager.isClientPlacedGadgetBlock(level, pos, state)) return false;

        double maxHardness = BreachConfig.BREACH_CHARGE_MAX_HARDNESS.get();
        BreachConfig.BlockSpec spec = BreachConfig.getBlockSpec(state);
        if (spec != null) {
            return spec.hardness() <= maxHardness;
        }
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("chiselsandbits");
    }

    public static int tryDetonateOwnedDetailed(ServerLevel level, Player player) {
        List<BreachChargeData.PlacedCharge> owned = BreachChargeData.get(level).getByOwner(player.getUUID());
        if (owned.isEmpty()) {
            return DETONATE_NONE;
        }

        int armedNow = 0;
        boolean anyJammed = false;
        int delay = BreachConfig.BREACH_CHARGE_DETONATION_DELAY_TICKS.get();

        for (BreachChargeData.PlacedCharge charge : owned) {
            if (isAlreadyArmed(level, charge.id())) continue;

            if (BreachConfig.MUTE_BLOCK_THERMITE.get()
                    && (MuteManager.isBlockJammed(level, charge.anchorPos()) || MuteManager.isBlockJammed(level, charge.matPos()))) {
                anyJammed = true;
                continue;
            }

            ARMED_CHARGES.add(new ArmedCharge(level.dimension(), charge.id(), delay));
            level.playSound(null, charge.matPos(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 1.0f, 1.8f);
            armedNow++;
        }

        if (armedNow > 0) {
            level.playSound(null, player.blockPosition(), SoundEvents.LEVER_CLICK, SoundSource.PLAYERS, 0.7f, 1.6f);
            return DETONATE_ARMED;
        }
        return anyJammed ? DETONATE_JAMMED : DETONATE_NONE;
    }

    public static boolean tryDetonateOwned(ServerLevel level, Player player) {
        int res = tryDetonateOwnedDetailed(level, player);
        if (res == DETONATE_ARMED) return true;
        if (res == DETONATE_JAMMED) {
            player.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
            level.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.8f, 0.6f);
        } else {
            player.displayClientMessage(Component.translatable("msg.breachable.breach_none"), true);
        }
        return false;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (ARMED_CHARGES.isEmpty()) return;

        List<ArmedCharge> readyToDetonate = null;
        Iterator<ArmedCharge> it = ARMED_CHARGES.iterator();
        while (it.hasNext()) {
            ArmedCharge armed = it.next();
            ServerLevel level = event.getServer().getLevel(armed.dimension);
            if (level == null) {
                it.remove();
                continue;
            }

            BreachChargeData.PlacedCharge charge = BreachChargeData.get(level).getById(armed.chargeId);
            if (charge == null) {
                it.remove();
                continue;
            }

            if (BreachConfig.MUTE_CANCEL_ACTIVE_THERMITE.get()
                    && (MuteManager.isBlockJammed(level, charge.anchorPos()) || MuteManager.isBlockJammed(level, charge.matPos()))) {
                level.playSound(null, charge.matPos(), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.7f, 1.4f);
                it.remove();
                continue;
            }

            armed.ticksRemaining--;
            if (armed.ticksRemaining % 3 == 0) {
                Vec3 c = Vec3.atCenterOf(charge.matPos());
                level.sendParticles(ParticleTypes.FLAME, c.x, c.y, c.z, 3, 0.15, 0.15, 0.15, 0.02);
                level.playSound(null, charge.matPos(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.9f, 2.0f);
            }

            if (armed.ticksRemaining <= 0) {
                if (readyToDetonate == null) readyToDetonate = new ArrayList<>();
                readyToDetonate.add(armed);
                it.remove();
            }
        }

        if (readyToDetonate != null) {
            for (ArmedCharge armed : readyToDetonate) {
                ServerLevel level = event.getServer().getLevel(armed.dimension);
                if (level == null) continue;
                BreachChargeData.PlacedCharge charge = BreachChargeData.get(level).getById(armed.chargeId);
                if (charge != null) {
                    detonate(level, charge);
                }
            }
        }
    }

    private static void detonate(ServerLevel level, BreachChargeData.PlacedCharge charge) {
        BreachChargeData.get(level).removeCharge(charge.id());
        if (!level.getBlockState(charge.matPos()).isAir()) {
            level.setBlock(charge.matPos(), Blocks.AIR.defaultBlockState(), 3);
        }

        Player owner = charge.ownerUuid() != null ? level.getPlayerByUUID(charge.ownerUuid()) : null;
        int width = BreachConfig.BREACH_CHARGE_WIDTH.get();
        int height = BreachConfig.BREACH_CHARGE_HEIGHT.get();
        int depth = BreachConfig.BREACH_CHARGE_DEPTH.get();
        double maxHardness = BreachConfig.BREACH_CHARGE_MAX_HARDNESS.get();
        boolean dropBlocks = BreachConfig.DROP_BLOCKS.get();
        boolean chiselLoaded = BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits");

        Direction attachedFace = charge.attachedFace();
        Direction inward = attachedFace.getOpposite();
        Direction uDir = charge.uDir();
        Direction vDir = charge.vDir();
        BlockPos anchor = charge.anchorPos();

        int uMin = -(width - 1) / 2;
        int uMax = uMin + width - 1;
        int vMin;
        int vMax;

        if (attachedFace.getAxis().isHorizontal()) {
            if (height >= 2 && canBreachChargeAffect(level, anchor.below(), level.getBlockState(anchor.below()))) {
                vMin = -1;
                vMax = height - 2;
            } else {
                vMin = 0;
                vMax = height - 1;
            }
        } else {
            vMin = uMin;
            vMax = uMax;
        }

        BlockHealthData healthData = BlockHealthData.get(level);
        BarricadeData barricadeData = BarricadeData.get(level);
        Set<Integer> barricadesToShatter = new HashSet<>();

        for (int d = 0; d < depth; d++) {
            for (int u = uMin; u <= uMax; u++) {
                for (int v = vMin; v <= vMax; v++) {
                    BlockPos pos = anchor.relative(uDir, u).relative(vDir, v).relative(inward, d);
                    BlockState s = level.getBlockState(pos);
                    if (s.isAir()) continue;

                    BarricadeData.BarricadeGroup group = barricadeData.getAt(pos);
                    if (group != null) {
                        if (!group.armored() || BreachConfig.BREACH_CHARGE_BREAK_CASTLE.get()) {
                            barricadesToShatter.add(group.id());
                        }
                        continue;
                    }

                    if (!canBreachChargeAffect(level, pos, s)) continue;

                    ResetData.recordOriginal(level, pos);
                    healthData.remove(pos);
                    level.destroyBlockProgress(pos.hashCode(), pos, -1);

                    if (chiselLoaded && ChiselCompat.isVerticalFloorContext(level, pos, s)) {
                        ChiselCompat.placeFloorJoists(level, pos);
                    } else {
                        level.destroyBlock(pos, dropBlocks, owner);
                    }

                    level.sendParticles(
                            new BlockParticleOption(ParticleTypes.BLOCK, s),
                            pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                            14, 0.35, 0.35, 0.35, 0.25
                    );
                }
            }
        }

        for (int id : barricadesToShatter) {
            BarricadeManager.shatterBarricade(level, barricadeData, id, false);
        }

        // Rough up edges with Chisels & Bits
        double borderBits = BreachConfig.BREACH_CHARGE_BORDER_CARVE_BITS.get();
        if (borderBits > 0.0 && chiselLoaded) {
            for (int d = 0; d < depth; d++) {
                for (int u = uMin - 1; u <= uMax + 1; u++) {
                    for (int v = vMin - 1; v <= vMax + 1; v++) {
                        boolean onU = (u == uMin - 1 || u == uMax + 1);
                        boolean onV = (v == vMin - 1 || v == vMax + 1);
                        if (onU == onV) continue;

                        BlockPos pos = anchor.relative(uDir, u).relative(vDir, v).relative(inward, d);
                        Direction towardHole;
                        if (u == uMin - 1) towardHole = uDir;
                        else if (u == uMax + 1) towardHole = uDir.getOpposite();
                        else if (v == vMin - 1) towardHole = vDir;
                        else towardHole = vDir.getOpposite();

                        ChiselCompat.carveThermiteRim(level, pos, towardHole, borderBits, (float) maxHardness, false, owner);
                    }
                }
            }
        }

        Vec3 blastCenter = Vec3.atCenterOf(anchor);
        Vec3 backCenter = blastCenter.add(Vec3.atLowerCornerOf(inward.getNormal()).scale(1.1));

        // Destroy nearby gadgets (Bandit, Mute, shields, other breach charges)
        BanditManager.onExplosion(level, backCenter, 3.0f);
        MuteManager.onExplosion(level, backCenter, 3.0f);
        ShieldManager.onExplosion(level, backCenter, 3.2f, (float) maxHardness);
        RazorWireManager.onExplosion(level, backCenter, 3.2f);
        DenariManager.onExplosion(level, backCenter, 3.2f);
        SiphonManager.onExplosion(level, backCenter, 3.2f);
        AceSelmaManager.onExplosion(level, backCenter, 3.2f);
        onExplosion(level, blastCenter, 2.5f);
        ThermiteManager.onExplosion(level, blastCenter, 2.5f);

        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, blastCenter.x, blastCenter.y, blastCenter.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.SMOKE, backCenter.x, backCenter.y, backCenter.z, 24, 0.7, 0.7, 0.7, 0.15);
        level.playSound(null, anchor, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.5f, 1.05f);

        // Directional blast damage (heavy behind the wall, light on the placer side)
        float frontDmg = BreachConfig.BREACH_CHARGE_FRONT_DAMAGE.get().floatValue();
        float backDmg = BreachConfig.BREACH_CHARGE_BACK_DAMAGE.get().floatValue();
        Vec3 inwardVec = Vec3.atLowerCornerOf(inward.getNormal());
        double radius = 3.5;

        AABB box = new AABB(blastCenter, blastCenter).inflate(radius);
        for (LivingEntity living : level.getEntitiesOfClass(LivingEntity.class, box)) {
            Vec3 entityCenter = living.position().add(0, living.getBbHeight() * 0.5, 0);
            double dist = entityCenter.distanceTo(blastCenter);
            if (dist > radius) continue;

            boolean onBackSide = entityCenter.subtract(blastCenter).dot(inwardVec) >= 0.0;
            float baseDmg = onBackSide ? backDmg : frontDmg;
            if (baseDmg <= 0f) continue;

            float falloff = (float) Math.max(0.2, 1.0 - (dist / radius));
            living.hurt(level.damageSources().explosion(owner, owner), baseDmg * falloff);
        }
    }

    /** Pick up with Shift + Right-Click. */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        if (!player.isShiftKeyDown()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        BreachChargeData.PlacedCharge charge = BreachChargeData.get(level).getAt(pos);
        if (charge == null) return;

        destroyCharge(level, charge.id(), true);

        if (BreachConfig.BREACH_CHARGE_RETURN_ON_PICKUP.get() && !player.getAbilities().instabuild) {
            ItemStack returned = new ItemStack(Breachable.BREACH_CHARGE_ITEM.get());
            if (!player.getInventory().add(returned)) {
                player.drop(returned, false);
            }
        }

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    /** Left-click melee destroys an unarmed breach charge harmlessly. */
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        BreachChargeData.PlacedCharge charge = BreachChargeData.get(level).getAt(pos);
        if (charge == null) return;

        event.setCanceled(true);
        destroyCharge(level, charge.id(), false);
    }

    /** Handles destruction from gunfire via BreachHandler. */
    public static boolean tryDestroyChargeAt(ServerLevel level, BlockPos pos) {
        BreachChargeData.PlacedCharge charge = BreachChargeData.get(level).getAt(pos);
        if (charge == null) return false;
        destroyCharge(level, charge.id(), false);
        return true;
    }

    /** Bandit electricity destroys any breach charges mounted on electrified blocks. */
    public static void zapChargesOnBlocks(ServerLevel level, Set<BlockPos> electrifiedBlocks) {
        if (electrifiedBlocks.isEmpty()) return;
        for (BreachChargeData.PlacedCharge charge : BreachChargeData.get(level).getAllCharges()) {
            if (electrifiedBlocks.contains(charge.anchorPos())) {
                Vec3 c = Vec3.atCenterOf(charge.matPos());
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, c.x, c.y, c.z, 22, 0.3, 0.3, 0.3, 0.25);
                level.playSound(null, charge.matPos(), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.9f, 1.35f);
                destroyCharge(level, charge.id(), false);
            }
        }
    }

    public static void onExplosion(ServerLevel level, Vec3 center, float rawRadius) {
        double maxDist = Math.max(2.0, rawRadius * 0.85);
        for (BreachChargeData.PlacedCharge charge : BreachChargeData.get(level).getAllCharges()) {
            if (Vec3.atCenterOf(charge.matPos()).distanceTo(center) <= maxDist) {
                destroyCharge(level, charge.id(), false);
            }
        }
    }

    public static void destroyCharge(ServerLevel level, int chargeId, boolean pickup) {
        ARMED_CHARGES.removeIf(a -> a.dimension.equals(level.dimension()) && a.chargeId == chargeId);
        BreachChargeData.PlacedCharge removed = BreachChargeData.get(level).removeCharge(chargeId);
        if (removed == null) return;

        BlockPos pos = removed.matPos();
        if (!level.getBlockState(pos).isAir()) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }

        if (!pickup) {
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 14, 0.2, 0.2, 0.2, 0.2);
            level.playSound(null, pos, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.9f, 0.9f);
        } else {
            level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.8f, 1.2f);
        }
    }

    private static boolean isAlreadyArmed(ServerLevel level, int chargeId) {
        for (ArmedCharge a : ARMED_CHARGES) {
            if (a.dimension.equals(level.dimension()) && a.chargeId == chargeId) return true;
        }
        return false;
    }

    private static boolean canBreachChargeAffect(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.isAir() || state.getDestroySpeed(level, pos) < 0f) return false;
        if (ReinforcementManager.isValidReinforcedBlock(level, pos)) return false;
        if (MiraData.get(level).isMiraBlock(pos)) return false;
        if (ShieldData.get(level).isShieldBlock(pos)) return false;
        if (ThermiteData.get(level).isChargeBlock(pos)
                || BreachChargeData.get(level).isChargeBlock(pos)
                || BanditData.get(level).isBattery(pos)
                || MuteData.get(level).isJammer(pos)) {
            return false;
        }

        BarricadeData.BarricadeGroup group = BarricadeData.get(level).getAt(pos);
        if (group != null) {
            return !group.armored() || BreachConfig.BREACH_CHARGE_BREAK_CASTLE.get();
        }

        double maxHardness = BreachConfig.BREACH_CHARGE_MAX_HARDNESS.get();
        BreachConfig.BlockSpec spec = BreachConfig.getBlockSpec(state);
        if (spec != null) {
            return spec.hardness() <= maxHardness;
        }

        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("chiselsandbits");
    }
}