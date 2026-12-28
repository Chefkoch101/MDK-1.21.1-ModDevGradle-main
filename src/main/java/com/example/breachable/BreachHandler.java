package com.example.breachable;

import com.mojang.logging.LogUtils;
import com.tacz.guns.api.event.server.AmmoHitBlockEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class BreachHandler {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static volatile boolean explosionFieldChecked = false;
    private static volatile Field explosionField = null;
    private static volatile boolean damageFieldChecked = false;
    private static volatile Field damageField = null;

    private static final Map<UUID, Integer> WALLBANG_COUNTS = new HashMap<>();

    private BreachHandler() {}

    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos pos = event.getPos();

        BlockHealthData.get(level).remove(pos);
        ReinforcementData.get(level).removeBlock(pos);
        BarricadeData.get(level).removeBlock(pos);
        if (MiraData.get(level).isMiraBlock(pos)) {
            MiraData.get(level).removeBlock(pos);
            MiraManager.syncAllToLevel(level);
        }
        BanditData.get(level).removeBattery(pos);
        MuteData.get(level).removeJammer(pos);
        BreachChargeData.get(level).removeAt(pos);
        ThermiteData.get(level).removeAt(pos);
        FoamData.get(level).removeFoamBlock(pos);
        RazorWireData.get(level).removeWire(pos);
        EntryTrapData.get(level).removeTrap(pos);
        SnapTrapManager.onBlockBreak(level, pos);
        SanityStationManager.onBlockBreak(level, pos);
        ArmorPackManager.onBlockBreak(level, pos);
        OverclockRelayManager.onBlockBreak(level, pos);
        BadCompositionManager.onBlockBreak(level, pos);
        BadDoctorManager.onBlockBreak(level, pos);
        if (KineticBarrierManager.handleDirectBlockBreak(level, event.getPlayer(), pos)) {
            event.setCanceled(true);
            return;
        }

        ShieldData.PlacedShield shield = ShieldData.get(level).getAt(pos);
        if (shield != null) {
            ShieldManager.destroyShield(level, shield.id(), false);
        }
    }

    public static void onAmmoHitBlock(AmmoHitBlockEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        var ammo = event.getAmmo();
        if (BreachConfig.ENABLE_EXPLOSION_BREACHING.get() && isExplosiveBullet(ammo)) {
            return;
        }

        BlockHitResult hit = event.getHitResult();
        BlockState state = event.getState();
        ResourceLocation ammoId = ammo.getAmmoId();
        float ammoPen = BreachConfig.getAmmoPenetration(ammoId);
        float rawBulletDamage = ammo.getDamage(hit.getLocation());

        processBulletBlockImpact(level, ammo, hit, state, rawBulletDamage, ammoId, ammoPen, ammo.getOwner(), event);
    }

    /** Shared bullet-vs-block breaching pipeline used by both TaCZ and Superb Warfare projectiles. */
    public static void processBulletBlockImpact(
            ServerLevel level,
            Entity ammo,
            BlockHitResult hit,
            BlockState state,
            float rawBulletDamage,
            @Nullable ResourceLocation ammoId,
            float ammoPen,
            @Nullable Entity owner,
            @Nullable Object eventObj
    ) {
        BlockPos pos = hit.getBlockPos();

        if (BanditManager.tryDestroyBatteryAt(level, pos)
                || MuteManager.tryDestroyJammerAt(level, pos)
                || BreachChargeManager.tryDestroyChargeAt(level, pos)
                || ThermiteManager.tryDestroyChargeAt(level, pos)
                || EntryTrapManager.tryDestroyTrapAt(level, pos)
                || SnapTrapManager.tryBulletHitAt(level, pos, rawBulletDamage)
                || SanityStationManager.tryBulletHitAt(level, pos, rawBulletDamage)
                || ArmorPackManager.tryBulletHitAt(level, pos, rawBulletDamage)
                || OverclockRelayManager.tryBulletHitAt(level, pos, rawBulletDamage)
                || BadCompositionManager.tryBulletHitAt(level, pos, rawBulletDamage)
                || BadDoctorManager.tryBulletHitAt(level, pos, rawBulletDamage)) {
            if (eventObj instanceof ICancellableEvent cancellable) {
                cancellable.setCanceled(true);
            }
            ammo.discard();
            return;
        }

        if (ShieldData.get(level).isShieldBlock(pos)) {
            Vec3 loc = hit.getLocation();
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, loc.x, loc.y, loc.z, 6, 0.06, 0.06, 0.06, 0.14);
            level.playSound(null, pos, SoundEvents.SHIELD_BLOCK, SoundSource.BLOCKS, 0.55f, 1.35f);
            return;
        }

        if (KineticBarrierData.get(level).isBarrierBlock(pos)) {
            Vec3 loc = hit.getLocation();
            level.sendParticles(ParticleTypes.CRIT, loc.x, loc.y, loc.z, 6, 0.06, 0.06, 0.06, 0.14);
            level.playSound(null, pos, SoundEvents.SHIELD_BLOCK, SoundSource.BLOCKS, 0.55f, 0.85f);
            return;
        }

        if (MiraData.get(level).isMiraBlock(pos)) {
            if (MiraManager.tryPopByShot(level, pos, hit.getDirection(), hit.getLocation())) {
                if (eventObj instanceof ICancellableEvent cancellable) {
                    cancellable.setCanceled(true);
                }
                ammo.discard();
                return;
            }
            Vec3 loc = hit.getLocation();
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, loc.x, loc.y, loc.z, 6, 0.06, 0.06, 0.06, 0.14);
            level.playSound(null, pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.35f, 1.75f);
            return;
        }

        BarricadeData.BarricadeGroup barricadeGroup = BarricadeData.get(level).getAt(pos);
        boolean isBarricade = barricadeGroup != null;
        boolean isArmored = isBarricade && barricadeGroup.armored();
        boolean isReinforced = ReinforcementManager.isValidReinforcedBlock(level, pos);
        boolean isFoam = FoamData.get(level).isFoamBlock(pos);

        BreachConfig.BlockSpec spec;
        if (isBarricade) {
            spec = BarricadeManager.getBarricadeSpec(isArmored);
        } else if (isReinforced) {
            spec = ReinforcementManager.getReinforcementSpec();
        } else {
            spec = BreachConfig.getBlockSpec(state);
            if (spec == null && isFoam) {
                spec = FoamManager.getFoamSpec();
            }
        }

        boolean isChiseledBlock = BuiltInRegistries.BLOCK.getKey(state.getBlock())
                .getNamespace().equals("chiselsandbits");

        if (BreachConfig.LOG_AMMO_IDS.get()) {
            LOGGER.info("[Breachable] ammo={} (pen={}) hit block={} barricade={} reinforced={} foam={}",
                    ammoId, ammoPen, BuiltInRegistries.BLOCK.getKey(state.getBlock()), isBarricade, isReinforced, isFoam);
        }

        if (spec == null && !isChiseledBlock) return;

        if (isReinforced && ammoPen < spec.hardness()) {
            Vec3 loc = hit.getLocation();
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, loc.x, loc.y, loc.z, 6, 0.08, 0.08, 0.08, 0.15);
            level.playSound(null, pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.35f, 1.65f);
            return;
        }

        float baseBlockDamage = rawBulletDamage * (float) BreachConfig.DAMAGE_MULTIPLIER.get().doubleValue();
        if (baseBlockDamage <= 0f) return;

        if (BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            ChiselCompat.CarveResult carve = ChiselCompat.tryCarveHole(
                    level,
                    hit,
                    state,
                    ammo.getDeltaMovement(),
                    baseBlockDamage,
                    ammoId,
                    ammoPen,
                    owner
            );

            if (carve.carved()) {
                boolean continuedForWallbang = false;

                if (carve.piercedThrough() && BreachConfig.ENABLE_WALLBANGS.get()) {
                    continuedForWallbang = handleWallbang(level, ammo, carve, rawBulletDamage);
                }

                if (BreachConfig.CANCEL_BULLET_HOLE_ON_CARVE.get() || continuedForWallbang) {
                    if (eventObj instanceof ICancellableEvent cancellable) {
                        cancellable.setCanceled(true);
                    }
                    if (!continuedForWallbang) {
                        WALLBANG_COUNTS.remove(ammo.getUUID());
                        ammo.discard();
                    }
                }
                return;
            }
        }

        if (spec == null || ammoPen < spec.hardness()) return;

        float specialty = BreachConfig.getCaliberBlockMultiplier(
                ammoId,
                isBarricade ? BarricadeManager.getParticleState(isArmored) : state,
                isBarricade,
                isArmored
        );
        applyBlockDamage(level, pos, state, spec, baseBlockDamage * specialty, owner, isBarricade, isReinforced, isFoam);
    }

    /** Safe raycast block-breaching pipeline for Team Leader AI squad minions (never discards the shooter). */
    public static void processBotBulletHit(
            ServerLevel level,
            @Nullable Entity shooter,
            BlockHitResult hit,
            BlockState state,
            Vec3 bulletDir,
            float rawBulletDamage,
            @Nullable ResourceLocation ammoId,
            float ammoPen
    ) {
        BlockPos pos = hit.getBlockPos();

        if (BanditManager.tryDestroyBatteryAt(level, pos)
                || MuteManager.tryDestroyJammerAt(level, pos)
                || BreachChargeManager.tryDestroyChargeAt(level, pos)
                || ThermiteManager.tryDestroyChargeAt(level, pos)
                || EntryTrapManager.tryDestroyTrapAt(level, pos)
                || SnapTrapManager.tryBulletHitAt(level, pos, rawBulletDamage)
                || SanityStationManager.tryBulletHitAt(level, pos, rawBulletDamage)
                || ArmorPackManager.tryBulletHitAt(level, pos, rawBulletDamage)
                || OverclockRelayManager.tryBulletHitAt(level, pos, rawBulletDamage)
                || BadCompositionManager.tryBulletHitAt(level, pos, rawBulletDamage)
                || BadDoctorManager.tryBulletHitAt(level, pos, rawBulletDamage)) {
            return;
        }

        if (ShieldData.get(level).isShieldBlock(pos)) {
            Vec3 loc = hit.getLocation();
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, loc.x, loc.y, loc.z, 5, 0.06, 0.06, 0.06, 0.14);
            level.playSound(null, pos, SoundEvents.SHIELD_BLOCK, SoundSource.BLOCKS, 0.5f, 1.35f);
            return;
        }

        if (KineticBarrierData.get(level).isBarrierBlock(pos)) {
            Vec3 loc = hit.getLocation();
            level.sendParticles(ParticleTypes.CRIT, loc.x, loc.y, loc.z, 5, 0.06, 0.06, 0.06, 0.14);
            return;
        }

        if (MiraData.get(level).isMiraBlock(pos)) {
            if (MiraManager.tryPopByShot(level, pos, hit.getDirection(), hit.getLocation())) {
                return;
            }
            Vec3 loc = hit.getLocation();
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, loc.x, loc.y, loc.z, 5, 0.06, 0.06, 0.06, 0.14);
            return;
        }

        BarricadeData.BarricadeGroup barricadeGroup = BarricadeData.get(level).getAt(pos);
        boolean isBarricade = barricadeGroup != null;
        boolean isArmored = isBarricade && barricadeGroup.armored();
        boolean isReinforced = ReinforcementManager.isValidReinforcedBlock(level, pos);
        boolean isFoam = FoamData.get(level).isFoamBlock(pos);

        BreachConfig.BlockSpec spec;
        if (isBarricade) {
            spec = BarricadeManager.getBarricadeSpec(isArmored);
        } else if (isReinforced) {
            spec = ReinforcementManager.getReinforcementSpec();
        } else {
            spec = BreachConfig.getBlockSpec(state);
            if (spec == null && isFoam) {
                spec = FoamManager.getFoamSpec();
            }
        }

        boolean isChiseledBlock = BuiltInRegistries.BLOCK.getKey(state.getBlock())
                .getNamespace().equals("chiselsandbits");
        if (spec == null && !isChiseledBlock) return;
        if (isReinforced && ammoPen < spec.hardness()) return;

        float baseBlockDamage = rawBulletDamage * (float) BreachConfig.DAMAGE_MULTIPLIER.get().doubleValue();
        if (baseBlockDamage <= 0f) return;

        if (BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            ChiselCompat.CarveResult carve = ChiselCompat.tryCarveHole(
                    level, hit, state, bulletDir, baseBlockDamage, ammoId, ammoPen, shooter
            );
            if (carve.carved()) return;
        }

        if (spec == null || ammoPen < spec.hardness()) return;
        float specialty = BreachConfig.getCaliberBlockMultiplier(
                ammoId,
                isBarricade ? BarricadeManager.getParticleState(isArmored) : state,
                isBarricade,
                isArmored
        );
        applyBlockDamage(level, pos, state, spec, baseBlockDamage * specialty, shooter, isBarricade, isReinforced, isFoam);
    }

    private static boolean handleWallbang(
            ServerLevel level,
            Entity ammo,
            ChiselCompat.CarveResult carve,
            float rawBulletDamage
    ) {
        UUID bulletId = ammo.getUUID();
        if (WALLBANG_COUNTS.size() > 512) WALLBANG_COUNTS.clear();

        int piercedSoFar = WALLBANG_COUNTS.getOrDefault(bulletId, 0);
        if (piercedSoFar >= BreachConfig.WALLBANG_MAX_WALLS.get()) {
            return false;
        }
        WALLBANG_COUNTS.put(bulletId, piercedSoFar + 1);

        float wallbangMult = (float) (carve.wasBarricade()
                ? BreachConfig.WALLBANG_BARRICADE_DAMAGE_MULTIPLIER.get().doubleValue()
                : BreachConfig.WALLBANG_DAMAGE_MULTIPLIER.get().doubleValue());

        Vec3 vel = ammo.getDeltaMovement();
        double speed = vel.length();
        if (speed < 1e-4) return false;
        Vec3 dir = vel.scale(1.0 / speed);

        Vec3 start = carve.exitPoint();
        double checkDist = Math.max(speed, 2.0);
        Vec3 end = start.add(dir.scale(checkDist));

        BlockHitResult nextBlock = level.clip(new ClipContext(
                start,
                end,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                ammo
        ));
        if (nextBlock.getType() == HitResult.Type.BLOCK) {
            end = nextBlock.getLocation();
        }

        Entity owner = tryGetOwner(ammo);
        AABB searchBox = new AABB(start, end).inflate(0.35);
        EntityHitResult entityHit = ProjectileUtil.getEntityHitResult(
                level,
                ammo,
                start,
                end,
                searchBox,
                e -> e instanceof LivingEntity && e.isAlive() && e != owner && !e.isSpectator()
        );

        if (entityHit != null && entityHit.getEntity() instanceof LivingEntity target) {
            float wallbangDamage = rawBulletDamage * wallbangMult;
            Vec3 hitLoc = entityHit.getLocation();

            boolean headshot = Math.abs(hitLoc.y - target.getEyeY()) <= 0.28;
            if (headshot) {
                wallbangDamage *= BreachConfig.WALLBANG_HEADSHOT_MULTIPLIER.get().floatValue();
            }

            LivingEntity livingOwner = owner instanceof LivingEntity l ? l : null;
            DamageSource src = level.damageSources().mobProjectile(ammo, livingOwner);
            MatchStatsTracker.tagHitContext(target.getUUID(), null, headshot, true, level.getServer().getTickCount());
            target.invulnerableTime = 0;
            target.hurt(src, wallbangDamage);

            level.sendParticles(
                    ParticleTypes.CRIT,
                    hitLoc.x, hitLoc.y, hitLoc.z,
                    headshot ? 10 : 5, 0.1, 0.1, 0.1, 0.12
            );
            if (headshot) {
                level.playSound(null, target.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 0.8f, 1.3f);
            }

            return false;
        }

        scaleBulletDamage(ammo, wallbangMult);
        return true;
    }

    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (!BreachConfig.ENABLE_EXPLOSION_BREACHING.get()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        Explosion explosion = event.getExplosion();
        float rawRadius = explosion.radius();
        if (rawRadius < BreachConfig.MIN_EXPLOSION_RADIUS.get()) return;
        if (BreachConfig.ONLY_BLOCK_BREAKING_EXPLOSIONS.get() && !explosion.interactsWithBlocks()) return;

        Entity direct = explosion.getDirectSourceEntity();
        Entity owner = explosion.getIndirectSourceEntity() != null ? explosion.getIndirectSourceEntity() : direct;

        ResourceLocation entityId = direct != null ? BuiltInRegistries.ENTITY_TYPE.getKey(direct.getType()) : null;
        ResourceLocation ammoId = tryGetAmmoId(direct);

        float blastPen = resolveExplosionPenetration(ammoId, entityId, rawRadius);

        if (BreachConfig.LOG_EXPLOSIONS.get()) {
            LOGGER.info("[Breachable] explosion entity={} ammo={} radius={} pen={} interactsWithBlocks={}",
                    entityId, ammoId, rawRadius, blastPen, explosion.interactsWithBlocks());
        }

        Vec3 center = explosion.center();
        BanditManager.onExplosion(level, center, rawRadius);
        MuteManager.onExplosion(level, center, rawRadius);
        BreachChargeManager.onExplosion(level, center, rawRadius);
        ThermiteManager.onExplosion(level, center, rawRadius);
        RazorWireManager.onExplosion(level, center, rawRadius);
        EntryTrapManager.onExplosion(level, center, rawRadius);
        ShieldManager.onExplosion(level, center, rawRadius, blastPen);
        SnapTrapManager.onExplosion(level, center, rawRadius);
        SanityStationManager.onExplosion(level, center, rawRadius);
        ArmorPackManager.onExplosion(level, center, rawRadius);
        OverclockRelayManager.onExplosion(level, center, rawRadius);
        BadCompositionManager.onExplosion(level, center, rawRadius);
        BadDoctorManager.onExplosion(level, center, rawRadius);
        KineticBarrierManager.onExplosion(level, center, rawRadius);

        Set<BlockPos> handled;

        if (BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            handled = ChiselCompat.applyExplosionBreach(level, center, rawRadius, blastPen, owner);
        } else {
            handled = applyNormalExplosionBreach(level, center, rawRadius, blastPen, owner);
        }

        if (BreachConfig.PREVENT_VANILLA_EXPLOSION_DESTRUCTION.get()) {
            event.getAffectedBlocks().clear();
        } else if (!handled.isEmpty()) {
            event.getAffectedBlocks().removeAll(handled);
        }
    }

    private static Set<BlockPos> applyNormalExplosionBreach(
            ServerLevel level,
            Vec3 center,
            float rawRadius,
            float blastPen,
            @Nullable Entity owner
    ) {
        double maxCap = BreachConfig.MAX_EXPLOSION_RADIUS.get();
        double baseRadius = Math.min(rawRadius * BreachConfig.EXPLOSION_RADIUS_MULTIPLIER.get(), maxCap);
        if (baseRadius <= 0.1) return Set.of();

        int scanR = Mth.ceil(Math.min(baseRadius * 1.35, maxCap) + 0.5);
        int cx = Mth.floor(center.x);
        int cy = Mth.floor(center.y);
        int cz = Mth.floor(center.z);

        double damageMult = BreachConfig.EXPLOSION_DAMAGE_MULTIPLIER.get();
        BarricadeData barricadeData = BarricadeData.get(level);
        FoamData foamData = FoamData.get(level);
        Set<BlockPos> handled = new HashSet<>();

        for (int bx = cx - scanR; bx <= cx + scanR; bx++) {
            for (int by = cy - scanR; by <= cy + scanR; by++) {
                for (int bz = cz - scanR; bz <= cz + scanR; bz++) {
                    BlockPos pos = new BlockPos(bx, by, bz);
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) continue;
                    if (MiraData.get(level).isMiraBlock(pos) || ShieldData.get(level).isShieldBlock(pos)) {
                        handled.add(pos);
                        continue;
                    }

                    BarricadeData.BarricadeGroup group = barricadeData.getAt(pos);
                    boolean isBarricade = group != null;
                    boolean isReinforced = ReinforcementManager.isValidReinforcedBlock(level, pos);
                    boolean isFoam = foamData.isFoamBlock(pos);

                    BreachConfig.BlockSpec spec;
                    if (isBarricade) {
                        spec = BarricadeManager.getBarricadeSpec(group.armored());
                    } else if (isReinforced) {
                        spec = ReinforcementManager.getReinforcementSpec();
                    } else {
                        spec = BreachConfig.getBlockSpec(state);
                        if (spec == null && isFoam) {
                            spec = FoamManager.getFoamSpec();
                        }
                    }
                    if (spec == null) continue;

                    if (blastPen < spec.hardness()) {
                        handled.add(pos);
                        continue;
                    }

                    double hpFactor = Mth.clamp(Math.sqrt(30.0 / spec.hp()), 0.45, 1.35);
                    double localRadius = Math.min(baseRadius * hpFactor, maxCap);
                    double dist = center.distanceTo(new Vec3(bx + 0.5, by + 0.5, bz + 0.5));
                    if (dist > localRadius) continue;

                    handled.add(pos);
                    float falloff = (float) Mth.clamp(1.0 - (dist / (localRadius + 0.75)), 0.15, 1.0);
                    float damage = (float) (rawRadius * damageMult * falloff);
                    applyBlockDamage(level, pos, state, spec, damage, owner, isBarricade, isReinforced, isFoam);
                }
            }
        }

        return handled;
    }

    private static void applyBlockDamage(
            ServerLevel level,
            BlockPos pos,
            BlockState state,
            BreachConfig.BlockSpec spec,
            float damage,
            @Nullable Entity owner,
            boolean isBarricade,
            boolean isReinforced,
            boolean isFoam
    ) {
        String blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        BlockHealthData data = BlockHealthData.get(level);
        float total = data.addDamage(pos, damage, blockId);

        int crackId = pos.hashCode();
        if (total >= spec.hp()) {
            ResetData.recordOriginal(level, pos);
            data.remove(pos);

            int barricadeId = -1;
            if (isBarricade) {
                BarricadeData bData = BarricadeData.get(level);
                BarricadeData.BarricadeGroup group = bData.getAt(pos);
                if (group != null) barricadeId = group.id();
                bData.removeBlock(pos);
            }
            if (isReinforced) {
                ReinforcementData.get(level).removeBlock(pos);
            }
            if (isFoam) {
                FoamData.get(level).removeFoamBlock(pos);
            }

            level.destroyBlockProgress(crackId, pos, -1);
            boolean noDrop = isBarricade || isReinforced || isFoam;
            level.destroyBlock(pos, !noDrop && BreachConfig.DROP_BLOCKS.get(), owner);

            if (barricadeId >= 0 && !BarricadeManager.isDeploying(barricadeId)) {
                BarricadeData bData = BarricadeData.get(level);
                BarricadeData.BarricadeGroup group = bData.getById(barricadeId);
                if (group != null) {
                    double collapseFraction = group.armored()
                            ? BreachConfig.CASTLE_COLLAPSE_FRACTION.get()
                            : BreachConfig.BARRICADE_COLLAPSE_FRACTION.get();
                    if (collapseFraction < 1.0) {
                        double destroyed = 1.0 - ((double) group.blocks().size() / Math.max(1, group.initialBlockCount()));
                        if (destroyed >= collapseFraction) {
                            BarricadeManager.shatterBarricade(level, bData, barricadeId, false);
                        }
                    }
                }
            }
        } else {
            int stage = Mth.clamp((int) (total / spec.hp() * 10f), 0, 9);
            level.destroyBlockProgress(crackId, pos, stage);
        }
    }

    private static float resolveExplosionPenetration(
            @Nullable ResourceLocation ammoId,
            @Nullable ResourceLocation entityId,
            float rawRadius
    ) {
        Float ammoExplicit = BreachConfig.getExplicitAmmoPenetration(ammoId);
        if (ammoExplicit != null) return ammoExplicit;

        Float entityExplicit = BreachConfig.getExplicitExplosionPenetration(entityId);
        if (entityExplicit != null) return entityExplicit;

        return rawRadius * BreachConfig.EXPLOSION_PENETRATION_PER_RADIUS.get().floatValue();
    }

    @Nullable
    private static ResourceLocation tryGetAmmoId(@Nullable Entity entity) {
        if (entity == null) return null;
        try {
            Method m = entity.getClass().getMethod("getAmmoId");
            Object result = m.invoke(entity);
            if (result instanceof ResourceLocation id) return id;
        } catch (Exception ignored) {}
        return null;
    }

    @Nullable
    private static Entity tryGetOwner(Entity entity) {
        try {
            Method m = entity.getClass().getMethod("getOwner");
            Object result = m.invoke(entity);
            if (result instanceof Entity e) return e;
        } catch (Exception ignored) {}
        return null;
    }

    private static void scaleBulletDamage(Object ammo, float multiplier) {
        if (!damageFieldChecked) {
            String[] names = {"damageAmount", "damage", "baseDamage"};
            outer:
            for (Class<?> c = ammo.getClass(); c != null; c = c.getSuperclass()) {
                for (String n : names) {
                    try {
                        Field f = c.getDeclaredField(n);
                        if (f.getType() == float.class) {
                            f.setAccessible(true);
                            damageField = f;
                            break outer;
                        }
                    } catch (NoSuchFieldException ignored) {}
                }
            }
            damageFieldChecked = true;
        }
        Field f = damageField;
        if (f == null) return;
        try {
            f.setFloat(ammo, f.getFloat(ammo) * multiplier);
        } catch (IllegalAccessException ignored) {}
    }

    private static boolean isExplosiveBullet(Object ammo) {
        if (!explosionFieldChecked) {
            for (Class<?> c = ammo.getClass(); c != null; c = c.getSuperclass()) {
                try {
                    Field f = c.getDeclaredField("explosion");
                    f.setAccessible(true);
                    explosionField = f;
                    break;
                } catch (NoSuchFieldException ignored) {}
            }
            explosionFieldChecked = true;
        }
        Field f = explosionField;
        if (f == null) return false;
        try {
            return f.getBoolean(ammo);
        } catch (IllegalAccessException ignored) {
            return false;
        }
    }
}
