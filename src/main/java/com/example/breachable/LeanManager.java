package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import java.lang.reflect.Method;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server & shared authority for R6-style Q/E tactical leaning:
 * - Tracks per-player lean target (-1 = Left, 0 = Center, +1 = Right) and smoothed lean fraction
 * - Computes wall-safe lateral peek + eye drop offset using RAW unleaned eye coords (100% recursion-safe for Entity.getEyePosition mixin)
 * - Shifts the player's collision/hit AABB toward the leaned torso & head for accurate corner hits
 * - Shifts fired TaCZ bullets if they spawned at the raw unleaned center (zero double-shift when TaCZ already reads getEyePosition)
 */
public final class LeanManager {
    private static final Map<UUID, Integer> TARGET_LEAN = new HashMap<>();
    private static final Map<UUID, Float> SERVER_LEAN = new HashMap<>();
    private static final Set<UUID> SHIFTED_SERVER_BOX = new HashSet<>();
    private static final ThreadLocal<Integer> RAW_EYE_DEPTH = ThreadLocal.withInitial(() -> 0);
    private static volatile boolean taczReloadReflectInit = false;
    private static Method mOpFromLiving;
    private static Method mOpGetSynReloadState;
    private static Method mReloadStateGetType;
    private static Method mStateTypeIsReloading;
    private static Method mGunReloadEventGetEntity;

    private static void ensureTaczReloadReflect() {
        if (taczReloadReflectInit) return;
        taczReloadReflectInit = true;
        try {
            Class<?> opCls = Class.forName("com.tacz.guns.api.entity.IGunOperator");
            mOpFromLiving = opCls.getMethod("fromLivingEntity", LivingEntity.class);
            mOpGetSynReloadState = opCls.getMethod("getSynReloadState");
            Class<?> rsCls = Class.forName("com.tacz.guns.api.entity.ReloadState");
            mReloadStateGetType = rsCls.getMethod("getStateType");
            Class<?> stCls = Class.forName("com.tacz.guns.api.entity.ReloadState$StateType");
            mStateTypeIsReloading = stCls.getMethod("isReloading");
        } catch (Throwable ignored) {}
    }

