package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Server engine for the M99-HE Anti-Materiel Breaching Sniper Rifle:
 * - Fires high-velocity explosive shells that deal heavy direct damage (+ headshot multiplier)
 *   and detonate on impact to breach soft walls (Chisels & Bits + fallback), barricades, Castle walls & gadgets.
 * - Uses dedicated Explosive Shells (breachable:explosive_shell) with fully configurable magazine size & reload timing.
 */
public final class BreachSniperManager {
    private static final DustParticleOptions TRACER_SMOKE =
            new DustParticleOptions(new Vector3f(0.96f, 0.86f, 0.62f), 0.72f);

    private static final class ActiveReload {
        final int slot;
        final long startTick;
        final long completeTick;

        ActiveReload(int slot, long startTick, long completeTick) {
            this.slot = slot;
            this.startTick = startTick;
            this.completeTick = completeTick;
        }
    }

    private static final Map<UUID, Long> FIRE_COOLDOWN_UNTIL = new HashMap<>();
    private static final Map<UUID, ActiveReload> ACTIVE_RELOADS = new HashMap<>();

    public static boolean isReloading(UUID playerId) {
        return ACTIVE_RELOADS.containsKey(playerId);
    }

    private BreachSniperManager() {}

    public static void clearStates() {
        FIRE_COOLDOWN_UNTIL.clear();
        ACTIVE_RELOADS.clear();
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        FIRE_COOLDOWN_UNTIL.remove(id);
        ACTIVE_RELOADS.remove(id);
    }

    public static int getMaxMag() {
        return Math.max(1, Wave8Config.SNIPER_MAGAZINE_SIZE.get());
    }

    public static int countReserveShells(LivingEntity entity) {
        if (!(entity instanceof Player player)) return 0;
        if (player.getAbilities().instabuild) return 999;
        int total = 0;
        for (ItemStack st : player.getInventory().items) {
            if (!st.isEmpty() && st.is(Breachable.EXPLOSIVE_SHELL_ITEM.get())) {
                total += st.getCount();
            }
        }
        ItemStack off = player.getOffhandItem();
        if (!off.isEmpty() && off.is(Breachable.EXPLOSIVE_SHELL_ITEM.get())) {
            total += off.getCount();
        }
        return total;
    }

    private static int consumeReserveShells(ServerPlayer player, int needed) {
        if (player.getAbilities().instabuild) return needed;
        int taken = 0;
        for (ItemStack st : player.getInventory().items) {
            if (taken >= needed) break;
            if (!st.isEmpty() && st.is(Breachable.EXPLOSIVE_SHELL_ITEM.get())) {
                int take = Math.min(needed - taken, st.getCount());
                st.shrink(take);
                taken += take;
            }
        }
        if (taken < needed) {
            ItemStack off = player.getOffhandItem();
            if (!off.isEmpty() && off.is(Breachable.EXPLOSIVE_SHELL_ITEM.get())) {
                int take = Math.min(needed - taken, off.getCount());
                off.shrink(take);
                taken += take;
            }
        }
        return taken;
    }

    public static void handleAction(ServerPlayer player, BreachSniperActionPayload payload) {
        if (!Wave8Config.SNIPER_ENABLED.get()) return;
        if (!player.isAlive() || player.isSpectator()) return;
        ItemStack main = player.getMainHandItem();
        if (!(main.getItem() instanceof BreachSniperItem)) return;
        BreachSniperItem.ensureInitialized(main);

        if ("FIRE".equals(payload.action())) {
            tryFire(player, main);
        } else if ("RELOAD".equals(payload.action())) {
            tryStartReload(player, main);
        }
    }

