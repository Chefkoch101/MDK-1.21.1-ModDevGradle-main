package com.example.breachable;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Accurate per-pose 7-limb dynamic player hitbox system (Standing, Crouching, TaCZ Prone/SWIMMING, and Q/E Leaning).
 * - Leaves Vanilla's collision AABB untouched at the player's feet (zero ledge slow-fall or hitbox tweaking!).
 * - When MedSystem is installed: transforms MedSystem's 7 limb hitboxes via MedSystemLimbHitboxMixin and reads
 *   those exact same 7 boxes for TaCZ & Breach Sniper raycasts (100% 1:1 parity!).
 * - When MedSystem is NOT installed: computes the exact same 7 limb hitboxes natively in pure Java so leaning,
 *   prone headshots, and leg/arm shots work identically standalone.
 */
public final class DynamicHitboxManager {
    public record LimbBox(String code, AABB box, boolean isHead) {}
    public record LimbRayHit(String limbCode, Vec3 hitPos, boolean headshot) {}

    private static final double LEAN_MAX_ANGLE_RAD = Math.toRadians(22.0);
    private static final double STANDING_WAIST_Y = 0.704;
    private static final double CROUCHING_WAIST_Y = 0.52;
    private static final double PRONE_WAIST_FWD = -0.296;

    private DynamicHitboxManager() {}

    public static boolean isEnabled() {
        return Wave8Config.DYN_HITBOX_ENABLED.get();
    }

    public static boolean isTaczRaycastEnabled() {
        return Wave8Config.DYN_HITBOX_ENABLED.get() && Wave8Config.DYN_HITBOX_FIX_TACZ.get();
    }

    /**
     * Computes the player's wall-safe visual lean fraction (-1 = full Left, +1 = full Right),
     * matching LeanClientController.applyUpperBodyModelLean() identically on both Client and Server.
     */
    public static float computeEffectiveLean(Player player) {
        if (!Wave8Config.LEAN_ENABLED.get()) return 0.0f;
        if (!player.isAlive() || player.isSpectator() || player.isSleeping() || player.isPassenger()) {
            return 0.0f;
        }
        float lean = LeanManager.getActiveLeanFraction(player);
        if (Math.abs(lean) < 0.005f) return 0.0f;

        Vec3 offset = LeanManager.computeSafeLeanOffset(player, player.getYRot(), lean, 1.0f);
        double maxOff = Math.max(0.05, Wave8Config.LEAN_MAX_OFFSET_BLOCKS.get());
        double actualHoriz = Math.hypot(offset.x, offset.z);
        float wallScale = Mth.clamp((float) (actualHoriz / (Math.abs(lean) * maxOff)), 0.0f, 1.0f);
        float eff = lean * wallScale;
        return Math.abs(eff) < 0.005f ? 0.0f : eff;
    }

    /**
     * Transforms a single entity-local limb center (relative to player.position()) to match:
     * 1. TaCZ Prone (Pose.SWIMMING): lifts MedSystem's low Y=0.10 boxes up to the true rendered height Y=0.30
     *    and bends upper body sideways if leaning while prone.
     * 2. Standing / Crouching Q/E Leaning: rotates ONLY upper-body limbs (above waistY) around the waist pivot
     *    along player.yBodyRot while keeping both legs firmly planted on the ground.
     */
    public static Vec3 transformLocalCenter(Player player, Vec3 localCenter, boolean applyProneYLift) {
        boolean isProne = player.getPose() == Pose.SWIMMING;
        boolean isCrouching = player.getPose() == Pose.CROUCHING;
        float effLean = computeEffectiveLean(player);

        double lx = localCenter.x;
        double ly = localCenter.y;
        double lz = localCenter.z;

        double yawRad = Math.toRadians(player.yBodyRot);
        double fwdX = -Math.sin(yawRad);
        double fwdZ =  Math.cos(yawRad);
        double rightX = -Math.cos(yawRad);
        double rightZ = -Math.sin(yawRad);

        double localRight = lx * rightX + lz * rightZ;
        double localFwd   = lx * fwdX   + lz * fwdZ;

        if (isProne) {
            double ny = applyProneYLift ? (ly + Wave8Config.DYN_HITBOX_PRONE_Y_OFFSET.get()) : ly;
            if (Math.abs(effLean) > 0.005f && localFwd > -0.28) {
                double theta = effLean * LEAN_MAX_ANGLE_RAD;
                double c = Math.cos(theta);
                double s = Math.sin(theta);
                double df = localFwd - PRONE_WAIST_FWD;
                double nr = localRight * c + df * s;
                double nf = PRONE_WAIST_FWD - localRight * s + df * c;
                return new Vec3(nr * rightX + nf * fwdX, ny, nr * rightZ + nf * fwdZ);
            }
            return new Vec3(lx, ny, lz);
        }

        double waistY = isCrouching ? CROUCHING_WAIST_Y : STANDING_WAIST_Y;
        if (Math.abs(effLean) > 0.005f && ly > waistY) {
            double theta = effLean * LEAN_MAX_ANGLE_RAD;
            double c = Math.cos(theta);
            double s = Math.sin(theta);
            double dy = ly - waistY;
            double nr = localRight * c + dy * s;
            double ny = waistY - localRight * s + dy * c;
            return new Vec3(nr * rightX + localFwd * fwdX, ny, nr * rightZ + localFwd * fwdZ);
        }
        return localCenter;
    }