    /** Returns true if the entity is currently reloading a TaCZ weapon (safe on both client & dedicated server). */
    public static boolean isEntityReloadingTacz(LivingEntity entity) {
        ensureTaczReloadReflect();
        if (mOpFromLiving == null || mOpGetSynReloadState == null || mReloadStateGetType == null || mStateTypeIsReloading == null) {
            return false;
        }
        try {
            Object op = mOpFromLiving.invoke(null, entity);
            if (op == null) return false;
            Object rs = mOpGetSynReloadState.invoke(op);
            if (rs == null) return false;
            Object st = mReloadStateGetType.invoke(rs);
            if (st == null) return false;
            return Boolean.TRUE.equals(mStateTypeIsReloading.invoke(st));
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Server-safe reload check covering TaCZ guns and Breach Sniper. */
    public static boolean isPlayerReloadingServer(ServerPlayer player) {
        return BreachSniperManager.isReloading(player.getUUID()) || isEntityReloadingTacz(player);
    }

    /** Hooks TaCZ GunReloadEvent so leaning cancels the exact instant a reload begins on the server. */
    @SuppressWarnings("unchecked")
    public static void registerTaczReloadCancelHook() {
        try {
            Class<?> rawClass = Class.forName("com.tacz.guns.api.event.common.GunReloadEvent");
            if (!Event.class.isAssignableFrom(rawClass)) return;
            mGunReloadEventGetEntity = rawClass.getMethod("getEntity");
            Class<? extends Event> eventClass = (Class<? extends Event>) rawClass;
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, eventClass, LeanManager::onTaczGunReload);
        } catch (Throwable ignored) {}
    }

    private static void onTaczGunReload(Event event) {
        if (!Wave8Config.LEAN_ENABLED.get() || !Wave8Config.LEAN_CANCEL_ON_RELOAD.get()) return;
        if (mGunReloadEventGetEntity == null) return;
        try {
            Object ent = mGunReloadEventGetEntity.invoke(event);
            if (ent instanceof ServerPlayer sp) {
                setLeanForPlayer(sp, 0);
            }
        } catch (Throwable ignored) {}
    }

    public static void enterRawEyeCheck() {
        RAW_EYE_DEPTH.set(RAW_EYE_DEPTH.get() + 1);
    }

    public static void exitRawEyeCheck() {
        int cur = RAW_EYE_DEPTH.get();
        if (cur <= 1) {
            RAW_EYE_DEPTH.remove();
        } else {
            RAW_EYE_DEPTH.set(cur - 1);
        }
    }

    public static boolean isRawEyeCheckActive() {
        return RAW_EYE_DEPTH.get() > 0;
    }

    private LeanManager() {}

    public static void clearAll() {
        TARGET_LEAN.clear();
        SERVER_LEAN.clear();
        SHIFTED_SERVER_BOX.clear();
    }

    public static int getTargetLean(UUID id) {
        return TARGET_LEAN.getOrDefault(id, 0);
    }

    public static float getServerLean(UUID id) {
        return SERVER_LEAN.getOrDefault(id, 0.0f);
    }

    /** Returns the active smoothed lean fraction for a player on either client or server (dedicated-server safe). */
    public static float getActiveLeanFraction(Player player) {
        if (player.level().isClientSide()) {
            return LeanClientState.getSmoothed(player.getUUID());
        }
        return getServerLean(player.getUUID());
    }

    /** Used by LeanEyePositionMixin (both client & server). Never calls player.getEyePosition()! */
    public static Vec3 getActiveLeanOffset(Player player, float partialTick) {
        if (!Wave8Config.LEAN_ENABLED.get()) return Vec3.ZERO;
        if (!player.isAlive() || player.isSpectator() || player.isSleeping() || player.isPassenger()) {
            return Vec3.ZERO;
        }
        float lean = getActiveLeanFraction(player);
        if (Math.abs(lean) < 0.002f) return Vec3.ZERO;
        float yaw = Mth.lerp(partialTick, player.yRotO, player.getYRot());
        return computeSafeLeanOffset(player, yaw, lean, partialTick);
    }

    public static void handleLeanAction(ServerPlayer player, LeanActionPayload payload) {
        if (!Wave8Config.LEAN_ENABLED.get()) {
            setLeanForPlayer(player, 0);
            return;
        }
        int wanted = Mth.clamp(payload.targetLean(), -1, 1);
        if (!player.isAlive() || player.isSpectator() || player.isSleeping() || player.isPassenger()) {
            wanted = 0;
        }
        if (wanted != 0 && Wave8Config.LEAN_CANCEL_ON_SPRINT.get() && player.isSprinting()) {
            wanted = 0;
        }
        if (wanted != 0 && Wave8Config.LEAN_CANCEL_ON_RELOAD.get() && isPlayerReloadingServer(player)) {
            wanted = 0;
        }
        setLeanForPlayer(player, wanted);
    }

    public static void setLeanForPlayer(ServerPlayer player, int wanted) {
        UUID id = player.getUUID();
        int prev = TARGET_LEAN.getOrDefault(id, 0);
        if (wanted == 0) {
            TARGET_LEAN.remove(id);
        } else {
            TARGET_LEAN.put(id, wanted);
        }
        if (prev != wanted) {
            PacketDistributor.sendToAllPlayers(LeanSyncPayload.single(id, wanted));
        }
    }

    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        List<LeanSyncPayload.Entry> active = new ArrayList<>();
        for (Map.Entry<UUID, Integer> e : TARGET_LEAN.entrySet()) {
            if (e.getValue() != 0) {
                active.add(new LeanSyncPayload.Entry(e.getKey(), e.getValue()));
            }
        }
        PacketDistributor.sendToPlayer(player, new LeanSyncPayload(true, active));
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        boolean had = TARGET_LEAN.remove(id) != null;
        SERVER_LEAN.remove(id);
        SHIFTED_SERVER_BOX.remove(id);
        if (had) {
            PacketDistributor.sendToAllPlayers(LeanSyncPayload.single(id, 0));
        }
    }