    private static void tryFire(ServerPlayer shooter, ItemStack stack) {
        ServerLevel level = shooter.serverLevel();
        long now = level.getServer().getTickCount();
        UUID id = shooter.getUUID();

        if (ACTIVE_RELOADS.containsKey(id)) return;
        if (now < FIRE_COOLDOWN_UNTIL.getOrDefault(id, 0L)) return;

        int loaded = BreachSniperItem.getLoadedAmmo(stack);
        if (loaded <= 0) {
            if (countReserveShells(shooter) > 0) {
                tryStartReload(shooter, stack);
            } else {
                level.playSound(null, shooter.blockPosition(), SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.7f, 1.45f);
                shooter.displayClientMessage(Component.translatable("msg.breachable.sniper_no_ammo"), true);
                PacketDistributor.sendToPlayer(shooter, BreachSniperStatePayload.simple("DRY_FIRE", 0, false));
            }
            return;
        }

        // Consume 1 chambered shell
        BreachSniperItem.setLoadedAmmo(stack, loaded - 1);
        int cdTicks = Math.max(2, Wave8Config.SNIPER_FIRE_COOLDOWN_TICKS.get());
        FIRE_COOLDOWN_UNTIL.put(id, now + cdTicks);

        // Compute ultra-precise raycast (entity + block collider, shoots cleanly through Chisel micro-holes)
        double maxRange = Wave8Config.SNIPER_MAX_RANGE.get();
        Vec3 eye = LeanManager.getLeanedEyePosition(shooter);
        Vec3 look = shooter.getLookAngle().normalize();
        Vec3 rayEnd = eye.add(look.scale(maxRange));

        BlockHitResult blockHit = level.clip(new ClipContext(
                eye, rayEnd, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, shooter
        ));
        Vec3 blockImpact = blockHit.getType() != HitResult.Type.MISS ? blockHit.getLocation() : rayEnd;
        double bestDistSq = eye.distanceToSqr(blockImpact);

        LivingEntity directVictim = null;
        Vec3 directHitPos = null;
        boolean headshot = false;

        AABB searchBox = new AABB(eye, blockImpact).inflate(1.5);
        for (Entity cand : level.getEntities(shooter, searchBox, e -> e instanceof LivingEntity le && le.isAlive() && !le.isSpectator())) {
            if (cand instanceof Player targetPlayer && DynamicHitboxManager.isEnabled()) {
                DynamicHitboxManager.LimbRayHit limbHit = DynamicHitboxManager.raycastPlayer(targetPlayer, eye, blockImpact);
                if (limbHit != null) {
                    double dSq = eye.distanceToSqr(limbHit.hitPos());
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq;
                        directVictim = targetPlayer;
                        directHitPos = limbHit.hitPos();
                        headshot = limbHit.headshot();
                    }
                }
                continue;
            }
            AABB hitBox = cand.getBoundingBox().inflate(0.12);
            Optional<Vec3> optHit = hitBox.clip(eye, blockImpact);
            if (optHit.isPresent()) {
                double dSq = eye.distanceToSqr(optHit.get());
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    directVictim = (LivingEntity) cand;
                    directHitPos = optHit.get();
                    headshot = directHitPos.y >= (cand.getEyeY() - 0.28);
                }
            }
        }

        Vec3 impactPos = directHitPos != null ? directHitPos : blockImpact;
        boolean hitAnything = directVictim != null || blockHit.getType() != HitResult.Type.MISS;

        // Heavy anti-materiel report & muzzle flash particles
        level.playSound(null, shooter.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.35f, 1.55f);
        level.playSound(null, shooter.blockPosition(), SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.PLAYERS, 1.25f, 0.72f);

        Vec3 muzzleStart = eye.add(look.scale(0.85)).add(0.0, -0.08, 0.0);
        if (Wave8Config.SNIPER_TRACER_PARTICLES.get()) {
            spawnTracerParticles(level, muzzleStart, impactPos);
        }

        // Notify shooter + nearby observers of tracer/recoil
        BreachSniperStatePayload shotPayload = new BreachSniperStatePayload(
                "SHOT",
                cdTicks * 50,
                headshot,
                muzzleStart.x, muzzleStart.y, muzzleStart.z,
                impactPos.x, impactPos.y, impactPos.z
        );
        PacketDistributor.sendToPlayer(shooter, shotPayload);
        for (ServerPlayer nearby : level.players()) {
            if (nearby != shooter && nearby.distanceToSqr(shooter) < 96.0 * 96.0) {
                PacketDistributor.sendToPlayer(nearby, new BreachSniperStatePayload(
                        "TRACER", 0, false,
                        muzzleStart.x, muzzleStart.y, muzzleStart.z,
                        impactPos.x, impactPos.y, impactPos.z
                ));
            }
        }

        // Direct hit damage (high damage, headshot multiplier, killfeed integration)
        if (directVictim != null) {
            float baseDmg = Wave8Config.SNIPER_DIRECT_DAMAGE.get().floatValue();
            float mult = headshot ? Wave8Config.SNIPER_HEADSHOT_MULT.get().floatValue() : 1.0f;
            float totalDmg = baseDmg * mult;
            MatchStatsTracker.tagHitContext(directVictim.getUUID(), "M99-HE", headshot, false, now);
            directVictim.invulnerableTime = 0;
            directVictim.hurt(level.damageSources().playerAttack(shooter), totalDmg);
            shooter.playNotifySound(
                    headshot ? SoundEvents.EXPERIENCE_ORB_PICKUP : SoundEvents.ARROW_HIT_PLAYER,
                    SoundSource.PLAYERS, 0.75f, headshot ? 1.75f : 1.25f
            );
            PacketDistributor.sendToPlayer(shooter, BreachSniperStatePayload.simple("HIT", 220, headshot));
        }

        // Explosive shell breach & splash detonation on impact
        if (hitAnything) {
            detonateExplosiveShell(level, impactPos, shooter, directVictim, blockHit);
        }
    }

    private static void detonateExplosiveShell(
            ServerLevel level,
            Vec3 center,
            ServerPlayer shooter,
            @Nullable LivingEntity directVictim,
            BlockHitResult blockHit
    ) {
        double breachRadius = Wave8Config.SNIPER_BREACH_RADIUS.get();
        float pen = Wave8Config.SNIPER_BREACH_PENETRATION.get().floatValue();
        boolean breakBarricades = Wave8Config.SNIPER_DESTROY_BARRICADES.get();
        boolean breakCastle = Wave8Config.SNIPER_DESTROY_CASTLE.get();

        // 1. Barricades & Castle armor panels
        if ((breakBarricades || breakCastle) && breachRadius > 0.1) {
            BarricadeData bData = BarricadeData.get(level);
            Set<Integer> toShatter = new HashSet<>();
            int r = Mth.ceil(breachRadius + 0.5);
            BlockPos origin = BlockPos.containing(center);
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    for (int dz = -r; dz <= r; dz++) {
                        BlockPos pos = origin.offset(dx, dy, dz);
                        if (Vec3.atCenterOf(pos).distanceTo(center) > breachRadius + 0.45) continue;
                        BarricadeData.BarricadeGroup group = bData.getAt(pos);
                        if (group == null) continue;
                        if (group.armored() ? breakCastle : breakBarricades) {
                            toShatter.add(group.id());
                        }
                    }
                }
            }
            for (int id : toShatter) {
                BarricadeManager.shatterBarricade(level, bData, id, false);
            }
        }

        // 2. Gadgets (and optionally gadgets mounted behind reinforced walls, Kali LV-Lance style!)
        boolean hitReinforced = blockHit.getType() == HitResult.Type.BLOCK
                && ReinforcementManager.isValidReinforcedBlock(level, blockHit.getBlockPos());
        if (Wave8Config.SNIPER_DESTROY_GADGETS.get()
                && (!hitReinforced || Wave8Config.SNIPER_DESTROY_BEHIND_REINFORCED.get())) {
            float gadgetRadius = (float) Math.max(2.4, breachRadius * 1.45);
            BanditManager.onExplosion(level, center, gadgetRadius);
            MuteManager.onExplosion(level, center, gadgetRadius);
            BreachChargeManager.onExplosion(level, center, gadgetRadius);
            RazorWireManager.onExplosion(level, center, gadgetRadius);
            EntryTrapManager.onExplosion(level, center, gadgetRadius);
            ShieldManager.onExplosion(level, center, gadgetRadius, pen);
            DenariManager.onExplosion(level, center, gadgetRadius);
            SiphonManager.onExplosion(level, center, gadgetRadius);
            AceSelmaManager.onExplosion(level, center, gadgetRadius);
            SnapTrapManager.onExplosion(level, center, gadgetRadius);
            SanityStationManager.onExplosion(level, center, gadgetRadius);
            ArmorPackManager.onExplosion(level, center, gadgetRadius);
            OverclockRelayManager.onExplosion(level, center, gadgetRadius);
            BadCompositionManager.onExplosion(level, center, gadgetRadius);
            BadDoctorManager.onExplosion(level, center, gadgetRadius);
            KineticBarrierManager.onExplosion(level, center, gadgetRadius);
        }

        // 3. Soft-wall breach (Chisels & Bits precision breach hole or fallback block break)
        if (breachRadius > 0.15 && pen > 0.0f) {
            if (BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
                ChiselCompat.applyImpactBreach(level, center, breachRadius, pen, shooter);
            } else {
                applyFallbackBreach(level, center, breachRadius, pen, shooter);
            }
        }

        // 4. Visual explosion & crack
        BlockPos soundPos = BlockPos.containing(center);
        level.sendParticles(ParticleTypes.EXPLOSION, center.x, center.y, center.z, 2, 0.18, 0.18, 0.18, 0.0);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, center.x, center.y, center.z, 12, 0.45, 0.45, 0.45, 0.08);
        level.sendParticles(ParticleTypes.FLAME, center.x, center.y, center.z, 8, 0.25, 0.25, 0.25, 0.06);
        level.playSound(null, soundPos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.35f, 1.25f);

        // 5. Moderate explosive splash damage (excluding direct victim to prevent double full-hit)
        float splashMax = Wave8Config.SNIPER_SPLASH_DAMAGE.get().floatValue();
        double splashRadius = Wave8Config.SNIPER_SPLASH_RADIUS.get();
        if (splashMax > 0.01f && splashRadius > 0.1) {
            AABB box = new AABB(center, center).inflate(splashRadius);
            long now = level.getServer().getTickCount();
            for (LivingEntity living : level.getEntitiesOfClass(LivingEntity.class, box)) {
                if (!living.isAlive() || living.isSpectator() || living == directVictim) continue;
                double dist = living.position().add(0, living.getBbHeight() * 0.5, 0).distanceTo(center);
                if (dist > splashRadius) continue;
                float falloff = (float) Mth.clamp(1.0 - (dist / splashRadius), 0.15, 1.0);
                MatchStatsTracker.tagHitContext(living.getUUID(), "M99-HE", false, false, now);
                living.hurt(level.damageSources().explosion(shooter, shooter), splashMax * falloff);
            }
        }
    }

    private static void applyFallbackBreach(
            ServerLevel level,
            Vec3 center,
            double breachRadius,
            float pen,
            ServerPlayer owner
    ) {
        int r = Mth.ceil(breachRadius + 0.5);
        BlockPos origin = BlockPos.containing(center);
        BlockHealthData healthData = BlockHealthData.get(level);
        FoamData foamData = FoamData.get(level);
        boolean dropBlocks = BreachConfig.DROP_BLOCKS.get();

        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos pos = origin.offset(dx, dy, dz);
                    if (Vec3.atCenterOf(pos).distanceTo(center) > breachRadius) continue;

                    BlockState state = level.getBlockState(pos);
                    if (state.isAir() || state.getDestroySpeed(level, pos) < 0f) continue;
                    if (ReinforcementManager.isValidReinforcedBlock(level, pos)
                            || MiraData.get(level).isMiraBlock(pos)
                            || ShieldData.get(level).isShieldBlock(pos)) {
                        continue;
                    }

                    boolean isFoam = foamData.isFoamBlock(pos);
                    BreachConfig.BlockSpec spec = BreachConfig.getBlockSpec(state);
                    if (spec == null && isFoam) spec = FoamManager.getFoamSpec();
                    if (spec == null || pen < spec.hardness()) continue;

                    ResetData.recordOriginal(level, pos);
                    healthData.remove(pos);
                    if (isFoam) foamData.removeFoamBlock(pos);
                    level.destroyBlockProgress(pos.hashCode(), pos, -1);
                    level.destroyBlock(pos, !isFoam && dropBlocks, owner);
                    level.sendParticles(
                            new BlockParticleOption(ParticleTypes.BLOCK, state),
                            pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                            8, 0.25, 0.25, 0.25, 0.16
                    );
                }
            }
        }
    }

    private static void spawnTracerParticles(ServerLevel level, Vec3 start, Vec3 end) {
        double dist = start.distanceTo(end);
        int steps = Math.min(48, Math.max(4, (int) (dist * 1.4)));
        Vec3 step = end.subtract(start).scale(1.0 / steps);
        for (int i = 1; i < steps; i++) {
            Vec3 p = start.add(step.scale(i));
            level.sendParticles(TRACER_SMOKE, p.x, p.y, p.z, 1, 0.01, 0.01, 0.01, 0.0);
        }
    }

    private static void tryStartReload(ServerPlayer player, ItemStack stack) {
        UUID id = player.getUUID();
        if (ACTIVE_RELOADS.containsKey(id)) return;

        int maxMag = getMaxMag();
        int loaded = BreachSniperItem.getLoadedAmmo(stack);
        if (loaded >= maxMag) return;

        if (countReserveShells(player) <= 0) {
            player.displayClientMessage(Component.translatable("msg.breachable.sniper_no_ammo"), true);
            return;
        }

        // Exit ADS while cycling the bolt
        if (player.isUsingItem() && player.getUseItem().is(Breachable.BREACH_SNIPER_ITEM.get())) {
            player.stopUsingItem();
        }

        int durTicks = Math.max(5, Wave8Config.SNIPER_RELOAD_TICKS.get());
        long now = player.serverLevel().getServer().getTickCount();
        ACTIVE_RELOADS.put(id, new ActiveReload(player.getInventory().selected, now, now + durTicks));

        // Metallic bolt-open sound
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.PLAYERS, 0.65f, 1.45f);
        PacketDistributor.sendToPlayer(player, BreachSniperStatePayload.simple("RELOAD_START", durTicks * 50, false));
        if (Wave8Config.LEAN_CANCEL_ON_RELOAD.get()) {
            LeanManager.setLeanForPlayer(player, 0);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (ACTIVE_RELOADS.isEmpty()) return;
        long now = event.getServer().getTickCount();
        Iterator<Map.Entry<UUID, ActiveReload>> it = ACTIVE_RELOADS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, ActiveReload> entry = it.next();
            UUID id = entry.getKey();
            ActiveReload rel = entry.getValue();
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(id);
            if (player == null || !player.isAlive() || player.isSpectator()) {
                it.remove();
                continue;
            }
            ItemStack main = player.getMainHandItem();
            if (player.getInventory().selected != rel.slot || !(main.getItem() instanceof BreachSniperItem)) {
                it.remove();
                PacketDistributor.sendToPlayer(player, BreachSniperStatePayload.simple("RELOAD_CANCEL", 0, false));
                continue;
            }

            long total = Math.max(1L, rel.completeTick - rel.startTick);
            long elapsed = now - rel.startTick;
            // Mid-reload shell insertion click
            if (elapsed == total / 2) {
                player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.CROSSBOW_LOADING_MIDDLE.value(), SoundSource.PLAYERS, 0.7f, 0.85f);
            }

            if (now >= rel.completeTick) {
                it.remove();
                int maxMag = getMaxMag();
                int cur = BreachSniperItem.getLoadedAmmo(main);
                int need = Math.max(0, maxMag - cur);
                int loadedNow = consumeReserveShells(player, need);
                BreachSniperItem.setLoadedAmmo(main, cur + loadedNow);
                player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.PLAYERS, 0.75f, 1.35f);
                PacketDistributor.sendToPlayer(player, BreachSniperStatePayload.simple("RELOAD_END", 0, false));
            }
        }
    }
}
