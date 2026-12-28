package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server engine for SCP-012 ("The Unfinished Score" — Wave 29 DEF Gadget):
 * - 2-stage deployment (0..55% lay down blood-inked parchment, 55..100% toggle CortexLink phone filter!).
 * - Completely INVISIBLE & harmless to allied teammates (filtered out via CortexLink!).
 * - Enemies with Line-of-Sight suffer fightable camera & movement pull + dissonant music + Sanity drain,
 *   accumulating round-long exposure (default 15.0s = 300 ticks, configurable!).
 * - At 100% exposure: player CANNOT fight back anymore and is forcibly dragged onto the score!
 * - Within 2 blocks: takes steady blood-writing damage (even before 100%, lethal once compelled!).
 * - Rescue / Neutralize: A teammate walks up and Right-Clicks the score (1.5s channel), sacrificing 50% max HP
 *   in blood to "complete" the score — permanently neutralizing it for the round & freeing all victims!
 * - Bulletproof (explosions destroy it, EMP silences it for 12s).
 * - Hard Counters: King's Gambit Tempo bypasses all effects; Mute Signal Jammer blocks all effects;
 *   CortexLink Echo Visor (blind acoustic operator) is naturally immune!
 * - Overclock Relay Synergy: +25% LoS range & +30% faster exposure buildup!
 */
public final class BadCompositionManager {
    private static final DustParticleOptions BLOOD_INK =
            new DustParticleOptions(new Vector3f(0.76F, 0.03F, 0.07F), 1.0F);
    private static final DustParticleOptions CORTEX_CYAN =
            new DustParticleOptions(new Vector3f(0.14F, 0.88F, 1.00F), 0.9F);
    private static final int COMPLETE_CHANNEL_TICKS = 30; // 1.5s to write finale in blood

    private static final class PendingDeploy {
        final BlockPos pos;
        final Direction facing;
        PendingDeploy(BlockPos pos, Direction facing) {
            this.pos = pos.immutable();
            this.facing = facing;
        }
    }

    private static final class PendingCompletion {
        final BlockPos pos;
        int ticks;
        PendingCompletion(BlockPos pos) {
            this.pos = pos.immutable();
            this.ticks = 0;
        }
    }

    private static final Map<UUID, PendingDeploy> PENDING_DEPLOY = new HashMap<>();
    private static final Map<UUID, PendingCompletion> PENDING_COMPLETE = new HashMap<>();
    private static final Map<UUID, Float> EXPOSURE_TICKS = new HashMap<>();
    private static final Map<UUID, Long> LAST_MUSIC_TICK = new HashMap<>();
    private static final Set<UUID> SYNCED_PLAYERS = new HashSet<>();

    // Eerie dissonant minor-2nd / tritone SCP-012 musical motif pitches
    private static final float[] DISSONANT_NOTES = { 0.63F, 0.67F, 0.94F, 0.59F, 0.89F, 0.63F, 0.56F, 0.75F };

    private BadCompositionManager() {}

    public static boolean canBeginPlacementClient(Level level, BlockPos placePos) {
        if (!Wave8Config.BAD_COMPOSITION_ENABLED.get()) return false;
        BlockPos below = placePos.below();
        return level.getBlockState(placePos).canBeReplaced()
                && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    public static boolean beginDeployment(ServerLevel level, ServerPlayer player, BlockPos placePos, Direction facing) {
        if (!Wave8Config.BAD_COMPOSITION_ENABLED.get()) return false;
        BlockPos below = placePos.below();
        if (!level.getBlockState(placePos).canBeReplaced()) return false;
        if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return false;
        if (BadCompositionData.get(level).isScore(placePos)) return false;

        PENDING_DEPLOY.put(player.getUUID(), new PendingDeploy(placePos, facing));
        level.playSound(null, placePos, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.55F, 0.85F);
        return true;
    }

    public static void onDeployTick(ServerLevel level, ServerPlayer player, int elapsed, int total) {
        PendingDeploy p = PENDING_DEPLOY.get(player.getUUID());
        if (p == null) return;
        if (player.position().distanceToSqr(Vec3.atCenterOf(p.pos)) > 20.0
                || !level.getBlockState(p.pos).canBeReplaced()) {
            cancelDeployment(level, player, true);
            player.stopUsingItem();
            return;
        }
        float frac = elapsed / (float) Math.max(1, total);
        int pct = Mth.clamp(Math.round(frac * 100.0F), 0, 100);
        if (elapsed % 5 == 0) {
            player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 8, 3, false, false, false));
        }

