package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.List;

public final class SuryaGateManager {
    private SuryaGateManager() {}

    public static boolean tryPlaceGate(
            ServerLevel level,
            ServerPlayer player,
            BlockPos clickedPos,
            Direction clickedFace,
            ItemStack stack
    ) {
        if (!Wave8Config.SURYA_ENABLED.get()) return false;
        List<BlockPos> blocks = BarricadeManager.computePreviewBlocks(level, clickedPos, clickedFace, player.getDirection());
        if (blocks.isEmpty()) return false;

        SuryaGateData data = SuryaGateData.get(level);
        if (data.overlaps(blocks)) {
            player.displayClientMessage(Component.translatable("msg.breachable.surya_already_here"), true);
            return false;
        }

        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos p : blocks) {
            if (p.getX() < minX) minX = p.getX();
            if (p.getX() > maxX) maxX = p.getX();
            if (p.getY() < minY) minY = p.getY();
            if (p.getY() > maxY) maxY = p.getY();
            if (p.getZ() < minZ) minZ = p.getZ();
            if (p.getZ() > maxZ) maxZ = p.getZ();
        }

        boolean alongX = (maxX - minX) >= (maxZ - minZ);
        int fixed = alongX ? minZ : minX;
        int minH = alongX ? minX : minZ;
        int maxH = alongX ? maxX : maxZ;