    /**
     * Called directly from MedSystemLimbHitboxMixin at the return of LimbHitboxDefinition.getWithTransforms(LivingEntity).
     * Applies prone Y-alignment and upper-body Q/E lean pivot to MedSystem's PositionedAABB.
     */
    @Nullable
    public static Object transformMedSystemLimbBox(LivingEntity entity, Object positionedAabb) {
        if (!(entity instanceof Player player)) return positionedAabb;
        if (!Wave8Config.DYN_HITBOX_ENABLED.get() || !Wave8Config.DYN_HITBOX_SYNC_MEDSYSTEM.get()) {
            return positionedAabb;
        }
        if (!player.isAlive() || player.isSpectator() || player.isSleeping() || player.isPassenger()) {
            return positionedAabb;
        }
        if (MedSystemCompat.isUnconscious(player)) {
            return positionedAabb;
        }

        boolean isProne = player.getPose() == Pose.SWIMMING;
        float effLean = computeEffectiveLean(player);
        if (!isProne && Math.abs(effLean) < 0.005f) {
            return positionedAabb;
        }

        Vec3 origCenter = MedSystemCompat.readPositionedAabbCenter(positionedAabb);
        if (origCenter == null) return positionedAabb;

        // Only lift prone boxes if they are down near MedSystem's default laying height (y < 0.22)
        boolean applyLift = isProne && origCenter.y < 0.22;
        Vec3 newCenter = transformLocalCenter(player, origCenter, applyLift);

        double dx = newCenter.x - origCenter.x;
        double dy = newCenter.y - origCenter.y;
        double dz = newCenter.z - origCenter.z;
        if ((dx * dx + dy * dy + dz * dz) < 1.0E-7) {
            return positionedAabb;
        }

        Object moved = MedSystemCompat.movePositionedAabb(positionedAabb, dx, dy, dz);
        return moved != null ? moved : positionedAabb;
    }

    /**
     * Computes the 7 entity-local limb hitboxes natively (used when MedSystem is NOT installed,
     * and for standalone F3+B rendering). Exact PlayerRenderer geometry for Standing, Crouching,
     * Prone (Pose.SWIMMING), and Q/E Leaning.
     */
    public static List<LimbBox> computeNativeLocalLimbBoxes(Player player) {
        List<LimbBox> out = new ArrayList<>(7);
        Pose pose = player.getPose();
        double bodyYawRad = Math.toRadians(player.yBodyRot);
        double headYawRad = Math.toRadians(player.getYHeadRot());

        if (pose == Pose.SWIMMING) {
            // Flat prone geometry matching Vanilla PlayerRenderer (center Y = 0.30, head at +0.66 forward, legs at -0.58 back)
            double y = 0.10 + Wave8Config.DYN_HITBOX_PRONE_Y_OFFSET.get();
            addLocalLimb(out, player, "head",       0.00, y,  0.68, 0.25, 0.22, bodyYawRad, true);
            addLocalLimb(out, player, "body",       0.00, y,  0.26, 0.26, 0.20, bodyYawRad, false);
            addLocalLimb(out, player, "stomach",    0.00, y, -0.14, 0.22, 0.20, bodyYawRad, false);
            addLocalLimb(out, player, "right_arm", -0.38, y,  0.14, 0.22, 0.20, bodyYawRad, false);
            addLocalLimb(out, player, "left_arm",   0.38, y,  0.14, 0.22, 0.20, bodyYawRad, false);
            addLocalLimb(out, player, "right_leg", -0.15, y, -0.58, 0.24, 0.20, bodyYawRad, false);
            addLocalLimb(out, player, "left_leg",   0.15, y, -0.58, 0.24, 0.20, bodyYawRad, false);
        } else if (pose == Pose.CROUCHING) {
            addLocalLimb(out, player, "head",       0.00, 1.32,  0.00, 0.25, 0.25, headYawRad, true);
            addLocalLimb(out, player, "body",       0.00, 0.95, -0.10, 0.28, 0.25, bodyYawRad, false);
            addLocalLimb(out, player, "stomach",    0.00, 0.62, -0.14, 0.26, 0.12, bodyYawRad, false);
            addLocalLimb(out, player, "right_arm", -0.38, 0.86, -0.08, 0.16, 0.34, bodyYawRad, false);
            addLocalLimb(out, player, "left_arm",   0.38, 0.86, -0.08, 0.16, 0.34, bodyYawRad, false);
            addLocalLimb(out, player, "right_leg", -0.15, 0.22, -0.16, 0.16, 0.26, bodyYawRad, false);
            addLocalLimb(out, player, "left_leg",   0.15, 0.22, -0.16, 0.16, 0.26, bodyYawRad, false);
        } else {
            // Standing (default)
            addLocalLimb(out, player, "head",       0.00, 1.66,  0.00, 0.25, 0.25, headYawRad, true);
            addLocalLimb(out, player, "body",       0.00, 1.20,  0.00, 0.28, 0.25, bodyYawRad, false);
            addLocalLimb(out, player, "stomach",    0.00, 0.85,  0.00, 0.27, 0.12, bodyYawRad, false);
            addLocalLimb(out, player, "right_arm", -0.38, 1.08,  0.00, 0.16, 0.35, bodyYawRad, false);
            addLocalLimb(out, player, "left_arm",   0.38, 1.08,  0.00, 0.16, 0.35, bodyYawRad, false);
            addLocalLimb(out, player, "right_leg", -0.15, 0.375, 0.00, 0.16, 0.375, bodyYawRad, false);
            addLocalLimb(out, player, "left_leg",   0.15, 0.375, 0.00, 0.16, 0.375, bodyYawRad, false);
        }
        return out;
    }