        if (frac < 0.55F) {
            player.displayClientMessage(Component.translatable("bar.breachable.bad_composition.placing", pct), true);
        } else {
            // Phase 2: Tapping CortexLink smartphone optical privacy filter!
            if (elapsed == 23 || elapsed == 29 || elapsed == 35) {
                player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.55F, 1.35F + (elapsed - 23) * 0.04F);
            }
            player.displayClientMessage(Component.translatable("bar.breachable.bad_composition.cortex_sync", pct), true);
        }
    }

    public static void completeDeployment(ServerLevel level, ServerPlayer player, ItemStack stack) {
        PendingDeploy p = PENDING_DEPLOY.remove(player.getUUID());
        if (p == null) return;
        if (!level.getBlockState(p.pos).canBeReplaced()) return;

        ResetData.recordOriginal(level, p.pos);
        BlockState state = Breachable.BAD_COMPOSITION_BLOCK.get().defaultBlockState()
                .setValue(BadCompositionBlock.FACING, p.facing)
                .setValue(BadCompositionBlock.COMPLETED, false);
        level.setBlock(p.pos, state, 3);

        String team = resolveTeam(player);
        BadCompositionData.get(level).addScore(p.pos, p.facing, player.getUUID(), team);

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        player.getCooldowns().addCooldown(stack.getItem(), 12);
        level.sendParticles(player, CORTEX_CYAN, false,
                p.pos.getX() + 0.5, p.pos.getY() + 0.12, p.pos.getZ() + 0.5,
                14, 0.28, 0.06, 0.28, 0.02);
        player.playNotifySound(SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.75F, 1.65F);
        player.displayClientMessage(Component.translatable("msg.breachable.bad_composition.deployed"), true);
    }

    public static void cancelDeployment(ServerLevel level, ServerPlayer player, boolean notify) {
        if (PENDING_DEPLOY.remove(player.getUUID()) != null && notify) {
            player.displayClientMessage(Component.translatable("msg.breachable.bad_composition.cancelled"), true);
        }
    }

    /**
     * Right-Click on placed score:
     * - Owner + Shift: picks the score back up.
     * - Enemy player (teammate rescuer or uncompelled attacker): starts 1.5s Blood-Sacrifice Completion (50% max HP)!
     */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;

        BlockPos pos = event.getPos();
        BadCompositionData.ScoreEntry entry = BadCompositionData.get(level).getAt(pos);
        if (entry == null) return;

        boolean allied = isAlliedViewer(entry, player);
        if (allied) {
            // Teammates can't see it; only owner sneaking can pick it back up!
            if (player.isShiftKeyDown() && Wave8Config.BAD_COMPOSITION_ALLOW_OWNER_PICKUP.get()
                    && (entry.ownerUuid == null || entry.ownerUuid.equals(player.getUUID()) || player.getAbilities().instabuild)) {
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.CONSUME);
                destroyScore(level, pos, false);
                if (!player.getAbilities().instabuild) {
                    ItemStack back = new ItemStack(Breachable.BAD_COMPOSITION_ITEM.get());
                    if (!player.getInventory().add(back)) {
                        player.drop(back, false);
                    }
                }
                level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.75F, 1.15F);
            }
            return;
        }

        // Enemy interaction: Blood-Sacrifice Completion (50% HP) to neutralize & rescue compelled teammates!
        if (entry.completed) return;

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.CONSUME);

        // If the player themselves is already at 100% compelled exposure, they CANNOT complete it cleanly alone!
        int maxExp = Math.max(40, Wave8Config.BAD_COMPOSITION_EXPOSURE_TICKS.get());
        float myExp = EXPOSURE_TICKS.getOrDefault(player.getUUID(), 0.0F);
        if (myExp >= maxExp && !KingManager.isTempoActiveForPlayer(player) && !MuteManager.isBlockJammed(level, player.blockPosition())) {
            player.displayClientMessage(Component.translatable("msg.breachable.bad_composition.need_teammate"), true);
            return;
        }

        if (!PENDING_COMPLETE.containsKey(player.getUUID())) {
            PENDING_COMPLETE.put(player.getUUID(), new PendingCompletion(pos));
            level.playSound(null, pos, SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 0.85F, 1.15F);
            player.displayClientMessage(Component.translatable("msg.breachable.bad_composition.completing_start"), true);
        }
    }

    /** Bulletproof: the mind refuses to destroy the masterpiece — bullets spark crimson ink harmlessly! */
    public static boolean tryBulletHitAt(ServerLevel level, BlockPos pos, float rawDamage) {
        BadCompositionData.ScoreEntry entry = BadCompositionData.get(level).getAt(pos);
        if (entry == null) return false;
        level.sendParticles(BLOOD_INK, pos.getX() + 0.5, pos.getY() + 0.12, pos.getZ() + 0.5, 6, 0.22, 0.06, 0.22, 0.04);
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.45F, 0.55F);
        return true;
    }

    public static void onBlockBreak(ServerLevel level, BlockPos pos) {
        if (BadCompositionData.get(level).isScore(pos)) {
            BadCompositionData.get(level).removeScore(pos);
        }
    }

    /** Explosions (Impact, Breach Charge, Thermite, M99-HE Sniper) shred & destroy the parchment! */
    public static void onExplosion(ServerLevel level, Vec3 center, float rawRadius) {
        BadCompositionData data = BadCompositionData.get(level);
        double rSq = (rawRadius + 2.0) * (rawRadius + 2.0);
        for (BadCompositionData.ScoreEntry e : data.getAll()) {
            if (Vec3.atCenterOf(e.pos).distanceToSqr(center) <= rSq) {
                destroyScore(level, e.pos, true);
            }
        }
    }

    /** EMP temporarily silences the score's cognitive compulsion! */
    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        if (!Wave8Config.BAD_COMPOSITION_ENABLED.get()) return 0;
        BadCompositionData data = BadCompositionData.get(level);
        double rSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        int hit = 0;
        for (BadCompositionData.ScoreEntry e : data.getAll()) {
            if (!e.completed && Vec3.atCenterOf(e.pos).distanceToSqr(center) <= rSq) {
                e.empDisabledUntilTick = Math.max(e.empDisabledUntilTick, until);
                data.setDirty();
                hit++;
            }
        }
        return hit;
    }

    public static void destroyScore(ServerLevel level, BlockPos pos, boolean fx) {
        BadCompositionData.get(level).removeScore(pos);
        if (level.getBlockState(pos).getBlock() instanceof BadCompositionBlock) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }
        if (fx) {
            level.playSound(null, pos, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.8F, 0.65F);
            level.sendParticles(BLOOD_INK, pos.getX() + 0.5, pos.getY() + 0.25, pos.getZ() + 0.5, 18, 0.35, 0.18, 0.35, 0.08);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.BAD_COMPOSITION_ENABLED.get()) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();

        int maxExposure = Math.max(40, Wave8Config.BAD_COMPOSITION_EXPOSURE_TICKS.get());
        double baseRange = Math.max(3.0, Wave8Config.BAD_COMPOSITION_RANGE.get());
        double damageRadius = Math.max(0.8, Wave8Config.BAD_COMPOSITION_DAMAGE_RADIUS.get());
        float dps = Wave8Config.BAD_COMPOSITION_DAMAGE_PER_SEC.get().floatValue();
        float sanityPerSec = Wave8Config.BAD_COMPOSITION_SANITY_DRAIN_PER_SEC.get().floatValue();

        // 1. Tick active 50%-HP Blood-Sacrifice Completion channels!
        if (!PENDING_COMPLETE.isEmpty()) {
            Iterator<Map.Entry<UUID, PendingCompletion>> cit = PENDING_COMPLETE.entrySet().iterator();
            while (cit.hasNext()) {
                Map.Entry<UUID, PendingCompletion> me = cit.next();
                ServerPlayer rescuer = server.getPlayerList().getPlayer(me.getKey());
                PendingCompletion pc = me.getValue();
                if (rescuer == null || !rescuer.isAlive() || rescuer.isSpectator()) {
                    cit.remove();
                    continue;
                }
                ServerLevel sl = rescuer.serverLevel();
                BadCompositionData data = BadCompositionData.get(sl);
                BadCompositionData.ScoreEntry entry = data.getAt(pc.pos);
                if (entry == null || entry.completed || rescuer.position().distanceToSqr(Vec3.atCenterOf(pc.pos)) > 12.25) {
                    cit.remove();
                    if (entry != null && !entry.completed) {
                        rescuer.displayClientMessage(Component.translatable("msg.breachable.bad_composition.complete_cancelled"), true);
                    }
                    continue;
                }

                pc.ticks++;
                if (pc.ticks % 6 == 0) {
                    rescuer.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 10, 2, false, false, false));
                    sl.sendParticles(BLOOD_INK, pc.pos.getX() + 0.5, pc.pos.getY() + 0.20, pc.pos.getZ() + 0.5, 6, 0.25, 0.10, 0.25, 0.03);
                    rescuer.playNotifySound(SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 0.65F, 1.0F + 0.5F * (pc.ticks / (float) COMPLETE_CHANNEL_TICKS));
                }

                if (pc.ticks >= COMPLETE_CHANNEL_TICKS) {
                    cit.remove();
                    // Sacrifice 50% of max HP in blood to complete & permanently neutralize the score!
                    float sacDmg = Math.max(1.0F, rescuer.getMaxHealth() * 0.50F);
                    float maxAllowed = Math.max(0.0F, rescuer.getHealth() - 1.0F);
                    float appliedDmg = rescuer.getHealth() > 2.0F ? Math.min(sacDmg, maxAllowed) : sacDmg;
                    if (appliedDmg > 0.05F) {
                        MatchStatsTracker.tagHitContext(rescuer.getUUID(), "Unfinished Score", false, false, now);
                        rescuer.hurt(sl.damageSources().magic(), appliedDmg);
                    }
                    entry.completed = true;
                    data.setDirty();
                    BlockState bs = sl.getBlockState(entry.pos);
                    if (bs.getBlock() instanceof BadCompositionBlock) {
                        sl.setBlock(entry.pos, bs.setValue(BadCompositionBlock.COMPLETED, true), 3);
                    }
                    // Free all compelled victims by clearing exposure!
                    EXPOSURE_TICKS.clear();
                    sl.playSound(null, entry.pos, SoundEvents.BELL_RESONATE, SoundSource.BLOCKS, 1.0F, 0.72F);
                    sl.playSound(null, entry.pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.9F, 1.2F);
                    sl.sendParticles(BLOOD_INK, entry.pos.getX() + 0.5, entry.pos.getY() + 0.25, entry.pos.getZ() + 0.5, 28, 0.4, 0.2, 0.4, 0.08);
                    for (ServerPlayer sp : sl.players()) {
                        sp.displayClientMessage(Component.translatable("msg.breachable.bad_composition.completed_global", rescuer.getGameProfile().getName()), true);
                    }
                }
            }
        }

        // 2. Process placed scores & evaluate LoS compulsion for every player in each dimension
        for (ServerLevel level : server.getAllLevels()) {
            BadCompositionData data = BadCompositionData.get(level);
            List<BadCompositionData.ScoreEntry> activeScores = new ArrayList<>();

            if (data.getCount() > 0) {
                for (BadCompositionData.ScoreEntry e : data.getAll()) {
                    BlockState bs = level.getBlockState(e.pos);
                    if (!(bs.getBlock() instanceof BadCompositionBlock)) {
                        data.removeScore(e.pos);
                        continue;
                    }
                    BlockPos below = e.pos.below();
                    if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
                        destroyScore(level, e.pos, true);
                        continue;
                    }
                    activeScores.add(e);
                }
            }

            if (activeScores.isEmpty()) {
                for (ServerPlayer sp : level.players()) {
                    if (SYNCED_PLAYERS.remove(sp.getUUID())) {
                        PacketDistributor.sendToPlayer(sp, BadCompositionSyncPayload.empty());
                    }
                }
                continue;
            }

            // 2a. Pull & damage enemy Match/Squad Bots within LoS (supports solo testing & bot matches!)
            for (Entity ent : level.getAllEntities()) {
                if (!(ent instanceof SquadMinionEntity bot) || !bot.isAlive()) continue;
                if (MuteManager.isBlockJammed(level, bot.blockPosition())) continue;
                String botSide = MatchManager.getCombatantTeam(bot.getUUID());
                for (BadCompositionData.ScoreEntry e : activeScores) {
                    if (e.completed || e.empDisabledUntilTick > now) continue;
                    if (MuteManager.isBlockJammed(level, e.pos)) continue;
                    if (!e.teamName.isEmpty() && !botSide.isEmpty() && e.teamName.equals(botSide)) continue;
                    if (e.ownerUuid != null && e.ownerUuid.equals(bot.getLeaderUuid())) continue;

                    boolean oc = OverclockRelayManager.isPosOverclocked(level, e.pos);
                    double effRange = oc ? (baseRange * 1.25) : baseRange;
                    Vec3 noteCenter = new Vec3(e.pos.getX() + 0.5, e.pos.getY() + 0.14, e.pos.getZ() + 0.5);
                    Vec3 eye = bot.getEyePosition();
                    double distSq = eye.distanceToSqr(noteCenter);
                    if (distSq > effRange * effRange) continue;

                    BlockHitResult clip = level.clip(new ClipContext(eye, noteCenter, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, bot));
                    if (clip.getType() != HitResult.Type.MISS && !clip.getBlockPos().equals(e.pos) && clip.getLocation().distanceToSqr(noteCenter) > 0.45) {
                        continue;
                    }

                    // Pull enemy bot gently toward the score, turn head to stare at it, and deal blood-writing damage within 2 blocks!
                    Vec3 pullDir = noteCenter.subtract(bot.position());
                    double hDist = Math.hypot(pullDir.x, pullDir.z);
                    if (hDist > 0.1) {
                        float lookYaw = (float) (Mth.atan2(pullDir.z, pullDir.x) * (180.0 / Math.PI)) - 90.0F;
                        bot.setYRot(lookYaw);
                        bot.setYHeadRot(lookYaw);
                    }
                    if (hDist > 0.65) {
                        double spd = 0.085;
                        bot.setDeltaMovement(bot.getDeltaMovement().add((pullDir.x / hDist) * spd, 0.0, (pullDir.z / hDist) * spd));
                    }
                    if (hDist <= damageRadius && Math.abs(bot.getY() - e.pos.getY()) <= 2.2 && now % 20 == 0 && dps > 0.05F) {
                        MatchStatsTracker.tagHitContext(bot.getUUID(), "Unfinished Score", false, false, now);
                        bot.hurt(level.damageSources().magic(), dps);
                        level.sendParticles(BLOOD_INK, bot.getX(), bot.getY() + 0.9, bot.getZ(), 8, 0.25, 0.3, 0.25, 0.04);
                    }
                    break;
                }
            }

            for (ServerPlayer viewer : level.players()) {
                UUID vid = viewer.getUUID();
                boolean isSpec = viewer.isSpectator() || "SPEC".equals(MatchManager.getPlayerTeam(vid));
                boolean isSneaking = viewer.isShiftKeyDown();

                // Build team-filtered visible score list (CortexLink hides it completely from allied teammates!)
                List<BadCompositionSyncPayload.VisibleScore> visible = new ArrayList<>();
                BadCompositionData.ScoreEntry pullingScore = null;
                double bestPullDistSq = Double.MAX_VALUE;
                boolean pullingOverclocked = false;

                boolean bypassed = isSpec
                        || !viewer.isAlive()
                        || KingManager.isTempoActiveForPlayer(viewer)
                        || MuteManager.isBlockJammed(level, viewer.blockPosition())
                        || EchoVisorManager.isEchoActiveFor(viewer);

                for (BadCompositionData.ScoreEntry e : activeScores) {
                    boolean empOff = e.empDisabledUntilTick > now;
                    boolean allied = !isSpec && isAlliedViewer(e, viewer);

                    if (allied) {
                        // Allied teammates see 100% EMPTY FLOOR (CortexLink optical filter!).
                        // Only the owner (or creative admin) sees a subtle cyan CortexLink floor bracket so they know it is active & can Shift+RMB pick it up!
                        boolean isOwner = (e.ownerUuid == null || e.ownerUuid.equals(vid) || viewer.getAbilities().instabuild);
                        if (isOwner) {
                            visible.add(new BadCompositionSyncPayload.VisibleScore(
                                    e.pos.getX(), e.pos.getY(), e.pos.getZ(),
                                    (byte) e.facing.get2DDataValue(), e.completed, empOff, true
                            ));
                        }
                        continue;
                    }

                    // Enemies & Spectators see the bloody parchment score!
                    visible.add(new BadCompositionSyncPayload.VisibleScore(
                            e.pos.getX(), e.pos.getY(), e.pos.getZ(),
                            (byte) e.facing.get2DDataValue(), e.completed, empOff, false
                    ));

                    if (bypassed || e.completed || empOff) continue;
                    if (MuteManager.isBlockJammed(level, e.pos)) continue;

                    boolean oc = OverclockRelayManager.isPosOverclocked(level, e.pos);
                    double effRange = oc ? (baseRange * 1.25) : baseRange;
                    Vec3 noteCenter = new Vec3(e.pos.getX() + 0.5, e.pos.getY() + 0.14, e.pos.getZ() + 0.5);
                    Vec3 eye = viewer.getEyePosition();
                    double distSq = eye.distanceToSqr(noteCenter);
                    if (distSq > effRange * effRange) continue;

                    boolean alreadyCompelled = EXPOSURE_TICKS.getOrDefault(vid, 0.0F) >= maxExposure;
                    // Require LoS to accumulate/pull (once compelled at 100%, stays locked as long as unobstructed LoS holds)
                    if (!hasScoreLos(level, viewer, eye, noteCenter, e.pos)) continue;

                    // Require player to be roughly facing the score OR already compelled OR within 3.5 blocks!
                    Vec3 toNote = noteCenter.subtract(eye).normalize();
                    double dot = toNote.dot(viewer.getLookAngle().normalize());
                    if (!alreadyCompelled && distSq > 12.25 && dot < 0.15) continue;

                    if (distSq < bestPullDistSq) {
                        bestPullDistSq = distSq;
                        pullingScore = e;
                        pullingOverclocked = oc;
                    }
                }

                boolean beingPulled = false;
                boolean compelled = false;
                double tx = 0.0, ty = 0.0, tz = 0.0;
                float expTicks = EXPOSURE_TICKS.getOrDefault(vid, 0.0F);

                if (pullingScore != null) {
                    beingPulled = true;
                    tx = pullingScore.pos.getX() + 0.5;
                    ty = pullingScore.pos.getY() + 0.14;
                    tz = pullingScore.pos.getZ() + 0.5;

                    float add = pullingOverclocked ? 1.30F : 1.0F;
                    expTicks = Math.min((float) maxExposure, expTicks + add);
                    EXPOSURE_TICKS.put(vid, expTicks);
                    compelled = expTicks >= maxExposure;
                    float expFrac = Mth.clamp(expTicks / (float) maxExposure, 0.0F, 1.0F);

                    // Eerie dissonant SCP-012 musical notes growing faster & more unsettling with exposure!
                    int musicInterval = Math.max(8, Math.round(Mth.lerp(expFrac, 22.0F, 9.0F)));
                    if (now - LAST_MUSIC_TICK.getOrDefault(vid, -100L) >= musicInterval) {
                        LAST_MUSIC_TICK.put(vid, now);
                        int noteIdx = (int) ((now / 7L) % DISSONANT_NOTES.length);
                        float pitch = DISSONANT_NOTES[noteIdx] + (compelled ? 0.12F : 0.0F);
                        viewer.playNotifySound(SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 0.35F + 0.45F * expFrac, pitch);
                        viewer.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 0.20F + 0.30F * expFrac, pitch * 1.06F);
                        if (expFrac > 0.45F) {
                            viewer.playNotifySound(SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 0.35F + 0.45F * expFrac, 0.85F + 0.35F * expFrac);
                        }
                    }

                    // Gentle Sanity drain while exposed
                    if (now % 20 == 0 && sanityPerSec > 0.001F) {
                        SanityManager.addSanitySilent(viewer, -sanityPerSec);
                    }

                    // Within 2 blocks of the score: steady blood-writing damage (even before 100%, lethal at 100%!)
                    double horizDist = Math.hypot(viewer.getX() - tx, viewer.getZ() - tz);
                    double vertDist = Math.abs(viewer.getY() - pullingScore.pos.getY());
                    if (horizDist <= damageRadius && vertDist <= 2.2 && now % 20 == 0 && dps > 0.05F) {
                        MatchStatsTracker.tagHitContext(vid, "Unfinished Score", false, false, now);
                        viewer.hurt(level.damageSources().magic(), dps);
                        level.sendParticles(BLOOD_INK, viewer.getX(), viewer.getY() + 0.9, viewer.getZ(), 8, 0.25, 0.3, 0.25, 0.04);
                    }
                }

                // Sync every 2 ticks (10Hz) for crisp camera/movement pull & instant CortexLink visibility updates
                if (now % 2 == 0) {
                    PendingCompletion myComp = PENDING_COMPLETE.get(vid);
                    float compFrac = myComp != null ? Mth.clamp(myComp.ticks / (float) COMPLETE_CHANNEL_TICKS, 0.0F, 1.0F) : 0.0F;
                    float expFrac = Mth.clamp(expTicks / (float) maxExposure, 0.0F, 1.0F);
                    SYNCED_PLAYERS.add(vid);
                    PacketDistributor.sendToPlayer(viewer, new BadCompositionSyncPayload(
                            beingPulled, compelled, expFrac, tx, ty, tz, compFrac, visible
                    ));
                }
            }
        }
    }

    private static boolean hasScoreLos(ServerLevel level, ServerPlayer viewer, Vec3 eye, Vec3 noteCenter, BlockPos notePos) {
        BlockHitResult hit = level.clip(new ClipContext(
                eye, noteCenter, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, viewer
        ));
        if (hit.getType() == HitResult.Type.MISS) return true;
        return hit.getBlockPos().equals(notePos) || hit.getLocation().distanceToSqr(noteCenter) <= 0.45;
    }

    private static boolean isAlliedViewer(BadCompositionData.ScoreEntry entry, ServerPlayer viewer) {
        if (entry.ownerUuid != null && entry.ownerUuid.equals(viewer.getUUID())) return true;
        String vTeam = resolveTeam(viewer);
        if (!entry.teamName.isEmpty() && !vTeam.isEmpty()) {
            return entry.teamName.equals(vTeam);
        }
        return false;
    }

    private static String resolveTeam(ServerPlayer player) {
        String side = MatchManager.getPlayerTeam(player.getUUID());
        if ("ATK".equals(side) || "DEF".equals(side)) return side;
        return player.getTeam() != null ? player.getTeam().getName() : "";
    }

    public static void onCombatantEliminated(UUID entityId) {
        EXPOSURE_TICKS.remove(entityId);
        PENDING_COMPLETE.remove(entityId);
        PENDING_DEPLOY.remove(entityId);
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        EXPOSURE_TICKS.remove(id);
        PENDING_COMPLETE.remove(id);
        PENDING_DEPLOY.remove(id);
        LAST_MUSIC_TICK.remove(id);
        SYNCED_PLAYERS.remove(id);
    }

    public static void clearAll(@Nullable ServerLevel level) {
        PENDING_DEPLOY.clear();
        PENDING_COMPLETE.clear();
        EXPOSURE_TICKS.clear();
        LAST_MUSIC_TICK.clear();
        SYNCED_PLAYERS.clear();
        if (level != null) {
            BadCompositionData data = BadCompositionData.get(level);
            for (BadCompositionData.ScoreEntry e : data.getAll()) {
                if (level.getBlockState(e.pos).getBlock() instanceof BadCompositionBlock) {
                    level.setBlock(e.pos, Blocks.AIR.defaultBlockState(), 3);
                }
            }
            data.clearAll();
            for (ServerPlayer sp : level.players()) {
                PacketDistributor.sendToPlayer(sp, BadCompositionSyncPayload.empty());
            }
        }
    }
}