        String teamName = player.getTeam() != null ? player.getTeam().getName() : MatchManager.getPlayerTeam(player.getUUID());
        SuryaGateData.GateEntry gate = data.addGate(player.getUUID(), teamName, alongX, fixed, minH, maxH, minY, maxY);

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        BlockPos proj = gate.projectorPos();
        level.playSound(null, proj, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.75f, 1.55f);
        level.sendParticles(ParticleTypes.FLAME, proj.getX() + 0.5, proj.getY() + 0.8, proj.getZ() + 0.5, 10, 0.2, 0.1, 0.2, 0.03);
        syncLevel(level);
        return true;
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int fallbackDisableTicks) {
        SuryaGateData data = SuryaGateData.get(level);
        int cfgTicks = Wave8Config.SURYA_EMP_DISABLE_TICKS.get();
        long until = level.getServer().getTickCount() + (cfgTicks > 0 ? cfgTicks : fallbackDisableTicks);
        double rSq = radius * radius;
        int hits = 0;
        for (SuryaGateData.GateEntry g : data.getAll()) {
            Vec3 gc = Vec3.atCenterOf(g.projectorPos());
            if (gc.distanceToSqr(center) <= rSq) {
                g.empUntilTick = Math.max(g.empUntilTick, until);
                data.setDirty();
                hits++;
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, gc.x, gc.y, gc.z, 18, 0.35, 0.35, 0.35, 0.2);
            }
        }
        if (hits > 0) syncLevel(level);
        return hits;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.SURYA_ENABLED.get()) return;
        long now = event.getServer().getTickCount();
        double bypassRad = Wave8Config.SURYA_FRIENDLY_BYPASS_RADIUS.get();
        boolean catchProj = Wave8Config.SURYA_INTERCEPT_PROJECTILES.get();
        boolean catchDrones = Wave8Config.SURYA_INTERCEPT_DRONES.get();
        boolean catchThrowables = Wave8Config.SURYA_INTERCEPT_THROWABLES.get();
        float burnDmg = Wave8Config.SURYA_ENEMY_BURN_DAMAGE.get().floatValue();
        float igniteSec = Wave8Config.SURYA_ENEMY_IGNITE_SECONDS.get().floatValue();

        for (ServerLevel level : event.getServer().getAllLevels()) {
            SuryaGateData data = SuryaGateData.get(level);
            if (data.getAll().isEmpty()) continue;

            boolean changed = false;

            for (SuryaGateData.GateEntry g : data.getAll()) {
                boolean onCooldown = now < g.disabledUntilTick || now < g.empUntilTick;
                AABB gateBox = new AABB(
                        g.minX() + (g.alongX ? 0.05 : 0.25), g.minY, g.minZ() + (g.alongX ? 0.25 : 0.05),
                        g.maxX() + (g.alongX ? 0.95 : 0.75), g.maxY + 1.0, g.maxZ() + (g.alongX ? 0.75 : 0.95)
                );

                boolean friendlyNear = false;
                if (!onCooldown) {
                    AABB proxBox = gateBox.inflate(bypassRad, 0.5, bypassRad);
                    for (Player p : level.getEntitiesOfClass(Player.class, proxBox)) {
                        if (p.isAlive() && !p.isSpectator() && isFriendly(g, p)) {
                            friendlyNear = true;
                            break;
                        }
                    }
                    if (!friendlyNear) {
                        for (SquadMinionEntity bot : level.getEntitiesOfClass(SquadMinionEntity.class, proxBox)) {
                            if (bot.isAlive() && isFriendlyBot(g, bot)) {
                                friendlyNear = true;
                                break;
                            }
                        }
                    }
                }
                if (g.friendlyBypass != friendlyNear) {
                    g.friendlyBypass = friendlyNear;
                    changed = true;
                    if (friendlyNear) {
                        level.playSound(null, g.projectorPos(), SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 0.35f, 1.8f);
                    }
                }

                if (onCooldown || friendlyNear) {
                    if (now == g.disabledUntilTick || now == g.empUntilTick) {
                        level.playSound(null, g.projectorPos(), SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.65f, 1.65f);
                        changed = true;
                    }
                    continue;
                }

                boolean triggered = false;
                for (Entity ent : level.getEntitiesOfClass(Entity.class, gateBox.inflate(0.18))) {
                    if (!ent.isAlive()) continue;
                    if (catchProj && ent instanceof Projectile proj) {
                        Entity owner = proj.getOwner();
                        if (owner instanceof Player p && isFriendly(g, p)) continue;
                        Vec3 pLoc = proj.position();
                        proj.discard();
                        triggerGateBurn(level, data, g, pLoc, now);
                        triggered = true;
                        break;
                    }
                    if (catchDrones && ent instanceof ReconDroneEntity drone) {
                        Vec3 pLoc = drone.position();
                        drone.hurt(level.damageSources().inFire(), 50.0F);
                        triggerGateBurn(level, data, g, pLoc, now);
                        triggered = true;
                        break;
                    }
                    if (catchThrowables && ent instanceof ElectroClawEntity claw && !claw.isStuck()) {
                        if (claw.getOwnerUuid() != null && claw.getOwnerUuid().equals(g.ownerUuid)) continue;
                        Vec3 pLoc = claw.position();
                        claw.discard();
                        triggerGateBurn(level, data, g, pLoc, now);
                        triggered = true;
                        break;
                    }
                    if (catchThrowables && ent instanceof DenariConnectorEntity conn && !conn.isStuck()) {
                        if (conn.getOwnerUuid() != null && conn.getOwnerUuid().equals(g.ownerUuid)) continue;
                        Vec3 pLoc = conn.position();
                        conn.discard();
                        triggerGateBurn(level, data, g, pLoc, now);
                        triggered = true;
                        break;
                    }
                    if (catchThrowables && ent instanceof SelmaBreacherEntity selma && !selma.isStuck()) {
                        if (selma.getOwnerUuid() != null && selma.getOwnerUuid().equals(g.ownerUuid)) continue;
                        Vec3 pLoc = selma.position();
                        selma.discard();
                        triggerGateBurn(level, data, g, pLoc, now);
                        triggered = true;
                        break;
                    }
                    if (catchThrowables && ent instanceof KineticDiscEntity disc) {
                        Entity owner = disc.getOwner();
                        if (owner instanceof Player p && isFriendly(g, p)) continue;
                        Vec3 pLoc = disc.position();
                        disc.discard();
                        triggerGateBurn(level, data, g, pLoc, now);
                        triggered = true;
                        break;
                    }
                }
                if (triggered) {
                    changed = true;
                    continue;
                }

                for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, gateBox)) {
                    if (!target.isAlive() || target.isSpectator()) continue;
                    if (target instanceof Player p && isFriendly(g, p)) continue;
                    if (target instanceof SquadMinionEntity bot && isFriendlyBot(g, bot)) continue;

                    boolean oc = OverclockRelayManager.isPosOverclocked(level, g.projectorPos());
                    MatchStatsTracker.tagHitContext(target.getUUID(), "Laser Gate", false, false, now);
                    target.hurt(level.damageSources().inFire(), oc ? burnDmg * 1.45F : burnDmg);
                    if (igniteSec > 0.0f) {
                        target.igniteForSeconds(igniteSec);
                    }
                    if (target instanceof ServerPlayer sp) {
                        sp.displayClientMessage(Component.translatable("msg.breachable.surya_burned"), true);
                    }
                    triggerGateBurn(level, data, g, target.position().add(0, 1.0, 0), now);
                    changed = true;
                    break;
                }
            }

            if (changed || now % 10 == 0) {
                syncLevel(level);
            }
        }
    }

    private static void triggerGateBurn(ServerLevel level, SuryaGateData data, SuryaGateData.GateEntry g, Vec3 hitPos, long now) {
        int cd = Wave8Config.SURYA_TRIGGER_COOLDOWN_TICKS.get();
        if (OverclockRelayManager.isPosOverclocked(level, g.projectorPos())) cd = Math.max(40, Math.round(cd * 0.60F));
        g.disabledUntilTick = now + cd;
        data.setDirty();
        level.sendParticles(ParticleTypes.FLAME, hitPos.x, hitPos.y, hitPos.z, 22, 0.35, 0.45, 0.35, 0.08);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, hitPos.x, hitPos.y, hitPos.z, 24, 0.35, 0.45, 0.35, 0.25);
        level.playSound(null, g.projectorPos(), SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.0f, 0.9f);
        level.playSound(null, g.projectorPos(), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.95f, 1.25f);
    }

    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        SuryaGateData data = SuryaGateData.get(level);
        SuryaGateData.GateEntry g = data.findAtOrNear(event.getPos());
        if (g == null) return;

        long now = level.getServer().getTickCount();
        int lockTicks = Wave8Config.SURYA_EARLY_RESET_LOCK_TICKS.get();
        if (now < g.disabledUntilTick && now >= (g.disabledUntilTick - lockTicks) && now >= g.empUntilTick) {
            g.disabledUntilTick = now;
            data.setDirty();
            level.playSound(null, g.projectorPos(), SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.85f, 1.65f);
            event.getEntity().displayClientMessage(Component.translatable("msg.breachable.surya_reactivated"), true);
            syncLevel(level);
        }
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        if (!player.isShiftKeyDown() || !Wave8Config.SURYA_ALLOW_OWNER_PICKUP.get()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        SuryaGateData data = SuryaGateData.get(level);
        SuryaGateData.GateEntry g = data.findAtOrNear(event.getPos());
        if (g == null) return;
        if (g.ownerUuid != null && !g.ownerUuid.equals(player.getUUID()) && !player.getAbilities().instabuild) return;

        data.removeGate(g.id);
        level.playSound(null, g.projectorPos(), SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.8f, 1.2f);
        if (!player.getAbilities().instabuild) {
            ItemStack returned = new ItemStack(Breachable.SURYA_GATE_ITEM.get());
            if (!player.getInventory().add(returned)) {
                player.drop(returned, false);
            }
        }
        syncLevel(level);
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            GadgetLaserSyncPayload.sendFullSync(sp.serverLevel(), sp);
        }
    }

    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            GadgetLaserSyncPayload.sendFullSync(sp.serverLevel(), sp);
        }
    }

    public static List<GadgetLaserSyncPayload.SuryaEntry> buildSyncList(ServerLevel level) {
        long now = level.getServer().getTickCount();
        List<GadgetLaserSyncPayload.SuryaEntry> out = new ArrayList<>();
        for (SuryaGateData.GateEntry g : SuryaGateData.get(level).getAll()) {
            byte state;
            if (now < g.empUntilTick || now < g.disabledUntilTick) {
                state = 2;
            } else if (g.friendlyBypass) {
                state = 1;
            } else {
                state = 0;
            }
            out.add(new GadgetLaserSyncPayload.SuryaEntry(
                    g.alongX, g.minX(), g.minY, g.minZ(), g.maxX(), g.maxY, g.maxZ(), state
            ));
        }
        return out;
    }

    public static int clearAllGates(ServerLevel level) {
        SuryaGateData data = SuryaGateData.get(level);
        List<SuryaGateData.GateEntry> all = new ArrayList<>(data.getAll());
        for (SuryaGateData.GateEntry g : all) {
            data.removeGate(g.id);
        }
        if (!all.isEmpty()) {
            syncLevel(level);
        }
        return all.size();
    }

    public static void syncLevel(ServerLevel level) {
        GadgetLaserSyncPayload.broadcastLevel(level);
    }

    private static boolean isFriendly(SuryaGateData.GateEntry g, Player p) {
        if (g.ownerUuid != null && g.ownerUuid.equals(p.getUUID())) return true;
        if (!g.teamName.isEmpty()) {
            Team t = p.getTeam();
            if (t != null && g.teamName.equals(t.getName())) return true;
            String mSide = MatchManager.getPlayerTeam(p.getUUID());
            if (!mSide.isEmpty() && g.teamName.equals(mSide)) return true;
        }
        return false;
    }

    private static boolean isFriendlyBot(SuryaGateData.GateEntry g, SquadMinionEntity bot) {
        if (g.ownerUuid != null && g.ownerUuid.equals(bot.getLeaderUuid())) return true;
        if (!g.teamName.isEmpty()) {
            if (g.teamName.equals(bot.getMatchSide())) return true;
            Team t = bot.getTeam();
            if (t != null && g.teamName.equals(t.getName())) return true;
        }
        return false;
    }
}