    private static void addLocalLimb(
            List<LimbBox> out,
            Player player,
            String code,
            double modelX, double modelY, double modelZ,
            double halfW, double halfH,
            double yawRad,
            boolean isHead
    ) {
        // Same Y-rotation convention as MedSystem (model -X = right, +X = left, +Z = forward)
        double r = -yawRad;
        double c = Math.cos(r);
        double s = Math.sin(r);
        double wx = modelX * c + modelZ * s;
        double wz = modelZ * c - modelX * s;

        Vec3 transformed = transformLocalCenter(player, new Vec3(wx, modelY, wz), false);
        AABB box = new AABB(
                transformed.x - halfW, transformed.y - halfH, transformed.z - halfW,
                transformed.x + halfW, transformed.y + halfH, transformed.z + halfW
        );
        out.add(new LimbBox(code, box, isHead));
    }

    /**
     * Returns all 7 world-space limb hitboxes for a Player:
     * - If MedSystem is installed and active on this player, reads MedSystem's own live limb hitboxes
     *   (already transformed by MedSystemLimbHitboxMixin -> 100% 1:1 parity with MedSystem damage!).
     * - Otherwise computes the standalone native 7-limb boxes.
     */
    public static List<LimbBox> getWorldLimbBoxes(Player player) {
        if (MedSystemCompat.isLoaded() && Wave8Config.DYN_HITBOX_SYNC_MEDSYSTEM.get()) {
            List<LimbBox> medBoxes = MedSystemCompat.readWorldLimbHitboxes(player);
            if (medBoxes != null && !medBoxes.isEmpty()) {
                return medBoxes;
            }
        }
        Vec3 pos = player.position();
        List<LimbBox> local = computeNativeLocalLimbBoxes(player);
        List<LimbBox> world = new ArrayList<>(local.size());
        for (LimbBox lb : local) {
            world.add(new LimbBox(lb.code(), lb.box().move(pos), lb.isHead()));
        }
        return world;
    }

    /**
     * Raycasts a bullet/shot segment [start -> end] against the player's 7 accurate dynamic limb hitboxes.
     * Returns the closest entry point and whether it struck the head, or null if the ray missed all limbs.
     */
    @Nullable
    public static LimbRayHit raycastPlayer(Player player, Vec3 start, Vec3 end) {
        if (!player.isAlive() || player.isSpectator()) return null;

        List<LimbBox> limbs = getWorldLimbBoxes(player);
        if (limbs.isEmpty()) return null;

        double tol = Math.max(0.0, Wave8Config.DYN_HITBOX_RAY_TOLERANCE.get());

        LimbRayHit best = null;
        double bestDistSq = Double.MAX_VALUE;

        for (LimbBox lb : limbs) {
            AABB testBox = tol > 1.0E-5 ? lb.box().inflate(tol) : lb.box();
            Optional<Vec3> opt = testBox.contains(start) ? Optional.of(start) : testBox.clip(start, end);
            if (opt.isEmpty()) continue;

            Vec3 hitPos = opt.get();
            double dSq = start.distanceToSqr(hitPos);

            // Closest entry wins; tiny 2cm seam tie-breaker favors head when ray grazes head/neck simultaneously
            boolean closer = dSq < bestDistSq;
            boolean headSeamTie = best != null && lb.isHead() && !best.headshot()
                    && Math.abs(Math.sqrt(dSq) - Math.sqrt(bestDistSq)) < 0.025;

            if (closer || headSeamTie) {
                bestDistSq = dSq;
                best = new LimbRayHit(lb.code(), hitPos, lb.isHead());
            }
        }
        return best;
    }
}
