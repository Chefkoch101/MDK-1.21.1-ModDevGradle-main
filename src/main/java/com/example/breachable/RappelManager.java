package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** Server logic for rappelling (wall climbing, roof mantle, window hot-breach, multiplayer sync). */
public final class RappelManager {
    private static final class RappelSession {
        final ResourceKey<Level> dimension;
        final Vec3 anchor;
        final Direction wallNormal; // points away from wall toward player
        final double minY;
        final double maxY;
        float forward = 0.0f;
        float strafe = 0.0f;
        boolean jump = false;
        int inputTimeout = 0;

        RappelSession(ResourceKey<Level> dimension, Vec3 anchor, Direction wallNormal, double minY, double maxY) {
            this.dimension = dimension;
            this.anchor = anchor;
            this.wallNormal = wallNormal;
            this.minY = minY;
            this.maxY = maxY;
        }
    }

    private static final Map<UUID, RappelSession> SESSIONS = new HashMap<>();

    private RappelManager() {}

    public static boolean isRappelling(UUID uuid) {
        return SESSIONS.containsKey(uuid);
    }

    public static void clearAll(ServerLevel level) {
        for (UUID uuid : new ArrayList<>(SESSIONS.keySet())) {
            ServerPlayer sp = level.getServer().getPlayerList().getPlayer(uuid);
            if (sp != null) {
                stopRappel(sp.serverLevel(), sp, false);
            } else {
                SESSIONS.remove(uuid);
            }
        }
    }

    public static boolean tryStartRappel(ServerLevel level, ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator()) return false;