    public static void onPlayerDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            setLeanForPlayer(player, 0);
            SERVER_LEAN.remove(player.getUUID());
            restoreBaseBoundingBox(player);
            SHIFTED_SERVER_BOX.remove(player.getUUID());
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.LEAN_ENABLED.get()) {
            if (!TARGET_LEAN.isEmpty() || !SERVER_LEAN.isEmpty()) {
                TARGET_LEAN.clear();
                SERVER_LEAN.clear();
                for (ServerPlayer sp : event.getServer().getPlayerList().getPlayers()) {
                    if (SHIFTED_SERVER_BOX.remove(sp.getUUID())) {
                        restoreBaseBoundingBox(sp);
                    }
                }
                PacketDistributor.sendToAllPlayers(new LeanSyncPayload(true, List.of()));
            }
            return;
        }

        float speed = Wave8Config.LEAN_SPEED.get().floatValue();
        float alpha = 1.0f - (float) Math.exp(-Math.max(1.0f, speed) * 0.05f);
        boolean cancelSprint = Wave8Config.LEAN_CANCEL_ON_SPRINT.get();
        boolean cancelReload = Wave8Config.LEAN_CANCEL_ON_RELOAD.get();

        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            UUID id = player.getUUID();
            int target = TARGET_LEAN.getOrDefault(id, 0);
            if (target != 0 && (!player.isAlive() || player.isSpectator() || player.isSleeping() || player.isPassenger()
                    || (cancelSprint && player.isSprinting())
                    || (cancelReload && isPlayerReloadingServer(player)))) {
                setLeanForPlayer(player, 0);
                target = 0;
            }
            float cur = SERVER_LEAN.getOrDefault(id, 0.0f);
            if (target != 0 || Math.abs(cur) > 0.003f) {
                float next = Mth.lerp(alpha, cur, target);
                if (Math.abs(next - target) < 0.004f) next = target;
                if (next == 0.0f) {
                    SERVER_LEAN.remove(id);
                } else {
                    SERVER_LEAN.put(id, next);
                }
            }
        }
    }

    /** Keeps the server-side player hit AABB aligned with their leaning torso & head after movement. */
    public static void onPlayerTickPost(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.level().isClientSide()) return;
        UUID id = player.getUUID();
        float lean = SERVER_LEAN.getOrDefault(id, 0.0f);

        if (!Wave8Config.LEAN_ENABLED.get() || Wave8Config.DYN_HITBOX_ENABLED.get() || !Wave8Config.LEAN_SHIFT_HITBOX.get()
                || Math.abs(lean) < 0.01f || !player.isAlive() || player.isSpectator()
                || player.isSleeping() || player.isPassenger()) {
            if (SHIFTED_SERVER_BOX.remove(id)) {
                restoreBaseBoundingBox(player);
            }
            return;
        }

        if (applyLeaningBoundingBox(player, lean)) {
            SHIFTED_SERVER_BOX.add(id);
        } else if (SHIFTED_SERVER_BOX.remove(id)) {
            restoreBaseBoundingBox(player);
        }
    }

    /**
     * Shifts newly fired TaCZ / firearm projectiles to the leaning shooter's wall-safe peek eye position
     * ONLY if the bullet spawned at the raw unleaned player center (prevents double-shift when getEyePosition() was already used).
     */
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (!Wave8Config.LEAN_ENABLED.get() || !Wave8Config.LEAN_SHIFT_PROJECTILES.get()) return;
        Entity ent = event.getEntity();
        if (!(ent instanceof Projectile proj)) return;
        if (!(proj.getOwner() instanceof ServerPlayer shooter)) return;

        float lean = getServerLean(shooter.getUUID());
        if (Math.abs(lean) < 0.05f) return;

        String clsName = ent.getClass().getName();
        boolean isGunBullet = clsName.startsWith("com.tacz.")
                || clsName.contains("superbwarfare")
                || clsName.toLowerCase().contains("bullet");
        if (!isGunBullet) return;

        Vec3 offset = computeSafeLeanOffset(shooter, shooter.getYRot(), lean, 1.0f);
        double offLen = Math.hypot(offset.x, offset.z);
        if (offLen < 0.02) return;

        // Check if projectile spawned near raw player center (unshifted) vs already near leaned eye
        double distToRaw = Math.hypot(proj.getX() - shooter.getX(), proj.getZ() - shooter.getZ());
        double distToLeaned = Math.hypot(proj.getX() - (shooter.getX() + offset.x), proj.getZ() - (shooter.getZ() + offset.z));
        if (distToRaw < distToLeaned && distToRaw < 0.25) {
            proj.setPos(proj.getX() + offset.x, proj.getY() + offset.y, proj.getZ() + offset.z);
        }
    }

    /** Returns the player's leaned eye position cleanly (already handled by LeanEyePositionMixin when active). */
    public static Vec3 getLeanedEyePosition(LivingEntity entity) {
        return entity.getEyePosition();
    }

    public static void restoreBaseBoundingBox(Player player) {
        AABB base = player.getDimensions(player.getPose()).makeBoundingBox(player.position());
        player.setBoundingBox(base);
    }

    /**
     * Shifts the player's 0.6-wide AABB laterally toward the leaned upper body & head (capped <= 0.28 blocks
     * so planted feet stay inside the box and the player never slips off edges), verified collision-free.
     */
    public static boolean applyLeaningBoundingBox(Player player, float leanFrac) {
        Vec3 offset = computeSafeLeanOffset(player, player.getYRot(), leanFrac, 1.0f);
        double horizLen = Math.hypot(offset.x, offset.z);
        if (horizLen < 0.005) return false;

        double desiredShift = Math.min(0.28, horizLen * 0.68);
        double scale = desiredShift / horizLen;
        double sx = offset.x * scale;
        double sz = offset.z * scale;
        double headDrop = Math.min(0.18, Math.abs(offset.y));

        AABB base = player.getDimensions(player.getPose()).makeBoundingBox(player.position());
        Level level = player.level();

        for (int step = 4; step >= 1; step--) {
            double f = step / 4.0;
            AABB cand = new AABB(
                    base.minX + sx * f,
                    base.minY,
                    base.minZ + sz * f,
                    base.maxX + sx * f,
                    Math.max(base.minY + 0.5, base.maxY - headDrop * f),
                    base.maxZ + sz * f
            );
            if (level.noCollision(player, cand)) {
                player.setBoundingBox(cand);
                return true;
            }
        }
        return false;
    }

    public static Vec3 computeSafeLeanOffset(LivingEntity entity, float leanFrac) {
        return computeSafeLeanOffset(entity, entity.getYRot(), leanFrac, 1.0f);
    }

    public static Vec3 computeSafeLeanOffset(LivingEntity entity, float yawDeg, float leanFrac) {
        return computeSafeLeanOffset(entity, yawDeg, leanFrac, 1.0f);
    }

    /**
     * Computes the horizontal lateral + vertical drop offset for a given lean fraction (-1 = Left, +1 = Right),
     * using RAW unleaned eye coordinates (no call to entity.getEyePosition()) to stay 100% recursion-safe!
     */
    public static Vec3 computeSafeLeanOffset(LivingEntity entity, float yawDeg, float leanFrac, float partialTick) {
        if (Math.abs(leanFrac) < 0.001f) return Vec3.ZERO;
        // Raw unleaned eye position (safe inside Entity.getEyePosition() mixin!)
        double rawX = Mth.lerp(partialTick, entity.xo, entity.getX());
        double rawY = Mth.lerp(partialTick, entity.yo, entity.getY()) + entity.getEyeHeight();
        double rawZ = Mth.lerp(partialTick, entity.zo, entity.getZ());
        return computeSafeLeanOffsetFromOrigin(entity, yawDeg, leanFrac, new Vec3(rawX, rawY, rawZ));
    }

    /**
     * Exact anti-clipping lean offset solver anchored at an explicit originPos (Camera.getPosition() on client,
     * raw eye on server):
     * - Clips 5 frustum rays against ALL THREE shapes (COLLIDER, OUTLINE, VISUAL) so Chisels & Bits barricades
     *   (whose VISUAL shape is empty) are always caught.
     * - Evaluates exact 3D Euclidean distance to all nearby full walls & thin/chiseled shapes in fine 0.03-block steps.
     * - Enforces >= 0.44-block clearance from thin/barricade/chiseled surfaces (blocking any lean toward or parallel
     *   to a barricade when flush against it) while keeping full corner peeking around open solid doorframes.
     */
    public static Vec3 computeSafeLeanOffsetFromOrigin(LivingEntity entity, float yawDeg, float leanFrac, Vec3 originPos) {
        if (Math.abs(leanFrac) < 0.001f) return Vec3.ZERO;
        Level level = entity.level();
        double maxOffset = Wave8Config.LEAN_MAX_OFFSET_BLOCKS.get();
        double headDrop = Wave8Config.LEAN_HEAD_DROP_BLOCKS.get();

        // Minecraft right-hand horizontal unit vector:
        // yaw=0 (+Z South) -> right=(-1, 0, 0) West; yaw=90 (-X West) -> right=(0, 0, -1) North
        double yawRad = Math.toRadians(yawDeg);
        double rightX = -Math.cos(yawRad);
        double rightZ = -Math.sin(yawRad);

        double dx = rightX * (leanFrac * maxOffset);
        double dy = -Math.abs(leanFrac) * headDrop;
        double dz = rightZ * (leanFrac * maxOffset);
        Vec3 desired = new Vec3(dx, dy, dz);
        double dist = desired.length();
        if (dist < 0.001) return Vec3.ZERO;

        Vec3 target = originPos.add(desired);

        // 1. Collect exact nearby world-space AABBs (split into full solid blocks vs thin/chiseled/barricade blocks)
        List<AABB> fullBoxes = new ArrayList<>();
        List<AABB> thinBoxes = new ArrayList<>();
        collectNearbyBlockBoxes(level, originPos, target, 0.58, fullBoxes, thinBoxes);

        double rawFullDist = minDistToBoxes(originPos, fullBoxes);
        double rawThinDist = minDistToBoxes(originPos, thinBoxes);

        // Required clearance from full solid walls: 0.295 (or baseline - 0.002 if already flush at 0.30, never below 0.285)
        double reqFullDist = rawFullDist < 0.302 ? Math.max(0.285, rawFullDist - 0.002) : 0.295;

        // 2. Fine 0.025-block forward sweep WITH smooth tangent wall-sliding along full solid blocks!
        //    - Eliminates the jarring 1-frame snap when rotating your camera while standing flush against a block.
        //    - Keeps STRICT >= 0.44 clearance on thin/Chisel barricades (zero sliding, zero Matrix-peeking!).
        int steps = Math.max(1, (int) Math.ceil(dist / 0.025));
        double stepX = dx / steps;
        double stepY = dy / steps;
        double stepZ = dz / steps;

        Vec3 curPos = originPos;
        double curThinDist = rawThinDist;

        for (int s = 0; s < steps; s++) {
            Vec3 fullCand = curPos.add(stepX, stepY, stepZ);
            if (isValidLeanStep(level, entity, curPos, fullCand, fullBoxes, thinBoxes, reqFullDist, curThinDist)) {
                curPos = fullCand;
                curThinDist = minDistToBoxes(curPos, thinBoxes);
                continue;
            }

            // Smooth tangent wall-slide along X or Z ONLY when clear of thin/Chisel barricades
            boolean slid = false;
            if (curThinDist >= 0.44 - 1.0E-5) {
                boolean tryZFirst = Math.abs(stepZ) > Math.abs(stepX);
                for (int pass = 0; pass < 2; pass++) {
                    boolean slideZ = (pass == 0) == tryZFirst;
                    double tx = slideZ ? 0.0 : stepX;
                    double tz = slideZ ? stepZ : 0.0;
                    if (Math.abs(tx) + Math.abs(tz) < 1.0E-5) continue;

                    Vec3 slideCand = curPos.add(tx, stepY, tz);
                    if (isValidLeanStep(level, entity, curPos, slideCand, fullBoxes, thinBoxes, reqFullDist, curThinDist)) {
                        curPos = slideCand;
                        curThinDist = minDistToBoxes(curPos, thinBoxes);
                        slid = true;
                        break;
                    }
                }
            }
            if (!slid) {
                break;
            }
        }

        double outX = curPos.x - originPos.x;
        double outZ = curPos.z - originPos.z;
        double actualHoriz = Math.hypot(outX, outZ);
        if (actualHoriz < 0.003) {
            return Vec3.ZERO;
        }
        double desiredHoriz = Math.hypot(dx, dz);
        double horizFrac = Math.min(1.0, actualHoriz / Math.max(1.0E-5, desiredHoriz));
        double outY = dy * horizFrac;

        // Re-verify vertical drop adjustment stays collision-free
        Vec3 finalPos = originPos.add(outX, outY, outZ);
        if (!isEyeBoxFree(level, entity, finalPos)) {
            outY = curPos.y - originPos.y;
        }
        return new Vec3(outX, outY, outZ);
    }

    private static boolean isValidLeanStep(
            Level level, LivingEntity entity, Vec3 from, Vec3 to,
            List<AABB> fullBoxes, List<AABB> thinBoxes,
            double reqFullDist, double prevThinDist
    ) {
        if (hitsAnySurface(level, entity, from, to)) {
            return false;
        }
        if (!isEyeBoxFree(level, entity, to)) {
            return false;
        }
        if (minDistToBoxes(to, fullBoxes) < reqFullDist - 1.0E-5) {
            return false;
        }
        double cThin = minDistToBoxes(to, thinBoxes);
        if (cThin < 0.44 - 1.0E-5 && cThin <= prevThinDist + 0.004) {
            return false;
        }
        return true;
    }

    /** Hard safety verification for smoothed client camera positions so smoothing can NEVER clip a wall or barricade. */
    public static boolean isLeanCameraPointSafe(LivingEntity entity, Vec3 originPos, Vec3 candidatePos) {
        Level level = entity.level();
        if (hitsAnySurface(level, entity, originPos, candidatePos)) {
            return false;
        }
        if (!isEyeBoxFree(level, entity, candidatePos)) {
            return false;
        }
        List<AABB> fullBoxes = new ArrayList<>();
        List<AABB> thinBoxes = new ArrayList<>();
        collectNearbyBlockBoxes(level, originPos, candidatePos, 0.55, fullBoxes, thinBoxes);

        double rawFull = minDistToBoxes(originPos, fullBoxes);
        double reqFull = rawFull < 0.302 ? Math.max(0.285, rawFull - 0.002) : 0.295;
        if (minDistToBoxes(candidatePos, fullBoxes) < reqFull - 1.0E-5) {
            return false;
        }
        double rawThin = minDistToBoxes(originPos, thinBoxes);
        double candThin = minDistToBoxes(candidatePos, thinBoxes);
        if (candThin < 0.44 - 1.0E-5 && candThin <= rawThin + 0.002) {
            return false;
        }
        return true;
    }

    private static boolean hitsAnySurface(Level level, LivingEntity entity, Vec3 from, Vec3 to) {
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity)).getType() != HitResult.Type.MISS
                || level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, entity)).getType() != HitResult.Type.MISS
                || level.clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, entity)).getType() != HitResult.Type.MISS;
    }

    private static void collectNearbyBlockBoxes(
            Level level, Vec3 a, Vec3 b, double pad,
            List<AABB> fullBoxes, List<AABB> thinBoxes
    ) {
        int minX = Mth.floor(Math.min(a.x, b.x) - pad);
        int maxX = Mth.floor(Math.max(a.x, b.x) + pad);
        int minY = Mth.floor(Math.min(a.y, b.y) - pad);
        int maxY = Mth.floor(Math.max(a.y, b.y) + pad);
        int minZ = Mth.floor(Math.min(a.z, b.z) - pad);
        int maxZ = Mth.floor(Math.max(a.z, b.z) + pad);

        BlockPos.MutableBlockPos mpos = new BlockPos.MutableBlockPos();
        for (int bx = minX; bx <= maxX; bx++) {
            for (int by = minY; by <= maxY; by++) {
                for (int bz = minZ; bz <= maxZ; bz++) {
                    mpos.set(bx, by, bz);
                    BlockState state = level.getBlockState(mpos);
                    if (state.isAir()) continue;

                    VoxelShape colShape = state.getCollisionShape(level, mpos);
                    boolean isChiseled = "chiselsandbits".equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace());
                    if (colShape.isEmpty() && !isChiseled) continue;

                    boolean isFull = !isChiseled && state.isCollisionShapeFullBlock(level, mpos);
                    if (isFull) {
                        fullBoxes.add(new AABB(bx, by, bz, bx + 1.0, by + 1.0, bz + 1.0));
                        continue;
                    }

                    // Thin / non-full / Chisel barricade block -> use exact OUTLINE shape (fallback COLLIDER)
                    VoxelShape shape = state.getShape(level, mpos);
                    if (shape.isEmpty()) shape = colShape;
                    if (shape.isEmpty()) continue;

                    List<AABB> parts = shape.toAabbs();
                    if (parts.size() <= 48) {
                        for (AABB box : parts) {
                            thinBoxes.add(box.move(bx, by, bz));
                        }
                    } else {
                        thinBoxes.add(shape.bounds().move(bx, by, bz));
                    }
                }
            }
        }
    }

    private static double minDistToBoxes(Vec3 p, List<AABB> boxes) {
        double minSq = Double.MAX_VALUE;
        for (AABB box : boxes) {
            double dx = 0.0;
            if (p.x < box.minX) dx = box.minX - p.x;
            else if (p.x > box.maxX) dx = p.x - box.maxX;

            double dy = 0.0;
            if (p.y < box.minY) dy = box.minY - p.y;
            else if (p.y > box.maxY) dy = p.y - box.maxY;

            double dz = 0.0;
            if (p.z < box.minZ) dz = box.minZ - p.z;
            else if (p.z > box.maxZ) dz = p.z - box.maxZ;

            double dSq = dx * dx + dy * dy + dz * dz;
            if (dSq < minSq) minSq = dSq;
        }
        return minSq == Double.MAX_VALUE ? 999.0 : Math.sqrt(minSq);
    }

    private static boolean isEyeBoxFree(Level level, LivingEntity entity, Vec3 eyeCenter) {
        AABB eyeBox = AABB.ofSize(eyeCenter, 0.58, 0.24, 0.58);
        return level.noCollision(entity, eyeBox);
    }
}