        double maxRange = BreachConfig.RAPPEL_MAX_RANGE.get();
        int maxRope = BreachConfig.RAPPEL_MAX_ROPE_LENGTH.get();

        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(maxRange));
        BlockHitResult hit = level.clip(new ClipContext(
                eye,
                end,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                player
        ));

        if (hit.getType() != HitResult.Type.BLOCK) {
            player.displayClientMessage(Component.translatable("msg.breachable.rappel_no_wall"), true);
            return false;
        }

        BlockPos hitPos = hit.getBlockPos();
        Direction face = hit.getDirection();
        Direction wallNormal;
        BlockPos wallTop = hitPos;

        if (face.getAxis().isHorizontal()) {
            wallNormal = face;
            // Trace upward along the wall to locate the roof edge
            for (int up = 1; up <= maxRope; up++) {
                BlockPos above = hitPos.above(up);
                if (isSolidWall(level, above)) {
                    wallTop = above;
                } else {
                    break;
                }
            }
        } else if (face == Direction.UP) {
            // Roof-edge rappel: scan forward for an open drop-off
            Direction lookDir = player.getDirection();
            BlockPos edgeOutside = hitPos.relative(lookDir);
            if (!isPassable(level, edgeOutside) || !isPassable(level, edgeOutside.below())) {
                player.displayClientMessage(Component.translatable("msg.breachable.rappel_no_wall"), true);
                return false;
            }
            wallNormal = lookDir;
            wallTop = hitPos;
        } else {
            player.displayClientMessage(Component.translatable("msg.breachable.rappel_no_wall"), true);
            return false;
        }

        // Ensure open space on the player side of the wall
        Vec3 anchor = new Vec3(
                wallTop.getX() + 0.5 + wallNormal.getStepX() * 0.52,
                wallTop.getY() + 0.95,
                wallTop.getZ() + 0.5 + wallNormal.getStepZ() * 0.52
        );

        double minY = Math.max(level.getMinBuildHeight() + 1.0, anchor.y - maxRope);
        double maxY = anchor.y;

        if (Math.abs(player.getY() - anchor.y) > maxRope + 2.0) {
            player.displayClientMessage(Component.translatable("msg.breachable.rappel_too_far"), true);
            return false;
        }

        // Position player cleanly against the wall (or just over the lip on roof drops)
        double targetX = player.getX();
        double targetY = player.getY();
        double targetZ = player.getZ();

        double wallPlaneX = wallTop.getX() + 0.5 + wallNormal.getStepX() * 1.12;
        double wallPlaneZ = wallTop.getZ() + 0.5 + wallNormal.getStepZ() * 1.12;
        if (wallNormal.getAxis() == Direction.Axis.X) {
            targetX = wallPlaneX;
        } else {
            targetZ = wallPlaneZ;
        }
        if (face == Direction.UP) {
            targetY = Math.max(minY, wallTop.getY() - 0.8);
        } else {
            targetY = Mth.clamp(targetY + 0.15, minY, maxY - 0.8);
        }

        BlockPos checkFeet = BlockPos.containing(targetX, targetY, targetZ);
        if (!isPassable(level, checkFeet) || !isPassable(level, checkFeet.above())) {
            player.displayClientMessage(Component.translatable("msg.breachable.rappel_blocked"), true);
            return false;
        }

        RappelSession session = new RappelSession(level.dimension(), anchor, wallNormal, minY, maxY);
        SESSIONS.put(player.getUUID(), session);

        player.setNoGravity(true);
        player.fallDistance = 0.0f;
        player.teleportTo(level, targetX, targetY, targetZ, player.getYRot(), player.getXRot());
        player.setDeltaMovement(Vec3.ZERO);

        level.playSound(null, player.blockPosition(), SoundEvents.FISHING_BOBBER_THROW, SoundSource.PLAYERS, 0.9f, 0.75f);
        level.playSound(null, wallTop, SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, 1.0f, 1.25f);
        level.sendParticles(ParticleTypes.CRIT, anchor.x, anchor.y, anchor.z, 8, 0.12, 0.12, 0.12, 0.08);

        broadcastRappelSync(level, player.getId(), true, session);
        player.displayClientMessage(Component.translatable("msg.breachable.rappel_attached"), true);
        return true;
    }

    public static void stopRappel(ServerLevel level, ServerPlayer player, boolean playSound) {
        RappelSession removed = SESSIONS.remove(player.getUUID());
        player.setNoGravity(false);
        player.fallDistance = 0.0f;
        if (removed != null) {
            if (playSound) {
                level.playSound(null, player.blockPosition(), SoundEvents.CHAIN_BREAK, SoundSource.PLAYERS, 0.85f, 1.15f);
            }
            broadcastRappelSync(level, player.getId(), false, removed);
        }
    }

    public static void handleInput(ServerPlayer player, RappelInputPayload payload) {
        RappelSession session = SESSIONS.get(player.getUUID());
        if (session == null) {
            PacketDistributor.sendToPlayer(player, new RappelSyncPayload(player.getId(), false, 0, 0, 0, 2, 0, 0));
            return;
        }
        if (payload.detach()) {
            stopRappel(player.serverLevel(), player, true);
            return;
        }
        session.forward = Mth.clamp(payload.forward(), -1.0f, 1.0f);
        session.strafe = Mth.clamp(payload.strafe(), -1.0f, 1.0f);
        session.jump = payload.jump();
        session.inputTimeout = 8;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (SESSIONS.isEmpty()) return;
        long gameTime = event.getServer().getTickCount();

        Iterator<Map.Entry<UUID, RappelSession>> it = SESSIONS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, RappelSession> entry = it.next();
            UUID uuid = entry.getKey();
            RappelSession s = entry.getValue();
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(uuid);

            if (player == null || !player.isAlive() || player.isSpectator()
                    || !player.serverLevel().dimension().equals(s.dimension)) {
                it.remove();
                if (player != null) {
                    player.setNoGravity(false);
                    broadcastRappelSync(player.serverLevel(), player.getId(), false, s);
                }
                continue;
            }

            ServerLevel level = player.serverLevel();
            player.setNoGravity(true);
            player.fallDistance = 0.0f;

            if (s.inputTimeout > 0) {
                s.inputTimeout--;
            } else {
                s.forward = 0.0f;
                s.strafe = 0.0f;
                s.jump = false;
            }

            // Enforce max rope length
            double maxRope = BreachConfig.RAPPEL_MAX_ROPE_LENGTH.get() + 2.5;
            if (player.position().distanceTo(s.anchor) > maxRope) {
                it.remove();
                player.setNoGravity(false);
                broadcastRappelSync(level, player.getId(), false, s);
                continue;
            }

            Direction inward = s.wallNormal.getOpposite();
            Direction rightDir = s.wallNormal.getClockWise(); // Right vector when facing the wall

            // SPACE triggers hot-breach through an open window or doorway
            if (s.jump) {
                s.jump = false;
                BlockPos intoWallFeet = player.blockPosition().relative(inward);
                if (isPassable(level, intoWallFeet) && isPassable(level, intoWallFeet.above())) {
                    it.remove();
                    player.setNoGravity(false);
                    player.fallDistance = 0.0f;
                    Vec3 launch = Vec3.atLowerCornerOf(inward.getNormal()).scale(0.58).add(0, 0.30, 0);
                    player.setDeltaMovement(launch);
                    player.hurtMarked = true;
                    level.playSound(null, player.blockPosition(), SoundEvents.CHAIN_BREAK, SoundSource.PLAYERS, 0.9f, 1.35f);
                    broadcastRappelSync(level, player.getId(), false, s);
                    continue;
                }
            }

            // Reached the top edge: mantle cleanly onto the roof
            if (s.forward > 0.2f && player.getY() >= s.maxY - 0.85) {
                BlockPos roofTarget = BlockPos.containing(
                        player.getX() + inward.getStepX() * 1.15,
                        s.maxY + 0.15,
                        player.getZ() + inward.getStepZ() * 1.15
                );
                if (isPassable(level, roofTarget) && isPassable(level, roofTarget.above())) {
                    it.remove();
                    player.setNoGravity(false);
                    player.fallDistance = 0.0f;
                    player.teleportTo(level, roofTarget.getX() + 0.5, roofTarget.getY() + 0.05, roofTarget.getZ() + 0.5, player.getYRot(), player.getXRot());
                    player.setDeltaMovement(Vec3.ZERO);
                    level.playSound(null, roofTarget, SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 0.8f, 1.1f);
                    broadcastRappelSync(level, player.getId(), false, s);
                    continue;
                }
            }

            // Auto-detach once rappelling down to the ground
            if (s.forward < -0.2f && (player.onGround() || !isPassable(level, player.blockPosition().below()))) {
                it.remove();
                player.setNoGravity(false);
                player.fallDistance = 0.0f;
                level.playSound(null, player.blockPosition(), SoundEvents.CHAIN_BREAK, SoundSource.PLAYERS, 0.7f, 1.05f);
                broadcastRappelSync(level, player.getId(), false, s);
                continue;
            }

            // Gently stabilize server position against the wall plane and play climbing audio
            if ((Math.abs(s.forward) > 0.1f || Math.abs(s.strafe) > 0.1f) && gameTime % 9 == 0) {
                level.playSound(null, player.blockPosition(), SoundEvents.CHAIN_STEP, SoundSource.PLAYERS, 0.35f, 1.15f);
            }

            // Periodic re-sync so players entering tracking range see the 3D rope
            if (gameTime % 15 == 0) {
                broadcastRappelSync(level, player.getId(), true, s);
            }
        }
    }

    public static void onPlayerDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && SESSIONS.containsKey(player.getUUID())) {
            stopRappel(player.serverLevel(), player, false);
        }
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && SESSIONS.containsKey(player.getUUID())) {
            stopRappel(player.serverLevel(), player, false);
        }
    }

    private static void broadcastRappelSync(ServerLevel level, int playerId, boolean active, RappelSession s) {
        RappelSyncPayload payload = new RappelSyncPayload(
                playerId,
                active,
                s.anchor.x,
                s.anchor.y,
                s.anchor.z,
                s.wallNormal.get3DDataValue(),
                s.minY,
                s.maxY
        );
        for (ServerPlayer sp : level.players()) {
            PacketDistributor.sendToPlayer(sp, payload);
        }
    }

    private static boolean isSolidWall(ServerLevel level, BlockPos pos) {
        var st = level.getBlockState(pos);
        return !st.isAir() && !st.getCollisionShape(level, pos).isEmpty();
    }

    private static boolean isPassable(ServerLevel level, BlockPos pos) {
        var st = level.getBlockState(pos);
        return st.isAir() || st.canBeReplaced() || st.getCollisionShape(level, pos).isEmpty();
    }
}
